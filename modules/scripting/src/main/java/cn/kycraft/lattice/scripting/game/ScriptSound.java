package cn.kycraft.lattice.scripting.game;

import cn.kycraft.lattice.scripting.ScriptException;
import cn.kycraft.lattice.scripting.game.client.ScriptAudioClient;
import cn.kycraft.lattice.scripting.security.Api;
import cn.kycraft.lattice.scripting.value.ReusableScriptHandle;
import cn.kycraft.lattice.scripting.value.ScriptFunction;
import cn.kycraft.lattice.scripting.value.ScriptValue;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
import net.minecraft.network.protocol.game.ClientboundStopSoundPacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.phys.Vec3;

import java.util.Map;
import java.util.UUID;

public final class ScriptSound implements ReusableScriptHandle {
    private final ScriptGame game;
    private final ResourceLocation id;

    ScriptSound(ScriptGame game, ResourceLocation id) {
        this.game = game;
        this.id = id;
    }

    @Api public String id() { return id.toString(); }

    @Api public void get(ScriptFunction callback) throws ScriptException {
        game.call(callback, () -> {
            SoundEvent event = resolve().value();
            return Map.of("id", id(), "rangeAtVolumeOne", event.getRange(1), "rangeAtVolumeTwo", event.getRange(2));
        });
    }

    @Api public void broadcast(String dimension, Number x, Number y, Number z, ScriptValue options,
                               ScriptFunction callback) throws ScriptException {
        ResourceLocation world = GameData.id(dimension);
        Vec3 pos = position(x, y, z);
        Options mix = Options.parse(options, false, true);
        game.call(callback, () -> {
            ServerLevel level = game.runtime.level(world);
            level.playSeededSound(null, pos.x, pos.y, pos.z, resolve(), mix.category, mix.volume, mix.pitch, level.random.nextLong());
            return true;
        });
    }

    @Api public void playFor(String player, Number x, Number y, Number z, ScriptValue options,
                             ScriptFunction callback) throws ScriptException {
        UUID target = UUID.fromString(player);
        Vec3 pos = position(x, y, z);
        Options mix = Options.parse(options, false, true);
        game.call(callback, () -> {
            ServerPlayer online = game.runtime.player(target);
            online.connection.send(new ClientboundSoundPacket(resolve(), mix.category, pos.x, pos.y, pos.z, mix.volume,
                    mix.pitch, online.getRandom().nextLong()));
            return true;
        });
    }

    @Api public void stopFor(String player, String category, ScriptFunction callback) throws ScriptException {
        UUID target = UUID.fromString(player);
        SoundSource source = category(category);
        game.call(callback, () -> {
            game.runtime.player(target).connection.send(new ClientboundStopSoundPacket(id, source));
            return true;
        });
    }

    @Api public void playLocal(Number x, Number y, Number z, ScriptValue options, ScriptFunction callback)
            throws ScriptException {
        Vec3 pos = position(x, y, z);
        Options mix = Options.parse(options, true, true);
        game.call(callback, () -> {
            game.runtime.requireClient();
            return ScriptSoundVoice.own(game, ScriptAudioClient.play(resolve().value(), mix.category, pos,
                    mix.volume, mix.pitch, mix.loop));
        });
    }

    private Holder<SoundEvent> resolve() {
        return BuiltInRegistries.SOUND_EVENT.getHolder(id)
                .orElseThrow(() -> new IllegalArgumentException("Unknown sound event: " + id));
    }

    static SoundSource category(String category) {
        for (SoundSource source : SoundSource.values()) {
            if (source.getName().equals(category)) return source;
        }
        throw new IllegalArgumentException("Unknown sound category: " + category);
    }

    static Vec3 position(Number rawX, Number rawY, Number rawZ) {
        double x = GameData.coordinate(rawX);
        double y = GameData.coordinate(rawY);
        double z = GameData.coordinate(rawZ);
        if (!Double.isFinite(x) || !Double.isFinite(y) || !Double.isFinite(z)
                || Math.max(Math.max(Math.abs(x), Math.abs(y)), Math.abs(z)) > 30_000_000) {
            throw new IllegalArgumentException("Sound position must be within Minecraft coordinate limits");
        }
        return new Vec3(x, y, z);
    }

    record Options(SoundSource category, float volume, float pitch, boolean loop) {
        static Options parse(ScriptValue value, boolean local, boolean withCategory) throws ScriptException {
            ScriptContentDefinitions.Options fields = new ScriptContentDefinitions.Options(GameData.object(value));
            SoundSource category = withCategory ? ScriptSound.category(fields.string("category", "master")) : SoundSource.RECORDS;
            Options options = new Options(category, fields.number("volume", 1, 0, 16),
                    fields.number("pitch", 1, 0.5F, 2), local && fields.flag("loop", false));
            fields.finish();
            return options;
        }
    }
}
