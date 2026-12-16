package cn.kycraft.lattice.testkit;

/** Maps a world-space direction into the logical inputs consumed by KeyboardInput. */
record ClientInputVector(boolean forward, boolean back, boolean left, boolean right) {
    static ClientInputVector forDirection(Vec3 direction, float yawDegrees) {
        double yaw = Math.toRadians(yawDegrees);
        double forward = -Math.sin(yaw) * direction.x() + Math.cos(yaw) * direction.z();
        double side = Math.cos(yaw) * direction.x() + Math.sin(yaw) * direction.z();
        return new ClientInputVector(forward > 0.15, forward < -0.15, side > 0.15, side < -0.15);
    }
}
