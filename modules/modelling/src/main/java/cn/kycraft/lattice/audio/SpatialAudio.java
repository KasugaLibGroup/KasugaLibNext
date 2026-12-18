package cn.kycraft.lattice.audio;

import cn.kycraft.lattice.Lattice;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.AbstractTickableSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.sound.PlaySoundSourceEvent;
import net.neoforged.neoforge.client.event.sound.PlayStreamingSourceEvent;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Supplier;
import org.jetbrains.annotations.Nullable;

/** Owned, positional sound instances. Streaming/mono are properties of the registered Ogg resource. */
@EventBusSubscriber(modid = Lattice.MODID, value = Dist.CLIENT)
public final class SpatialAudio {
    private static final Set<Voice> VOICES = new LinkedHashSet<>();
    private SpatialAudio() {}
    public static Voice play(SoundEvent sound, SoundSource category, Vec3 position, float gain) {
        return play(sound, category, position, gain, 1, false);
    }

    public static Voice play(SoundEvent sound, SoundSource category, Vec3 position, float gain, float pitch,
                             boolean loop) {
        if (Minecraft.getInstance().level == null) throw new IllegalStateException("A spatial voice requires a client level");
        Voice voice = new Voice(sound, category, position, gain, pitch, loop);
        Minecraft.getInstance().getSoundManager().play(voice);
        VOICES.add(voice);
        return voice;
    }
    public static int activeCount() { return VOICES.size(); }
    @SubscribeEvent public static void tick(ClientTickEvent.Post event) {
        Minecraft minecraft = Minecraft.getInstance();
        for (Voice voice : List.copyOf(VOICES)) voice.update(minecraft);
    }

    @SubscribeEvent public static void startStatic(PlaySoundSourceEvent event) { started(event.getSound()); }
    @SubscribeEvent public static void startStream(PlayStreamingSourceEvent event) { started(event.getSound()); }

    private static void started(SoundInstance instance) {
        if (instance instanceof Voice voice) voice.started = true;
    }

    public enum State { STARTING, PLAYING, FINISHED, FAILED, STOPPED }

    public static final class Voice extends AbstractTickableSoundInstance implements AutoCloseable {
        private final Object level = Minecraft.getInstance().level;
        private int ticks;
        private int waiting;
        private volatile boolean started;
        private State state = State.STARTING;
        private @Nullable Supplier<Vec3> positionSource;

        private Voice(SoundEvent sound, SoundSource category, Vec3 position, float gain, float pitch, boolean loop) {
            super(sound, category, RandomSource.create());
            move(position);
            mix(gain, pitch);
            looping = loop;
            attenuation = SoundInstance.Attenuation.LINEAR;
        }

        @Override public void tick() {}

        private void update(Minecraft minecraft) {
            if (level != minecraft.level || isStopped()) {
                close();
                return;
            }
            if (positionSource != null) {
                Vec3 position = positionSource.get();
                if (position == null) {
                    close();
                    return;
                }
                move(position);
            }
            if (minecraft.isPaused()) return;
            if (started) {
                if (!minecraft.getSoundManager().isActive(this)) {
                    finish(State.FINISHED);
                    return;
                }
                if (minecraft.options.getSoundSourceVolume(getSource()) <= 0) {
                    close();
                    return;
                }
                state = State.PLAYING;
                ticks++;
            } else if (++waiting > 60) {
                finish(State.FAILED);
            }
        }

        public void move(Vec3 position) {
            if (!Double.isFinite(position.lengthSqr())) throw new IllegalArgumentException("Expected a finite sound position");
            x = position.x;
            y = position.y;
            z = position.z;
        }

        /** Follows a client tick position source until it returns null or is explicitly cleared. */
        public void follow(@Nullable Supplier<Vec3> positionSource) {
            this.positionSource = positionSource;
        }

        public void mix(float gain, float pitch) {
            if (!Float.isFinite(gain) || gain < 0 || !Float.isFinite(pitch) || pitch <= 0) {
                throw new IllegalArgumentException("Expected nonnegative gain and positive pitch");
            }
            volume = gain;
            this.pitch = pitch;
        }

        @Override public boolean canStartSilent() { return volume == 0; }
        public State state() { return state; }
        public boolean closed() { return state != State.STARTING && state != State.PLAYING; }
        public float seconds() { return ticks / 20f; }
        public boolean isPlaying() { return !closed() && started && Minecraft.getInstance().getSoundManager().isActive(this); }
        public boolean failedToStart() { return state == State.FAILED; }
        public float gain() { return volume; }
        public float pitch() { return pitch; }
        public boolean looping() { return looping; }
        public Vec3 position() { return new Vec3(x, y, z); }
        /** True when the sound engine applies listener-relative attenuation and panning. */
        public boolean spatial() { return !relative; }
        @Override public void close() { finish(State.STOPPED); }
        private void finish(State end) {
            if (closed()) return;
            state = end;
            positionSource = null;
            stop();
            Minecraft.getInstance().getSoundManager().stop(this);
            VOICES.remove(this);
        }
    }
}
