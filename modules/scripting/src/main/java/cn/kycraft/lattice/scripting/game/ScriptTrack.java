package cn.kycraft.lattice.scripting.game;

import cn.kycraft.lattice.scripting.ScriptException;
import cn.kycraft.lattice.scripting.game.client.ScriptAudioClient;
import cn.kycraft.lattice.scripting.security.Api;
import cn.kycraft.lattice.scripting.value.ReusableScriptHandle;
import cn.kycraft.lattice.scripting.value.ScriptFunction;
import cn.kycraft.lattice.scripting.value.ScriptValue;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;

public final class ScriptTrack implements ReusableScriptHandle {
    private final ScriptGame game;
    private final ResourceLocation id;

    ScriptTrack(ScriptGame game, ResourceLocation id) {
        this.game = game;
        this.id = id;
    }

    @Api public String id() { return id.toString(); }

    @Api public void get(ScriptFunction callback) throws ScriptException {
        game.call(callback, () -> {
            game.runtime.requireClient();
            return ScriptAudioClient.track(id);
        });
    }

    @Api public void play(Number x, Number y, Number z, ScriptValue options, ScriptFunction callback)
            throws ScriptException {
        Vec3 pos = ScriptSound.position(x, y, z);
        ScriptSound.Options mix = ScriptSound.Options.parse(options, true, false);
        game.call(callback, () -> {
            game.runtime.requireClient();
            return ScriptSoundVoice.own(game, ScriptAudioClient.playTrack(id, pos, mix.volume(), mix.pitch(), mix.loop()));
        });
    }
}
