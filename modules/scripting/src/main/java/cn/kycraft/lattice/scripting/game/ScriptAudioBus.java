package cn.kycraft.lattice.scripting.game;

import cn.kycraft.lattice.scripting.ScriptException;
import cn.kycraft.lattice.scripting.security.Api;
import cn.kycraft.lattice.scripting.value.ReusableScriptHandle;
import cn.kycraft.lattice.scripting.value.ScriptFunction;

import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/** Package-local gain shared by multiple voices. Mutations run on the client thread. */
public final class ScriptAudioBus implements ReusableScriptHandle {
    final ScriptGame game;
    private final String id;
    private final Set<ScriptSoundVoice> voices = new HashSet<>();
    private float gain = 1;

    ScriptAudioBus(ScriptGame game, String id) {
        this.game = game;
        this.id = id;
    }

    @Api public String id() { return id; }
    @Api public void get(ScriptFunction callback) throws ScriptException {
        game.call(callback, () -> Map.of("id", id, "gain", gain, "voices", voices.size()));
    }

    @Api public void volume(Number rawGain, ScriptFunction callback) throws ScriptException {
        float value = rawGain.floatValue();
        if (!Float.isFinite(value) || value < 0 || value > 1) {
            throw new IllegalArgumentException("Audio bus gain must be in [0, 1]");
        }
        game.call(callback, () -> {
            gain = value;
            for (ScriptSoundVoice voice : voices) voice.applyMix();
            return true;
        });
    }

    float gain() { return gain; }
    void add(ScriptSoundVoice voice) { voices.add(voice); }
    void remove(ScriptSoundVoice voice) { voices.remove(voice); }
}
