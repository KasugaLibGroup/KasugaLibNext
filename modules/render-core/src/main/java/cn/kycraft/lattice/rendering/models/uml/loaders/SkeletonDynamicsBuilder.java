package cn.kycraft.lattice.rendering.models.uml.loaders;

import cn.kycraft.lattice.rendering.models.uml.structure.skeleton.Bone;
import cn.kycraft.lattice.rendering.models.uml.structure.skeleton.Skeleton;
import cn.kycraft.lattice.rendering.models.uml.structure.skeleton.SkeletonDynamics;
import cn.kycraft.lattice.rendering.models.uml.structure.skeleton.SkeletonDynamics.*;
import org.joml.Vector3f;

import java.util.*;

/** Builds and validates a rig before attaching its immutable definitions to a skeleton. */
public final class SkeletonDynamicsBuilder {
    private final Skeleton skeleton;
    private Physics physics;
    private final Map<Bone, BonePoseConstraint> poseConstraints = new LinkedHashMap<>();

    public SkeletonDynamicsBuilder(Skeleton skeleton) {
        this.skeleton = Objects.requireNonNull(skeleton, "skeleton");
        SkeletonDynamics current = skeleton.getDynamics();
        physics = current.physics();
        poseConstraints.putAll(current.poseConstraints());
    }

    public Skeleton skeleton() { return skeleton; }
    public Bone bone(String name) {
        Bone bone = skeleton.getBoneMap().get(name);
        if (bone == null) throw new IllegalArgumentException("unknown bone: " + name);
        return bone;
    }
    public <T> SkeletonDynamicsBuilder read(T source, SkeletonDynamicsReader<? super T> reader) {
        Objects.requireNonNull(reader, "reader").read(source, this);
        return this;
    }
    public SkeletonDynamicsBuilder physics(Physics definition) {
        physics = Objects.requireNonNull(definition, "definition");
        return this;
    }
    public SkeletonDynamicsBuilder physics(List<RigidBody> bodies, List<Joint> joints) {
        return physics(new Physics(bodies, joints, new Vector3f(1), false, true, 1f, Set.of()));
    }

    public SkeletonDynamicsBuilder pose(BonePoseConstraint constraint) {
        poseConstraints.put(constraint.bone(), constraint);
        return this;
    }

    public SkeletonDynamics build() {
        Set<Bone> bones = Set.of(skeleton.getBones());
        for (BonePoseConstraint constraint : poseConstraints.values()) {
            requireBone(bones, constraint.bone());
            if (constraint.inheritance() != null) {
                requireBone(bones, constraint.inheritance().source());
                if (constraint.bone() == constraint.inheritance().source()) {
                    throw new IllegalArgumentException("bone cannot inherit itself");
                }
            }
            Set<Bone> visited = new HashSet<>();
            Bone current = constraint.bone();
            while (current != null) {
                if (!visited.add(current)) throw new IllegalArgumentException("cyclic transform inheritance");
                BonePoseConstraint next = poseConstraints.get(current);
                current = next == null || next.inheritance() == null ? null : next.inheritance().source();
            }
        }
        for (RigidBody body : physics.bodies()) if (body.bone() != null) requireBone(bones, body.bone());
        for (Bone bone : physics.bindPoseFollowers()) requireBone(bones, bone);
        for (Joint joint : physics.joints()) {
            if (joint.rigidBodyA() < 0 || joint.rigidBodyB() < 0
                    || joint.rigidBodyA() >= physics.bodies().size() || joint.rigidBodyB() >= physics.bodies().size()
                    || joint.rigidBodyA() == joint.rigidBodyB()) {
                throw new IllegalArgumentException("invalid body references in joint: " + joint.name());
            }
        }
        return new SkeletonDynamics(physics, new ArrayList<>(poseConstraints.values()));
    }

    public SkeletonDynamics attach() {
        SkeletonDynamics result = build();
        skeleton.setDynamics(result);
        return result;
    }

    private static void requireBone(Set<Bone> bones, Bone bone) {
        if (!bones.contains(bone)) throw new IllegalArgumentException("bone belongs to another skeleton: " + bone.getName());
    }
}
