package cn.kycraft.lattice.scripting.game;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import cn.kycraft.lattice.core.resource.pack.ScopedPackResources;
import cn.kycraft.lattice.core.resource.routing.StrictResourceJson;
import cn.kycraft.lattice.scripting.ScriptException;
import cn.kycraft.lattice.scripting.module.ResolvedPackage;
import cn.kycraft.lattice.scripting.security.Api;
import cn.kycraft.lattice.scripting.value.ReusableScriptHandle;
import cn.kycraft.lattice.scripting.value.ScriptFunction;
import cn.kycraft.lattice.scripting.value.ScriptValue;
import net.minecraft.SharedConstants;
import net.neoforged.fml.ModList;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.fml.loading.FMLPaths;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.LinkedHashMap;
import java.util.Map;

/** Exposes host metadata, configuration, and package-scoped host services to scripts. */
public final class ScriptHost implements ReusableScriptHandle {
    private static final int CONFIG_BYTES = 65_536;
    private static final Object CONFIG_WRITE_LOCK = new Object();
    private final ScriptGame game;
    private final @Nullable ResolvedPackage source;

    ScriptHost(ScriptGame game, @Nullable ResolvedPackage source) {
        this.game = game;
        this.source = source;
    }

    @Api public Map<String, Object> info() {
        game.requireOwner();
        Map<String, Object> info = new LinkedHashMap<>();
        info.put("minecraft", SharedConstants.getCurrentVersion().getName());
        info.put("side", game.side());
        info.put("package", game.packageName);
        info.put("staticContent", game.contentOwner);
        info.put("dedicatedServer", game.runtime.isServer() && game.runtime.server().isDedicatedServer());
        info.put("engine", source == null ? null : source.info().engine());
        info.put("version", source == null ? null : source.info().version());
        return info;
    }

    @Api public @Nullable String modVersion(String modId) {
        game.requireOwner();
        return ModList.get().getModContainerById(modId).map(mod -> mod.getModInfo().getVersion().toString()).orElse(null);
    }

    @Api public @Nullable Object config() {
        game.requireOwner();
        return decode(readConfig());
    }

    @Api public Object updateConfig(ScriptValue patch) throws ScriptException {
        return updateConfig(GameData.object(patch));
    }

    @Api public void nativeConfig(String scope, ScriptFunction done) throws ScriptException {
        ModConfig.Type type = ScriptNativeConfig.type(scope);
        game.call(done, () -> nativeConfig(type).snapshot());
    }

    @Api public void updateNativeConfig(String scope, ScriptValue patch, ScriptFunction done) throws ScriptException {
        ModConfig.Type type = ScriptNativeConfig.type(scope);
        JsonObject changes = GameData.object(patch);
        game.call(done, () -> {
            if (type == ModConfig.Type.STARTUP) throw new IllegalArgumentException("Startup config is read-only for running scripts");
            if (type == ModConfig.Type.CLIENT) game.runtime.requireClient();
            if (type == ModConfig.Type.SERVER) game.runtime.server();
            return nativeConfig(type).update(changes);
        });
    }

    private ScriptNativeConfig nativeConfig(ModConfig.Type type) {
        if (!game.contentOwner) throw new IllegalStateException("NeoForge config requires the installed script package");
        if (type == ModConfig.Type.CLIENT) game.runtime.requireClient();
        return game.runtime.configuration(game.packageName, type);
    }

    Object updateConfig(JsonObject changes) {
        game.requireOwner();
        Path path = configPath();
        if (path == null) throw new IllegalArgumentException("Invalid package name for a configuration file");
        JsonObject merged;
        JsonElement previous;
        synchronized (CONFIG_WRITE_LOCK) {
            previous = readConfig();
            if (previous != null && !previous.isJsonNull() && !previous.isJsonObject()) {
                throw new IllegalStateException("Package configuration is not a JSON object");
            }
            merged = previous != null && previous.isJsonObject() ? previous.getAsJsonObject().deepCopy() : new JsonObject();
            for (Map.Entry<String, JsonElement> field : changes.entrySet()) merged.add(field.getKey(), field.getValue());
            if (merged.equals(previous)) return decode(merged);
            writeConfig(path, merged);
        }
        Object value = decode(merged);
        Map<String, Object> event = new LinkedHashMap<>();
        event.put("event", "package.config_changed");
        event.put("previous", decode(previous));
        event.put("config", value);
        game.whenReady(() -> game.events().dispatch("package.config_changed", null, event));
        return value;
    }

    @Nullable JsonElement readConfig() {
        try {
            Path path = configPath();
            if (path != null && Files.isRegularFile(path)) {
                try (InputStream input = Files.newInputStream(path)) {
                    return readConfig(input);
                }
            }
            if (source != null && source.packResources().isRegularFile(source.packRelativeRoot(), "config.json")) {
                try (InputStream input = source.packResources().open(source.packRelativeRoot(), "config.json")) {
                    return readConfig(input);
                }
            }
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
        return null;
    }

    private @Nullable Path configPath() {
        if (!game.packageName.matches("@?[a-zA-Z0-9_-][a-zA-Z0-9_.-]*(/[a-zA-Z0-9_-][a-zA-Z0-9_.-]*)?")) return null;
        return ScopedPackResources.safeResolve(FMLPaths.CONFIGDIR.get(), "lattice", "scripts", game.packageName + ".json");
    }

    private static JsonElement readConfig(InputStream input) throws IOException {
        return StrictResourceJson.parse(new String(ScriptResources.read(input, CONFIG_BYTES), StandardCharsets.UTF_8), 32);
    }

    private static @Nullable Object decode(@Nullable JsonElement config) {
        return config == null ? null : GameData.decode(GameData.encodeJson(config, CONFIG_BYTES + 64));
    }

    private static void writeConfig(Path file, JsonObject config) {
        byte[] payload = config.toString().getBytes(StandardCharsets.UTF_8);
        if (payload.length > CONFIG_BYTES) throw new IllegalArgumentException("Package configuration exceeds 64 KiB");
        StrictResourceJson.parse(config.toString(), 32);
        try {
            Files.createDirectories(file.getParent());
            Path temporary = Files.createTempFile(file.getParent(), ".lattice-config-", ".tmp");
            try {
                Files.write(temporary, payload);
                Files.move(temporary, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } finally {
                Files.deleteIfExists(temporary);
            }
        } catch (IOException failure) {
            throw new UncheckedIOException("Could not write package configuration", failure);
        }
    }
}
