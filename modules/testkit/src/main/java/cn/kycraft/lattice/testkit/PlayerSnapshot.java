package cn.kycraft.lattice.testkit;

import java.util.Objects;

/** Stores the four verified immutable player values in snapshot version one. */
public record PlayerSnapshot(Vec3 position, Vec3 eyePosition, float yaw, float pitch) {
    /** Creates a snapshot with required immutable position values. */
    public PlayerSnapshot {
        Objects.requireNonNull(position, "position");
        Objects.requireNonNull(eyePosition, "eyePosition");
    }

    /** Returns the immutable player position. */
    @Override
    public Vec3 position() {
        return position;
    }

    /** Returns the immutable player eye position. */
    @Override
    public Vec3 eyePosition() {
        return eyePosition;
    }

    /** Returns the player yaw angle. */
    @Override
    public float yaw() {
        return yaw;
    }

    /** Returns the player pitch angle. */
    @Override
    public float pitch() {
        return pitch;
    }
}
