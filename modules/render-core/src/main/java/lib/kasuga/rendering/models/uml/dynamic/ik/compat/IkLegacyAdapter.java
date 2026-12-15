package lib.kasuga.rendering.models.uml.dynamic.ik.compat;

import java.util.*;
import org.joml.Vector3f;
import lib.kasuga.rendering.models.uml.dynamic.ik.*;
import lib.kasuga.rendering.models.uml.structure.skeleton.*;

/** Imports already-decoded block/radian legacy records. No format reader or model-ID lookup. */
public final class IkLegacyAdapter {
    private IkLegacyAdapter() {}

    public static IkLegacyImport importRig(Skeleton skeleton, SkeletonDynamics dynamics) {
        Objects.requireNonNull(skeleton, "skeleton");
        Objects.requireNonNull(dynamics, "dynamics");
        if (dynamics.ikChains().isEmpty()) throw new IllegalArgumentException("legacy IK import requires at least one chain");
        Map<String, Bone> bindings = new LinkedHashMap<>();
        Map<Bone, String> roles = new IdentityHashMap<>();
        for (Bone bone : skeleton.getBones()) {
            String role = "legacy/bone/" + bindings.size();
            if (roles.put(bone, role) != null) throw new IllegalArgumentException("duplicate skeleton bone");
            bindings.put(role, bone);
        }
        List<ChainDefinition> chains = new ArrayList<>();
        List<TargetDefinition> targets = new ArrayList<>();
        for (var chain : dynamics.ikChains()) {
            List<JointDefinition> links = chain.links().stream().map(link -> joint(link, roles)).toList();
            String targetId = "legacy/target/" + targets.size();
            targets.add(new TargetDefinition(targetId, chain.targetMode() == SkeletonDynamics.TargetMode.DIRECTION
                    ? TargetMode.LEGACY_DIRECTION : TargetMode.POSITION, SourceKind.BONE,
                    role(roles, chain.controller()), null, null, null, null, null));
            chains.add(new ChainDefinition(chain.name(), links.getFirst().role(), links,
                    role(roles, chain.effector()), null, null, targetId,
                    IkCompatibilityProfile.settings(chain.iterations(), chain.tolerance(), chain.maxRotationStep()),
                    FailurePolicy.LEGACY_BEST_FINITE, chain.replaceAuthoredRotation()
                    ? PosePolicy.LEGACY_REPLACE_LOCAL : PosePolicy.COMPOSE));
        }
        List<DiamondDefinition> diamonds = dynamics.diamonds().stream().map(d ->
                new DiamondDefinition(d.name(), d.firstChain(), d.secondChain(), d.iterations(), d.tolerance())).toList();
        return new IkLegacyImport(new IkAssetDefinition(1, List.copyOf(bindings.keySet()), chains, targets, diamonds), bindings);
    }

    private static JointDefinition joint(SkeletonDynamics.IkLink link, Map<Bone,String> roles) {
        float[] min = link.limit() == null ? null : array(link.limit().minimum());
        float[] max = link.limit() == null ? null : array(link.limit().maximum());
        JointType type = min == null ? JointType.FREE_ROTATION : JointType.LEGACY_EULER;
        Vector3f axis = null, reference = null;
        float lower = 0, upper = 0, cone = 0;
        if (link.joint() instanceof SkeletonDynamics.Hinge hinge) {
            type = JointType.LEGACY_HINGE; axis = hinge.axis(); reference = hinge.reference();
            lower = hinge.minimum(); upper = hinge.maximum();
        } else if (link.joint() instanceof SkeletonDynamics.Rotor rotor) {
            type = JointType.LEGACY_ROTOR; cone = rotor.angle();
            // The old rotor uses the current segment direction; this schema-required axis is unused.
            axis = new Vector3f(0,1,0);
        }
        return new JointDefinition(role(roles,link.bone()),type,JointReference.INPUT,null,axis,reference,
                lower,upper,min,max,cone,null,null);
    }
    private static float[] array(Vector3f vector) { return new float[]{vector.x,vector.y,vector.z}; }
    private static String role(Map<Bone,String> roles, Bone bone) {
        String role = roles.get(bone);
        if (role == null) throw new IllegalArgumentException("legacy IK references foreign bone '" + bone.getName() + "'");
        return role;
    }
}
