package test.lattice.modelling.demo.nebula;

import cn.kycraft.lattice.rendering.models.uml.dynamic.math.Easing;
import cn.kycraft.lattice.rendering.output.WorldCameraView;
import cn.kycraft.lattice.rendering.output.camera.CameraAnimationClip;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;

/** One deterministic orbital scene, staged in berth coordinates (+Z along the departure lane). */
final class NebulaCinematic {
    static final int DURATION = 100;
    static final float LAUNCH = 11.5f, RENDEZVOUS = 18f, HULL_PASS = 35f, DOCKING = 58f;
    static final float LOCK = 71.3f, SEALED = 73f;
    static final float IMPULSE_IGNITION = 74.9f, DEPART = 75.4f;
    static final float PORT_REVEAL = 77.6f, FOLLOW = 83.7f;
    static final float WARP_CHARGE = 90f, IGNITION = 93.3f;
    static final float DEFLECTOR_PASS = 49.4f;
    static final float COLLECTOR_PASS = 52.25f, PYLON_PASS = 55.55f;
    static final float FIN_PASS = 90.375f, WARP_WIDE = 92.625f;
    static final float BAY_Z = -.182f, LANDING_Z = BAY_Z + .043f;
    static final float BAY_CENTER = -.0543f, DECK = -.0708f;
    static final Vec3 BERTH_BLOCKS = new Vec3(0, 513.62, 576);
    private static final double BLOCKS_PER_MODEL_UNIT = 725.0 / 1.1331;
    private static final double BLOCKS_PER_RENDER_UNIT = BLOCKS_PER_MODEL_UNIT / NebulaFlight.SHIP_SCALE;
    static final float METRES_PER_MODEL_UNIT = (float) BLOCKS_PER_MODEL_UNIT;
    static final float METRES_PER_RENDER_UNIT = METRES_PER_MODEL_UNIT / NebulaFlight.SHIP_SCALE;
    // Forward extent of the radiator bank, and the aft point of the nacelles.
    static final float STATION_FORWARD_LIMIT = 1.963f, STERN = -.560f;
    static final float IMPULSE_X = .05544f, IMPULSE_Y = .054f, IMPULSE_Z = .03412f;
    private static final float IMPULSE_SPEED = 275f / METRES_PER_MODEL_UNIT;
    private static final float IMPULSE_RAMP = 7.8f;
    private static final float WARP_DELAY = IGNITION - 8.5f;
    private static final NebulaFlight.Pose BERTH = NebulaFlight.sample(8);
    private static final Easing SETTLE = Easing.quinticHermite(0, 0, 0, 0);
    private static final Easing GLIDE = Easing.quinticHermite(.82, .82, 0, 0);
    private static final float[] SHUTTLE_TIMES = { LAUNCH, 14.5f, RENDEZVOUS, 22.5f, 29, 35, 45, DOCKING,
            62.2f, 65.2f, 68.6f, LOCK };
    private static final CameraAnimationClip.Track SHUTTLE_X = track(CameraAnimationClip.Channel.X,
            .640f,.510f,.334f,.168f,.089f,.063f,.063f,.053f,.032f,0,0,0);
    private static final CameraAnimationClip.Track SHUTTLE_Y = track(CameraAnimationClip.Channel.Y,
            .064f,.064f,.069f,.075f,.036f,-.010f,-.029f,-.032f,BAY_CENTER,BAY_CENTER,-.057f,DECK+.00256f);
    private static final CameraAnimationClip.Track SHUTTLE_Z = track(CameraAnimationClip.Channel.Z,
            -1.309f,-1.309f,-1.286f,-1.230f,-1.012f,-.766f,-.596f,
            BAY_Z-.214f,BAY_Z-.123f,BAY_Z-.030f,BAY_Z+.021f,LANDING_Z);

    private NebulaCinematic() {}

    static boolean enabled() { return Boolean.getBoolean("lattice.nebula.cinematic"); }

    static float warpTime(float time) {
        // Clearance is an additional constraint on the timeline. Earlier edits to the
        // launch ramp cannot make the nacelles begin charging inside the port envelope.
        if (time < WARP_CHARGE || clearanceMetres(time) < 1_000f) return -1f;
        return time - WARP_DELAY;
    }

