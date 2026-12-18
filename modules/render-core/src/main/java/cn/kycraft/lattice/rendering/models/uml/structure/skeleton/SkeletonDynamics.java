package cn.kycraft.lattice.rendering.models.uml.structure.skeleton;

import org.joml.Vector3f;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/** Format-neutral, shared definitions. All mutable pose/solver state belongs to an instance. */
public final class SkeletonDynamics {
    public static final SkeletonDynamics EMPTY = new SkeletonDynamics(Physics.EMPTY, List.of());

    private final Physics physics;
    private final Map<Bone, BonePoseConstraint> poseConstraints;

    public SkeletonDynamics(Physics physics) {
        this(physics, List.of());
    }

    public SkeletonDynamics(Physics physics, List<BonePoseConstraint> poseConstraints) {
        this.physics = Objects.requireNonNull(physics, "physics");
        Map<Bone, BonePoseConstraint> byTarget = new java.util.IdentityHashMap<>();
        for (BonePoseConstraint constraint : poseConstraints) {
            if (byTarget.put(constraint.bone(), constraint) != null) {
                throw new IllegalArgumentException("duplicate bone pose constraint");
            }
        }
        this.poseConstraints = java.util.Collections.unmodifiableMap(byTarget);
    }

    public Physics physics() { return physics; }
    public Map<Bone, BonePoseConstraint> poseConstraints() { return poseConstraints; }

    /** Inherits a weighted local pose delta; negative weights support counter-rotation. */
    public record TransformInheritance(Bone source, float weight, boolean translation, boolean rotation) {
        public TransformInheritance {
            Objects.requireNonNull(source, "source");
            if (!Float.isFinite(weight) || (!translation && !rotation)) {
                throw new IllegalArgumentException("invalid transform inheritance");
            }
        }
    }

    /** Authored pose constraints, applied before IK and physics. fixedAxis is local to the bone. */
    public record BonePoseConstraint(Bone bone, TransformInheritance inheritance, Vector3f fixedAxis) {
        public BonePoseConstraint {
            Objects.requireNonNull(bone, "bone");
            if (inheritance == null && fixedAxis == null) {
                throw new IllegalArgumentException("empty bone pose constraint");
            }
            if (fixedAxis != null) {
                fixedAxis = vector(fixedAxis);
                if (fixedAxis.lengthSquared() < 1e-8f) throw new IllegalArgumentException("zero fixed axis");
                fixedAxis.normalize();
            }
        }
        @Override public Vector3f fixedAxis() { return fixedAxis == null ? null : new Vector3f(fixedAxis); }
        public boolean hasFixedAxis() { return fixedAxis != null; }
        /** Copies into runtime scratch without allocating a vector on each bone evaluation. */
        public Vector3f fixedAxis(Vector3f destination) { return destination.set(fixedAxis); }
    }

    /** Positions and shape dimensions use unitScale; angular values always use radians. */
    public record Physics(List<RigidBody> bodies, List<Joint> joints, Vector3f unitScale,
                          boolean profileRequired, boolean affineWriteback,
                          float profileRadiusScale, Set<Bone> bindPoseFollowers) {
        public static final Physics EMPTY = new Physics(List.of(), List.of(), new Vector3f(1),
                false, true, 1f, Set.of());
        public Physics {
            bodies = List.copyOf(bodies);
            joints = List.copyOf(joints);
            unitScale = vector(unitScale);
            if (unitScale.x <= 0 || unitScale.y <= 0 || unitScale.z <= 0
                    || !Float.isFinite(profileRadiusScale) || profileRadiusScale <= 0) {
                throw new IllegalArgumentException("physics scales must be positive");
            }
            bindPoseFollowers = Set.copyOf(bindPoseFollowers);
        }
        @Override public Vector3f unitScale() { return new Vector3f(unitScale); }
    }

    /** Bone may be null for an unattached body; indices in profiles address the bodies list. */
    public record RigidBody(String name, String alias, Bone bone, int collisionGroup,
                            int nonCollisionMask, int shape, Vector3f size, Vector3f position,
                            Vector3f rotation, float mass, float linearDamping,
                            float angularDamping, float restitution, float friction, int mode) {
        public static final int SPHERE = 0, BOX = 1, CAPSULE = 2;
        public static final int KINEMATIC = 0, DYNAMIC = 1, DYNAMIC_ROTATION = 2;
        public RigidBody {
            Objects.requireNonNull(name, "name");
            Objects.requireNonNull(alias, "alias");
            size = vector(size); position = vector(position); rotation = vector(rotation);
            if (shape < SPHERE || shape > CAPSULE || mode < KINEMATIC || mode > DYNAMIC_ROTATION
                    || collisionGroup < 0 || collisionGroup > 63 || size.x < 0 || size.y < 0 || size.z < 0) {
                throw new IllegalArgumentException("invalid rigid body shape, mode, layer or dimensions");
            }
            for (float value : new float[]{mass, linearDamping, angularDamping, restitution, friction}) {
                if (!Float.isFinite(value) || value < 0) throw new IllegalArgumentException("invalid body material");
            }
        }
        @Override public Vector3f size() { return new Vector3f(size); }
        @Override public Vector3f position() { return new Vector3f(position); }
        @Override public Vector3f rotation() { return new Vector3f(rotation); }
    }

    /** Six-axis authored limits; the current Box3D adapter uses spherical cone/twist limits. */
    public record Joint(String name, String alias, int rigidBodyA, int rigidBodyB,
                        Vector3f position, Vector3f rotation, Vector3f positionMin,
                        Vector3f positionMax, Vector3f rotationMin, Vector3f rotationMax,
                        Vector3f positionSpring, Vector3f rotationSpring) {
        public Joint {
            Objects.requireNonNull(name, "name"); Objects.requireNonNull(alias, "alias");
            position = vector(position); rotation = vector(rotation);
            positionMin = vector(positionMin); positionMax = vector(positionMax);
            rotationMin = vector(rotationMin); rotationMax = vector(rotationMax);
            positionSpring = vector(positionSpring); rotationSpring = vector(rotationSpring);
        }
        @Override public Vector3f position() { return new Vector3f(position); }
        @Override public Vector3f rotation() { return new Vector3f(rotation); }
        @Override public Vector3f positionMin() { return new Vector3f(positionMin); }
        @Override public Vector3f positionMax() { return new Vector3f(positionMax); }
        @Override public Vector3f rotationMin() { return new Vector3f(rotationMin); }
        @Override public Vector3f rotationMax() { return new Vector3f(rotationMax); }
        @Override public Vector3f positionSpring() { return new Vector3f(positionSpring); }
        @Override public Vector3f rotationSpring() { return new Vector3f(rotationSpring); }
    }

    private static Vector3f vector(Vector3f value) {
        Vector3f copy = new Vector3f(Objects.requireNonNull(value, "vector"));
        if (!copy.isFinite()) throw new IllegalArgumentException("non-finite vector");
        return copy;
    }
}
