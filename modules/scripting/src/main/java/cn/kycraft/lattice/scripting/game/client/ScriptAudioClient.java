package cn.kycraft.lattice.scripting.game.client;

import cn.kycraft.lattice.audio.SceneTrack;
import cn.kycraft.lattice.audio.SpatialAudio;
import cn.kycraft.lattice.scripting.game.ScriptSoundVoice;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.phys.Vec3;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Supplier;
import org.jetbrains.annotations.Nullable;

public final class ScriptAudioClient {
    private ScriptAudioClient() {}

    public static Map<String, Object> track(ResourceLocation id) {
        SceneTrack track = SceneTrack.load(id);
        return Map.of("id", id.toString(), "title", track.title(), "artist", track.artist(), "album", track.album(),
                "durationSeconds", track.durationSeconds(), "sound", track.sound().toString(),
                "audioFile", track.audioFile().toString(), "available", track.available());
    }

    public static ScriptSoundVoice.Playback play(SoundEvent event, SoundSource category, Vec3 position, float volume,
                                                  float pitch, boolean loop) {
        return new Playback(SpatialAudio.play(event, category, position, volume, pitch, loop));
    }

    public static ScriptSoundVoice.Playback playTrack(ResourceLocation track, Vec3 position, float volume, float pitch,
                                                       boolean loop) {
        return new Playback(SceneTrack.load(track).playAt(position, volume, pitch, loop));
    }

    private record Playback(SpatialAudio.Voice voice) implements ScriptSoundVoice.Playback {
        @Override public boolean isClosed() { return voice.closed(); }
        @Override public void close() { voice.close(); }
        @Override public void move(Vec3 position) { voice.move(position); }
        @Override public void mix(float volume, float pitch) { voice.mix(volume, pitch); }
        @Override public float gain() { return voice.gain(); }
        @Override public float pitch() { return voice.pitch(); }
        @Override public void follow(@Nullable Supplier<Vec3> source) { voice.follow(source); }

        @Override public Map<String, Object> snapshot() {
            Vec3 position = voice.position();
            return Map.of("state", voice.state().name().toLowerCase(Locale.ROOT), "seconds", voice.seconds(),
                    "position", List.of(position.x, position.y, position.z), "volume", voice.gain(),
                    "pitch", voice.pitch(), "loop", voice.looping());
        }
    }
}
