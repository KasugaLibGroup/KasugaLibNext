package cn.kycraft.lattice.rendering.models.uml.dynamic.ik.compat;

import java.util.*;
import org.joml.Vector3f;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.*;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.binding.*;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.solver.IkSolverRegistry;
import cn.kycraft.lattice.rendering.models.uml.structure.skeleton.*;

/** Maps directly supplied legacy IK facts to the unified definition and role bindings. */
public final class IkLegacyRigBuilder {
    private IkLegacyRigBuilder() {}

    /**
     * Converts legacy chains and diamonds into a reusable definition plus bindings, without mounting a rig.
     *
     * @param skeleton skeleton whose bone identities the legacy facts reference
     * @param legacy legacy chain and optional diamond data
     * @return canonical definition and role bindings for this skeleton
     * @throws IllegalArgumentException if there are no chains, a bone is duplicated, or a chain references a foreign bone
     */
    public static IkLegacyImport build(Skeleton skeleton, IkLegacyDefinition legacy) {
        Objects.requireNonNull(skeleton, "skeleton");
        Objects.requireNonNull(legacy, "legacy");
        if (legacy.chains().isEmpty()) throw new IllegalArgumentException("legacy IK import requires at least one chain");
        Map<String, Bone> bindings = new LinkedHashMap<>();
        Map<Bone, String> roles = new IdentityHashMap<>();
        for (Bone bone : skeleton.getBones()) {
            String role = "legacy/bone/" + bindings.size();
            if (roles.put(bone, role) != null) throw new IllegalArgumentException("duplicate skeleton bone");
            bindings.put(role, bone);
        }
        List<ChainDefinition> chains = new ArrayList<>();
        List<TargetDefinition> targets = new ArrayList<>();
        for (IkLegacyChain chain : legacy.chains()) {
            List<JointDefinition> links = chain.links().stream().map(link -> joint(link, roles)).toList();
            String targetId = "legacy/target/" + targets.size();
            targets.add(new TargetDefinition(targetId, chain.targetMode() == IkLegacyTargetMode.DIRECTION
                    ? TargetMode.LEGACY_DIRECTION : TargetMode.POSITION, SourceKind.BONE,
                    role(roles, chain.controller()), null, null, null, null, null, null));
            chains.add(new ChainDefinition(chain.name(), links.getFirst().role(), links,
                    role(roles, chain.effector()), null, null, targetId,
                    IkCompatibilityProfile.settings(chain.iterations(), chain.tolerance(), chain.maxRotationStep()),
                    FailurePolicy.LEGACY_BEST_FINITE, chain.replaceAuthoredRotation()
                    ? PosePolicy.LEGACY_REPLACE_LOCAL : PosePolicy.COMPOSE));
        }
        List<DiamondDefinition> diamonds = legacy.diamonds().stream().map(d ->
                new DiamondDefinition(d.name(), d.firstChain(), d.secondChain(), d.iterations(), d.tolerance())).toList();
        return new IkLegacyImport(new IkAssetDefinition(1, List.copyOf(bindings.keySet()), chains, targets, diamonds), bindings);
    }

    /**
     * Binds legacy data with the default solver registry without modifying the skeleton.
     *
     * @param skeleton skeleton to bind
     * @param legacy legacy data referring to this skeleton's bones
     * @return successfully bound rig
     * @throws IllegalArgumentException if conversion or binding fails
     */
    public static BoundIkRig bind(Skeleton skeleton, IkLegacyDefinition legacy) {
        return bind(skeleton, legacy, IkSolverRegistry.defaults());
    }

    /**
     * Binds legacy data without mounting it, using a caller-supplied solver registry.
     *
     * @param skeleton skeleton to bind
     * @param legacy legacy data referring to this skeleton's bones
     * @param solvers registry used to resolve each chain's algorithm and capabilities
     * @return successfully bound rig
     * @throws IllegalArgumentException if conversion or binding fails
     */
    public static BoundIkRig bind(Skeleton skeleton, IkLegacyDefinition legacy, IkSolverRegistry solvers) {
        IkLegacyImport imported = build(skeleton, legacy);
        IkBindResult result = IkRigBinder.bind(imported.definition(), skeleton, imported.roleBindings(),
                IkBindOptions.defaults(), solvers);
        return result.rig().orElseThrow(() ->
                new IllegalArgumentException("legacy IK binding failed: " + result.diagnostics()));
    }

    /** Binds the legacy facts and merges the result into the skeleton mounting point. */
    public static BoundIkRig mount(Skeleton skeleton, IkLegacyDefinition legacy) {
        BoundIkRig rig = bind(skeleton, legacy);
        skeleton.addIkRig(rig);
        return rig;
    }

    private static JointDefinition joint(IkLegacyLink link, Map<Bone, String> roles) {
        float[] min = link.limit() == null ? null : array(link.limit().minimum());
        float[] max = link.limit() == null ? null : array(link.limit().maximum());
        JointType type = min == null ? JointType.FREE_ROTATION : JointType.LEGACY_EULER;
        Vector3f axis = null, reference = null;
        float lower = 0, upper = 0, cone = 0;
        if (link.joint() instanceof IkLegacyHinge hinge) {
            type = JointType.LEGACY_HINGE; axis = hinge.axis(); reference = hinge.reference();
            lower = hinge.minimum(); upper = hinge.maximum();
        } else if (link.joint() instanceof IkLegacyRotor rotor) {
            type = JointType.LEGACY_ROTOR; cone = rotor.angle();
            // The old rotor uses the current segment direction; this schema-required axis is unused.
            axis = new Vector3f(0, 1, 0);
        }
        return new JointDefinition(role(roles, link.bone()), type, JointReference.INPUT, null, axis, reference,
                lower, upper, min, max, cone, null, null);
    }

    private static float[] array(Vector3f vector) { return new float[]{vector.x, vector.y, vector.z}; }
    private static String role(Map<Bone, String> roles, Bone bone) {
        String role = roles.get(bone);
        if (role == null) throw new IllegalArgumentException("legacy IK references foreign bone '" + bone.getName() + "'");
        return role;
    }
}