    static float clearanceMetres(float time) {
        return (impulseDistance(time) + STERN - STATION_FORWARD_LIMIT) * METRES_PER_MODEL_UNIT;
    }

    static float impulsePower(float time) {
        return settle(time, IMPULSE_IGNITION, DEPART + 1.4f)
                * (1f - .39f * settle(time, 82f, 89.1f)) * (1f - settle(time, IGNITION - .25f, IGNITION + .18f));
    }

    // Integrate a smoothstep velocity ramp. The warp displacement is added separately.
    static float impulseDistance(float time) {
        return distance(time - DEPART, IMPULSE_RAMP, IMPULSE_SPEED);
    }

    private static float distance(float elapsed, float ramp, float speed) {
        if (elapsed <= 0) return 0;
        if (elapsed >= ramp) return speed * (elapsed - ramp * .5f);
        float u = elapsed / ramp;
        return speed * ramp * u * u * u * (1 - .5f * u);
    }

    static float berthDistance(float time) {
        return impulseDistance(time) + distance(time - IGNITION, .98f, 12.8f);
    }

    static NebulaFlight.Pose pose(float time) {
        return new NebulaFlight.Pose(berthPoint(new Vector3f(0, 0, berthDistance(time))),
                BERTH.right(), BERTH.up(), BERTH.forward());
    }

    static Vector3f berthOrigin() { return new Vector3f(BERTH.position()); }

    // The quay, ship and camera share one Minecraft anchor. Keep the full
    // world coordinates in doubles until the last conversion for the GPU.
    static Vec3 berthBlocks(Vector3f local) {
        return BERTH_BLOCKS.add(axis(BERTH.right(), local.x))
                .add(axis(BERTH.up(), local.y)).add(axis(BERTH.forward(), local.z));
    }

    private static Vec3 axis(Vector3f direction, float distance) {
        double blocks = distance * BLOCKS_PER_MODEL_UNIT;
        return new Vec3(direction.x * blocks, direction.y * blocks, direction.z * blocks);
    }

    static Vec3 toBlocks(Vector3f point) {
        Vector3f origin = BERTH.position();
        return BERTH_BLOCKS.add(((double) point.x - origin.x) * BLOCKS_PER_RENDER_UNIT,
                ((double) point.y - origin.y) * BLOCKS_PER_RENDER_UNIT,
                ((double) point.z - origin.z) * BLOCKS_PER_RENDER_UNIT);
    }

    static Vector3f toRender(Vec3 blocks) {
        Vec3 offset = blocks.subtract(BERTH_BLOCKS).scale(1.0 / BLOCKS_PER_RENDER_UNIT);
        Vector3f origin = BERTH.position();
        return new Vector3f((float) (offset.x + origin.x), (float) (offset.y + origin.y),
                (float) (offset.z + origin.z));
    }

    static Vector3f berthPoint(Vector3f local) { return toRender(berthBlocks(local)); }

    static Vector3f stellarDirection() {
        return new Vector3f(BERTH.right()).mul(-.62f).fma(.53f, BERTH.up()).fma(.57f, BERTH.forward()).normalize();
    }

    record Shuttle(Vector3f position, float yaw, float pitch, float bank, float doorOpen, float throttle) {}

    static Shuttle shuttle(float time) {
        Vector3f position = shuttlePosition(time);
        Vector3f velocity = shuttlePosition(time + .04f).sub(shuttlePosition(time - .04f));
        float speed = (float) Math.hypot(velocity.x, velocity.z);
        float yaw = speed < 1e-6f ? (time < RENDEZVOUS ? (float) (-Math.PI * .5) : 0f)
                : (float) Math.atan2(velocity.x, velocity.z);
        float pitch = speed < 1e-6f ? 0f : Math.clamp(-(float) Math.atan2(velocity.y, speed), -.19f, .19f);
        float bank = .13f * (settle(time, 16f, 21f) - settle(time, 24f, 27f))
                - .09f * (settle(time, 58f, 61f) - settle(time, 62f, 64.8f));
        float door = settle(time, 56f, 60.5f) - settle(time, LOCK, SEALED);
        float throttle = (.25f + .75f * settle(time, LAUNCH - 1, RENDEZVOUS))
                * settle(time, LAUNCH - 2f, LAUNCH) * (1f - settle(time, 64f, LOCK));
        return new Shuttle(position, yaw, pitch, bank, door, throttle);
    }

