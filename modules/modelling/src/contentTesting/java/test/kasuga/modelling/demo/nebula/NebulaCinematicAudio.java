package test.kasuga.modelling.demo.nebula;

import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;

/** Starts one non-positional mix per cinematic. The deterministic recorder muxes audio separately. */
final class NebulaCinematicAudio {
    private static final SoundEvent MIX = SoundEvent.createVariableRangeEvent(
            ResourceLocation.fromNamespaceAndPath("kasuga_demo", "nebula_homecoming"));
    private static SimpleSoundInstance playing;

    private NebulaCinematicAudio() {}

    static SimpleSoundInstance soundtrack() {
        // The two-argument UI factory applies a 0.25 gain intended for interface clicks.
        // Preserve the headroom and dialogue level of the mastered stereo mix.
        return SimpleSoundInstance.forUI(MIX, 1f, 1f);
    }

    static void tick(float seconds, boolean cinematic) {
        if (Boolean.getBoolean("kasuga.testNebula")) return;
        if (!cinematic) {
            stop();
            return;
        }
        if (playing != null || seconds < 0f || seconds > .25f) return;
        playing = soundtrack();
        Minecraft.getInstance().getSoundManager().play(playing);
    }

    static void stop() {
        if (playing == null) return;
        Minecraft.getInstance().getSoundManager().stop(playing);
        playing = null;
    }
}
