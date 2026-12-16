package cn.kycraft.lattice.rendering.models.uml.dynamic.ik;

import java.util.Objects;

/** All three joint-frame rotation axes, with hard limits inside [-pi, pi]. */
public record RotationDofLimits(DofAxisLimit x, DofAxisLimit y, DofAxisLimit z) {
    public RotationDofLimits {
        for (DofAxisLimit limit : new DofAxisLimit[] { x, y, z }) {
            Objects.requireNonNull(limit, "rotation requires x, y and z");
            if (limit.min() < -(float) Math.PI || limit.max() > (float) Math.PI) {
                throw new IllegalArgumentException("rotation DOF bounds must be within [-pi, pi]");
            }
        }
    }

    public DofAxisLimit axis(int index) {
        return switch (index) {
            case 0 -> x;
            case 1 -> y;
            case 2 -> z;
            default -> throw new IndexOutOfBoundsException(index);
        };
    }
}