    private static Vector3f shuttlePosition(float time) {
        return new Vector3f((float) SHUTTLE_X.sample(time), (float) SHUTTLE_Y.sample(time), (float) SHUTTLE_Z.sample(time));
    }

    private static CameraAnimationClip.Track track(CameraAnimationClip.Channel channel, float... values) {
        double[] slopes = new double[values.length];
        for (int i = 1; i < values.length - 1; i++) {
            double left = (values[i] - values[i - 1]) / (SHUTTLE_TIMES[i] - SHUTTLE_TIMES[i - 1]);
            double right = (values[i + 1] - values[i]) / (SHUTTLE_TIMES[i + 1] - SHUTTLE_TIMES[i]);
            if (left * right > 0) slopes[i] = 2 * left * right / (left + right);
        }
        List<CameraAnimationClip.Keyframe> keys = new ArrayList<>();
        for (int i = 0; i < values.length; i++) {
            Easing easing = Easing.linear();
            if (i + 1 < values.length && values[i + 1] != values[i]) {
                double scale = (SHUTTLE_TIMES[i + 1] - SHUTTLE_TIMES[i]) / (values[i + 1] - values[i]);
                easing = Easing.quinticHermite(slopes[i] * scale, slopes[i + 1] * scale, 0, 0);
            }
            keys.add(new CameraAnimationClip.Keyframe(SHUTTLE_TIMES[i], values[i], easing));
        }
        return new CameraAnimationClip.Track(channel, keys);
    }

    static WorldCameraView camera(NebulaFlight.Pose craft, NebulaFlight.WarpState warp, float time,
                                  int width, int height, float azimuth, float elevation) {
        Shot shot = shot(time);
        Vec3 cameraBlocks = berthBlocks(shot.eye());
        Vector3f eye = toRender(cameraBlocks);
        Vector3f direction = berthBlocks(shot.aim()).subtract(cameraBlocks).toVector3f().normalize();
        Vector3f right = new Vector3f(direction).cross(0, 1, 0).normalize();
        Vector3f up = new Vector3f(right).cross(direction);
        float level = degrees(Math.atan2(craft.up().dot(right), craft.up().dot(up)));
        float yaw = degrees(Math.atan2(-direction.x, direction.z));
        float pitch = -degrees(Math.atan2(direction.y, Math.hypot(direction.x, direction.z)));
        return new WorldCameraView(eye.x, eye.y, eye.z, yaw + azimuth, pitch + elevation,
                level + shot.roll(), shot.fov(), width, height);
    }

    static Vector3f world(NebulaFlight.Pose craft, Vector3f local) {
        return new Vector3f(craft.position()).fma(local.x * NebulaFlight.SHIP_SCALE, craft.right())
                .fma(local.y * NebulaFlight.SHIP_SCALE, craft.up())
                .fma(local.z * NebulaFlight.SHIP_SCALE, craft.forward());
    }

    private record Shot(Vector3f eye, Vector3f aim, float roll, float fov) {}

    private static Shot shot(float time) {
        if (time < RENDEZVOUS) return station(time);
        if (time < HULL_PASS) return rendezvous(time);
        if (time < DOCKING) return hull(time);
        if (time < SEALED) return dock(time);
        if (time < WARP_CHARGE) return departure(time);
        return warp(time);
    }

    private static Shot station(float time) {
        float t = glide(time, 0, RENDEZVOUS);
        float follow = settle(time, 10.8f, RENDEZVOUS);
        Vector3f eye = blend(.275f,.192f,-1.884f, .166f,.137f,-1.487f, t);
        Vector3f aim = blend(.950f,.112f,-1.180f, .585f,.109f,-1.280f, t);
        Vector3f boat = shuttlePosition(time);
        Vector3f chase = new Vector3f(boat).add(-.088f,.025f,-.122f);
        eye.lerp(chase, follow);
        aim.lerp(approachAim(boat, 0), follow);
        return new Shot(eye, aim, 1.8f - 3.3f * follow, 33 + 2 * follow);
    }

