package cn.kycraft.lattice.scripting.game;

import cn.kycraft.lattice.scripting.security.Api;
import cn.kycraft.lattice.scripting.value.ReusableScriptHandle;
import net.minecraft.resources.ResourceLocation;

/** Provides sound playback and audio controls for script-created scenes. */
public final class ScriptAudio implements ReusableScriptHandle {
    private final ScriptGame game;
    private final GameHandles<ResourceLocation, ScriptSound> sounds = new GameHandles<>();
    private final GameHandles<ResourceLocation, ScriptTrack> tracks = new GameHandles<>();
    private final GameHandles<String, ScriptAudioBus> buses = new GameHandles<>();

    ScriptAudio(ScriptGame game) { this.game = game; }

    @Api public ScriptSound sound(String id) {
        game.requireOwner();
        return sounds.get(GameData.id(id), key -> new ScriptSound(game, key));
    }

    @Api public ScriptTrack track(String resource) {
        game.requireOwner();
        return tracks.get(GameData.id(resource), key -> new ScriptTrack(game, key));
    }

    @Api public ScriptAudioBus bus(String id) {
        game.requireOwner();
        game.runtime.requireClient();
        return buses.get(GameData.name(id), key -> new ScriptAudioBus(game, key));
    }
}
