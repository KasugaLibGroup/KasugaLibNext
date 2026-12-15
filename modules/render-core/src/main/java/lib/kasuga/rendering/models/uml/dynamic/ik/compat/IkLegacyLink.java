package lib.kasuga.rendering.models.uml.dynamic.ik.compat;

import java.util.Objects;
import lib.kasuga.rendering.models.uml.structure.skeleton.Bone;

/** One legacy driven link: optional three-axis limit plus optional single-axis joint. */
public record IkLegacyLink(Bone bone, IkLegacyRotationLimit limit, IkLegacyJoint joint) {
    public IkLegacyLink {
        Objects.requireNonNull(bone, "bone");
    }
    public IkLegacyLink(Bone bone) { this(bone, null, null); }
    public IkLegacyLink(Bone bone, IkLegacyRotationLimit limit) { this(bone, limit, null); }
}
