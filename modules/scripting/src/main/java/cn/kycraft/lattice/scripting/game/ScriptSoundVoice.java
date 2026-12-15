package cn.kycraft.lattice.scripting.game;

import cn.kycraft.lattice.scripting.ScriptException;
import cn.kycraft.lattice.scripting.security.Api;
import cn.kycraft.lattice.scripting.value.ReusableScriptHandle;
import cn.kycraft.lattice.scripting.value.ScriptFunction;
import net.minecraft.world.phys.Vec3;

import java.util.Map;
import java.util.function.Supplier;
import org.jetbrains.annotations.Nullable;

public final class ScriptSoundVoice implements ReusableScriptHandle, ScriptHostResources.Resource {
    public interface Playback {
        boolean isClosed();
        Map<String, Object> snapshot();
        void move(Vec3 position);
        void mix(float volume, float pitch);
        float gain();
        float pitch();
        void follow(@Nullable Supplier<Vec3> source);
        void close();
    }

    private final ScriptGame game;
    private final Playback playback;
    private float gain;
    private float pitch;
    private @Nullable ScriptAudioBus bus;

    private ScriptSoundVoice(ScriptGame game, Playback playback) {
        this.game = game;
        this.playback = playback;
        gain = playback.gain();
        pitch = playback.pitch();
    }

    static ScriptSoundVoice own(ScriptGame game, Playback playback) {
        ScriptSoundVoice handle = new ScriptSoundVoice(game, playback);
        game.hostResources.add(handle);
        return handle;
    }

    @Api public void get(ScriptFunction callback) throws ScriptException {
        game.call(callback, playback::snapshot);
    }

    @Api public void move(Number x, Number y, Number z, ScriptFunction callback) throws ScriptException {
        Vec3 position = ScriptSound.position(x, y, z);
        game.call(callback, () -> {
            if (isClosed()) return false;
            playback.follow(null);
            playback.move(position);
            return true;
        });
    }

    @Api public void mix(Number rawVolume, Number rawPitch, ScriptFunction callback) throws ScriptException {
        float volume = rawVolume.floatValue();
        float pitch = rawPitch.floatValue();
        if (!Float.isFinite(volume) || volume < 0 || volume > 16 || !Float.isFinite(pitch) || pitch < 0.5F || pitch > 2) {
            throw new IllegalArgumentException("Volume must be in [0, 16] and pitch in [0.5, 2]");
        }
        game.call(callback, () -> {
            if (isClosed()) return false;
            this.gain = volume;
            this.pitch = pitch;
            applyMix();
            return true;
        });
    }

    @Api public void follow(ScriptSceneNode node, Number x, Number y, Number z, ScriptFunction callback)
            throws ScriptException {
        if (!node.belongsTo(game)) throw new IllegalArgumentException("Scene node belongs to another package");
        Vec3 offset = ScriptSound.position(x, y, z);
        game.call(callback, () -> {
            if (isClosed()) return false;
            Vec3 position = node.worldPosition(offset);
            if (position == null) throw new IllegalStateException("Scene node is closed");
            playback.move(position);
            playback.follow(() -> node.worldPosition(offset));
            return true;
        });
    }

    @Api public void route(ScriptAudioBus next, ScriptFunction callback) throws ScriptException {
        if (next.game != game) throw new IllegalArgumentException("Audio bus belongs to another package");
        game.call(callback, () -> {
            if (isClosed()) return false;
            if (bus != null) bus.remove(this);
            bus = next;
            next.add(this);
            applyMix();
            return true;
        });
    }

    @Api public void clearRoute(ScriptFunction callback) throws ScriptException {
        game.call(callback, () -> {
            if (isClosed() || bus == null) return false;
            bus.remove(this);
            bus = null;
            applyMix();
            return true;
        });
    }

    void applyMix() { playback.mix(gain * (bus == null ? 1 : bus.gain()), pitch); }

    @Api public void stop(ScriptFunction callback) throws ScriptException {
        game.call(callback, () -> {
            if (isClosed()) return false;
            close();
            return true;
        });
    }

    @Override public boolean isClosed() {
        if (!playback.isClosed()) return false;
        if (bus != null) {
            bus.remove(this);
            bus = null;
        }
        return true;
    }

    @Override public void close() {
        playback.close();
        isClosed();
    }
}
