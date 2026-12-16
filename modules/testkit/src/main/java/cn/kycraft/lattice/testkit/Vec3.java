package cn.kycraft.lattice.testkit;

import java.util.Map;

/** Stores an immutable three-dimensional position or direction. */
public record Vec3(double x, double y, double z) implements TestValue {
    /** Returns the vector X component. */
    @Override
    public double x() {
        return x;
    }

    /** Returns the vector Y component. */
    @Override
    public double y() {
        return y;
    }

    /** Returns the vector Z component. */
    @Override
    public double z() {
        return z;
    }

    /** Returns the strict JSON object representation of this vector. */
    @Override
    public Object toJsonValue() {
        return Map.of("x", x, "y", y, "z", z);
    }
}
