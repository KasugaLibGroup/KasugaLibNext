package cn.kycraft.lattice.testkit;

/** Stores the immutable yaw and pitch angles of a player. */
public record PlayerRotation(float yaw, float pitch) {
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
