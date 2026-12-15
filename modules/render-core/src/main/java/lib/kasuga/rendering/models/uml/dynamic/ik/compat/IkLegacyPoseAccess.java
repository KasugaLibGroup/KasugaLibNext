package lib.kasuga.rendering.models.uml.dynamic.ik.compat;

import lib.kasuga.rendering.models.uml.dynamic.ik.solver.IkPoseAccess;
import lib.kasuga.rendering.models.uml.math.Transform;
import lib.kasuga.rendering.models.uml.structure.skeleton.Bone;

/** Preserves the host's parent * bind/morph * pose * correction multiplication order in scratch. */
public interface IkLegacyPoseAccess extends IkPoseAccess {
    Transform readLegacyBindMorph(Bone bone, Transform destination);
    Transform readLegacyAuthored(Bone bone, Transform destination);
    Transform readLegacyRootFrame(Transform destination);
}
