package cn.kycraft.lattice.rendering.models.uml.dynamic.ik.compat;

import java.util.List;
import java.util.Objects;
import cn.kycraft.lattice.rendering.models.uml.structure.skeleton.Bone;

/** Legacy chain facts: links are ordered base-to-tip; effector is the final endpoint bone. */
public record IkLegacyChain(String name, Bone controller, Bone effector, List<IkLegacyLink> links,
                            int iterations, float tolerance, float maxRotationStep,
                            boolean replaceAuthoredRotation, IkLegacyTargetMode targetMode) {
    public IkLegacyChain {
        if (name == null || name.isBlank()) throw new IllegalArgumentException("empty IK name");
        Objects.requireNonNull(controller, "controller");
        Objects.requireNonNull(effector, "effector");
        Objects.requireNonNull(targetMode, "targetMode");
        links = List.copyOf(links);
        if (links.isEmpty() || iterations < 1 || iterations > 256 || !Float.isFinite(tolerance)
                || tolerance <= 0 || !Float.isFinite(maxRotationStep) || maxRotationStep < 0) {
            throw new IllegalArgumentException("invalid IK solve settings");
        }
    }
    public IkLegacyChain(String name, Bone controller, Bone effector, List<IkLegacyLink> links) {
        this(name, controller, effector, links, 32, 1e-4f, (float) Math.PI, false, IkLegacyTargetMode.POSITION);
    }
}