    private static Shot rendezvous(float time) {
        // Hold on the transfer galleries as Seven clears the terminal, then
        // pan onto the docking axis. The boat settles into the lower left.
        float t = settle(time, 19.5f, HULL_PASS);
        Vector3f boat = shuttlePosition(time);
        Vector3f eye = new Vector3f(boat).add(blend(-.088f,.025f,-.122f, -.008f,.012f,-.183f, t));
        return new Shot(eye, approachAim(boat, t), -1.5f + 3.2f*t, 35 - 12*t);
    }

    private static Vector3f approachAim(Vector3f boat, float t) {
        return new Vector3f(boat).add(-.013f - .015f*t,.004f + .012f*t,.052f + .022f*t);
    }

    private static Shot hull(float time) {
        if (time < 42.8f) {
            float t = glide(time, HULL_PASS, 42.8f);
            // Skim the port lip, then clear the lettering on an unbroken crane move.
            Vector3f a = blend(-.123f,.0755f,.502f, -.108f,.089f,.529f,t);
            Vector3f b = blend(-.108f,.089f,.529f, -.066f,.136f,.661f,t);
            Vector3f c = blend(-.066f,.136f,.661f, -.031f,.147f,.646f,t);
            a.lerp(b, t);
            b.lerp(c, t);
            Vector3f eye = a.lerp(b, t);
            return new Shot(eye, blend(-.030f,.069f,.474f, -.010f,.078f,.438f,t), -2 + 3*t, 43);
        }
        if (time < 47.6f) {
            float t = glide(time, 42.8f, 47.6f);
            return new Shot(blend(-.147f,.107f,.451f, -.085f,.129f,.355f,t),
                    blend(.011f,.104f,.343f, .031f,.107f,.290f,t), -3 + 3*t, 37);
        }
        if (time < DEFLECTOR_PASS) {
            float t = glide(time, 47.6f, DEFLECTOR_PASS);
            return new Shot(blend(-.337f,.055f,.469f, -.315f,.027f,.349f,t),
                    blend(-.094f,.051f,.497f, -.188f,.037f,.258f,t), -2 + 2*t, 38);
        }
        if (time < COLLECTOR_PASS) {
            float t = glide(time, DEFLECTOR_PASS, COLLECTOR_PASS);
            return new Shot(blend(-.123f,-.121f,.490f, -.235f,-.134f,.362f,t),
                    blend(-.010f,-.042f,.238f, -.023f,-.040f,.193f,t), -2f + 3*t, 40f);
        }
        if (time < PYLON_PASS) {
            float t = glide(time, COLLECTOR_PASS, PYLON_PASS);
            return new Shot(blend(-.181f,.162f,.152f, -.253f,.070f,.055f,t),
                    blend(-.112f,.095f,.009f, -.115f,.091f,-.008f,t), -2f + 3*t, 37f);
        }
        float t = glide(time, PYLON_PASS, DOCKING);
        return new Shot(blend(-.229f,-.103f,.020f, -.246f,-.084f,-.172f,t),
                blend(-.070f,-.019f,-.038f, -.072f,-.018f,-.084f,t), 1f - 2*t, 41);
    }

    private static Shot dock(float time) {
        Vector3f boat = shuttlePosition(time);
        float align = settle(time, DOCKING, 65.2f);
        float back = settle(time, 69.1f, SEALED);
        // Close in relative to the moving stern. A world-space blend can overtake the shuttle.
        Vector3f eye = new Vector3f(boat).add(blend(.067f,.019f,-.137f, .008f,-.0057f,-.056f,align));
        eye.lerp(new Vector3f(.008f,-.060f,BAY_Z-.086f), settle(time, 65.2f, 67.5f));
        eye.add(-.098f*back, .038f*back, -.239f*back);
        Vector3f aim = new Vector3f(boat).add(-.016f,.007f,.072f);
        aim.lerp(new Vector3f(0,-.052f,BAY_Z+.034f), align);
        return new Shot(eye, aim, -2.5f*(1-align), 38 + 2*align);
    }

