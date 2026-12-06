package lib.kasuga.scripting.game;

import lib.kasuga.core.resource.pack.ScopedPackResources;
import lib.kasuga.core.resource.routing.StrictResourceJson;
import lib.kasuga.scripting.module.ResolvedPackage;
import lib.kasuga.scripting.security.Api;
import lib.kasuga.scripting.value.ReusableScriptHandle;
import net.minecraft.SharedConstants;
import net.neoforged.fml.ModList;
import net.neoforged.fml.loading.FMLPaths;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;

public final class ScriptHost implements ReusableScriptHandle {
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
        try {
            if (game.packageName.matches("@?[a-zA-Z0-9_-][a-zA-Z0-9_.-]*(/[a-zA-Z0-9_-][a-zA-Z0-9_.-]*)?")) {
                Path path = ScopedPackResources.safeResolve(FMLPaths.CONFIGDIR.get(), "kasuga_lib", "scripts",
                        game.packageName + ".json");
                if (Files.isRegularFile(path)) {
                    try (InputStream input = Files.newInputStream(path)) {
                        return readConfig(input);
                    }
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

    private static Object readConfig(InputStream input) throws IOException {
        String json = new String(ScriptResources.read(input, 65_536), StandardCharsets.UTF_8);
        return GameData.decode(GameData.encodeJson(StrictResourceJson.parse(json, 32), 65_600));
    }
}
