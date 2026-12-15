package lib.kasuga.rendering.models.uml.dynamic.ik;

import java.util.Objects;

/** Complete joint-frame translation channel; parsed now, unsupported by the runtime. */
public record TranslationDofLimits(DofAxisLimit x, DofAxisLimit y, DofAxisLimit z) {
    public TranslationDofLimits {
        Objects.requireNonNull(x, "translation.x");
        Objects.requireNonNull(y, "translation.y");
        Objects.requireNonNull(z, "translation.z");
    }
}
