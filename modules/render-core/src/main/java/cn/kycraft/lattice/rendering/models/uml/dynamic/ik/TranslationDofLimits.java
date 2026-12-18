package cn.kycraft.lattice.rendering.models.uml.dynamic.ik;

import java.util.Objects;

/** Complete joint-frame translation channel; LIMITED intervals are measured in block. */
public record TranslationDofLimits(DofAxisLimit x, DofAxisLimit y, DofAxisLimit z) {
    public TranslationDofLimits {
        Objects.requireNonNull(x, "translation.x");
        Objects.requireNonNull(y, "translation.y");
        Objects.requireNonNull(z, "translation.z");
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