    private static Shot departure(float time) {
        float shipZ = berthDistance(time);
        if (time < PORT_REVEAL) {
            float t = glide(time, SEALED, PORT_REVEAL);
            Vector3f eye = blend(-.052f,.149f,-.294f, -.067f,.193f,-.512f,t).add(0,0,shipZ);
            return new Shot(eye, new Vector3f(0,.06f,shipZ+.077f), -1.6f + t, 36f);
        }
        if (time < FOLLOW) {
            float t = glide(time, PORT_REVEAL, FOLLOW);
            Vector3f eye = blend(-3.60f,2.19f,-3.12f, -4.68f,2.00f,-2.74f,t);
            return new Shot(eye, new Vector3f(1.83f,.13f,-.26f + .35f*shipZ), -1.2f, 42f);
        }
        if (time < 87.4f) {
            float t = glide(time, FOLLOW, 87.4f);
            Vector3f eye = blend(-1.32f,-.36f,.78f, -1.54f,-.25f,.18f,t).add(0,0,shipZ);
            return new Shot(eye, new Vector3f(0,.008f,shipZ+.008f), 1.5f - 2*t, 34f);
        }
        float t = settle(time, 87.4f, WARP_CHARGE);
        Vector3f eye = blend(-1.35f,.51f,-1.37f, -2.20f,.78f,-1.45f,t).add(0,0,shipZ);
        return new Shot(eye, new Vector3f(.04f,.037f,shipZ-.045f), -1f+t, 34f);
    }

    private static Shot warp(float time) {
        if (time >= FIN_PASS && time < WARP_WIDE) {
            float t = glide(time, FIN_PASS, WARP_WIDE);
            float offset = berthDistance(time);
            Vector3f eye = blend(-.389f,.163f,-.517f, -.321f,.182f,-.670f,t).add(0,0,offset);
            Vector3f aim = blend(-.116f,.073f,-.448f, -.116f,.081f,-.466f,t).add(0,0,offset);
            return new Shot(eye, aim, -2f + 2*t, 32f);
        }
        float charge = settle(time, WARP_CHARGE, IGNITION);
        float age = time - IGNITION;
        float pull = settle(age, -.86f, .48f);
        float recovery = settle(age, .46f, 3.25f);
        float lag = distance(age - .36f, .9f, 1f);
        float shipZ = berthDistance(time);
        // Match the dolly to the recovering lens, then let the ship outrun the camera.
        float fov = 34f - 6f*settle(age, -1.52f, -.25f) + 40f*settle(age, .025f, .46f) - 28f*recovery;
        float dolly = time < IGNITION + .46f ? 1f
                : (float) (Math.tan(Math.toRadians(34)) / Math.tan(Math.toRadians(fov * .5)));
        float impact = settle(age, -.65f, .01f);
        Vector3f eye = new Vector3f(-2.20f + .25f*charge - 1.27f*pull - .56f*impact,
                .78f - .18f*charge + .54f*pull, -1.45f + .34f*charge - .83f*pull);
        eye.mul(dolly).add(-.36f*lag, .095f*lag, shipZ - 1.04f*lag);
        float trail = .045f + .58f*settle(age, .06f, .85f) + .55f*recovery + .18f*lag;
        Vector3f aim = new Vector3f(.04f, .037f, shipZ - trail);
        float shock = settle(age, -.13f, .055f) * (float) Math.exp(-3.35f * Math.max(0f, age - .055f));
        aim.x += shock * .052f * (float) Math.sin(31f*age);
        aim.y += shock * .065f * (float) Math.sin(43f*age + 1.2f);
        float roll = -2.5f*charge*(1-recovery) + 1.38f*shock*(float) Math.sin(36f*age - .5f);
        return new Shot(eye, aim, roll, fov);
    }

    private static Vector3f blend(float x0, float y0, float z0, float x1, float y1, float z1, float t) {
        return new Vector3f(x0, y0, z0).lerp(new Vector3f(x1, y1, z1), t);
    }

    private static float degrees(double angle) { return (float) Math.toDegrees(angle); }
    private static float progress(float time, float from, float to) { return Math.clamp((time - from) / (to - from), 0, 1); }
    private static float settle(float time, float from, float to) { return SETTLE.apply(progress(time, from, to)); }
    private static float glide(float time, float from, float to) { return GLIDE.apply(progress(time, from, to)); }
}
