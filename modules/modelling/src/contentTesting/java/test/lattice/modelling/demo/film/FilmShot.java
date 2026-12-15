package test.lattice.modelling.demo.film;

import cn.kycraft.lattice.rendering.output.WorldCameraView;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Keyframed camera path for one film, sampled by elapsed seconds.
 *
 * <p>Pure value type: it owns no game state, so the choreography of a website cinematic can be
 * driven frame by frame from a recorded clock and checked without a client.</p>
 */
public final class FilmShot {
    /** One pose on the path. Times are absolute seconds from the first frame. */
    public record Key(double time, double x, double y, double z,
                      float yaw, float pitch, float roll, float fov, boolean linear) {
        public Key {
            if (!Double.isFinite(time) || time < 0) {
                throw new IllegalArgumentException("Key time must be finite and non-negative");
            }
            if (!Double.isFinite(x) || !Double.isFinite(y) || !Double.isFinite(z)) {
                throw new IllegalArgumentException("Key position must be finite");
            }
            if (!Float.isFinite(yaw) || !Float.isFinite(pitch) || !Float.isFinite(roll) || !Float.isFinite(fov)) {
                throw new IllegalArgumentException("Key angles must be finite");
            }
            if (fov <= 0 || fov >= 180) {
                throw new IllegalArgumentException("Key FOV must be between 0 and 180 degrees");
            }
        }

        /** Eased key without roll. */
        public static Key of(double time, double x, double y, double z, float yaw, float pitch, float fov) {
            return new Key(time, x, y, z, yaw, pitch, 0, fov, false);
        }

        /** Constant-speed key, used for dolly tracks where easing would read as a heartbeat. */
        public static Key linear(double time, double x, double y, double z, float yaw, float pitch, float fov) {
            return new Key(time, x, y, z, yaw, pitch, 0, fov, true);
        }

        public Key withRoll(float value) {
            return new Key(time, x, y, z, yaw, pitch, value, fov, linear);
        }
    }

    private final List<Key> keys;
    private final double duration;

    public FilmShot(List<Key> keys) {
        if (keys == null || keys.size() < 2) {
            throw new IllegalArgumentException("A film path needs at least two keyframes");
        }
        List<Key> sorted = new ArrayList<>(keys);
        sorted.sort(Comparator.comparingDouble(Key::time));
        for (int index = 1; index < sorted.size(); index++) {
            if (sorted.get(index).time() <= sorted.get(index - 1).time()) {
                throw new IllegalArgumentException("Keyframe times must be strictly increasing");
            }
        }
        this.keys = List.copyOf(sorted);
        this.duration = this.keys.get(this.keys.size() - 1).time();
    }

    public double durationSeconds() {
        return duration;
    }

    public List<Key> keys() {
        return keys;
    }

    /** Samples the path, clamping outside the endpoints. The size comes from the recording. */
    public WorldCameraView sample(double seconds, int width, int height) {
        if (!Double.isFinite(seconds)) throw new IllegalArgumentException("Film time must be finite");
        if (width <= 0 || height <= 0) throw new IllegalArgumentException("Film size must be positive");
        double time = Math.clamp(seconds, 0, duration);
        int next = 1;
        while (next < keys.size() - 1 && time >= keys.get(next).time()) next++;
        Key from = keys.get(next - 1);
        Key to = keys.get(next);
        double span = to.time() - from.time();
        double progress = span <= 0 ? 0 : (time - from.time()) / span;
        if (!to.linear()) progress = progress * progress * (3 - 2 * progress);
        return new WorldCameraView(
                mix(from.x(), to.x(), progress),
                mix(from.y(), to.y(), progress),
                mix(from.z(), to.z(), progress),
                (float) mix(from.yaw(), to.yaw(), progress),
                (float) mix(from.pitch(), to.pitch(), progress),
                (float) mix(from.roll(), to.roll(), progress),
                (float) mix(from.fov(), to.fov(), progress),
                width,
                height);
    }

    private static double mix(double from, double to, double progress) {
        return from + (to - from) * progress;
    }
}
