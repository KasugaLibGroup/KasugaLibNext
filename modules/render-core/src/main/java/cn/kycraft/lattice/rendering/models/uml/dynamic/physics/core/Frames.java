package cn.kycraft.lattice.rendering.models.uml.dynamic.physics.core;

import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import cn.kycraft.lattice.rendering.models.uml.math.Transform;

/** Coordinate-frame conversion used by the Java-to-Box3D adapters. */
public final class Frames {
    /**
     * Tolerance used to distinguish degenerate inputs from normal rotations.
     */
    public static final float EPSILON = 1e-7f;

    private Frames() {}

    /** Position + orientation pair backed by mutable JOML storage. */
    public static final class Pose {
        /**
         * Mutable translation storage, owned by this pose.
         */
        public final Vector3f position;
        /**
         * Mutable orientation storage, owned by this pose.
         */
        public final Quaternionf rotation;

        /**
         * Creates a pose at the origin with identity rotation.
         */
        public Pose() {
            this(new Vector3f(), new Quaternionf());
        }

        /**
         * Copies the position and copies and normalizes the rotation.
         * @param position translation to copy
         * @param rotation orientation to copy and normalize
         */
        public Pose(Vector3f position, Quaternionf rotation) {
            this.position = new Vector3f(position);
            this.rotation = new Quaternionf(rotation).normalize();
        }

        /**
         * Copies another pose into this pose's existing buffers without renormalizing.
         * @param other source pose
         * @return this pose
         */
        public Pose set(Pose other) {
            position.set(other.position);
            rotation.set(other.rotation);
            return this;
        }
    }

    /**
     * Composes a parent pose with a pose relative to that parent.
     * @param a parent pose in the destination frame
     * @param b child pose relative to the parent
     * @return new child pose expressed in the destination frame
     */
    public static Pose compose(Pose a, Pose b) {
        Vector3f position = a.rotation.transform(new Vector3f(b.position)).add(a.position);
        Quaternionf rotation = new Quaternionf(a.rotation).mul(b.rotation).normalize();
        return new Pose(position, rotation);
    }

    /**
     * Interpolates positions linearly and orientations with spherical interpolation.
     * @param previous start pose
     * @param current end pose
     * @param alpha interpolation fraction, normally between zero and one; not clamped
     * @return new interpolated pose
     */
    public static Pose interpolate(Pose previous, Pose current, float alpha) {
        return new Pose(new Vector3f(previous.position).lerp(current.position, alpha),
                new Quaternionf(previous.rotation).slerp(current.rotation, alpha).normalize());
    }

    /**
     * Inverts a rigid pose, reversing the direction of its frame mapping.
     * @param value pose to invert
     * @return new inverse pose
     */
    public static Pose inverse(Pose value) {
        Quaternionf rotation = new Quaternionf(value.rotation).invert().normalize();
        Vector3f position = rotation.transform(new Vector3f(value.position).negate());
        return new Pose(position, rotation);
    }

    /**
     * Expresses a pose in the coordinate frame of another pose.
     * @param a reference pose in the shared frame
     * @param b pose to express relative to the reference
     * @return new pose representing inverse(a) composed with b
     */
    public static Pose relative(Pose a, Pose b) {
        return compose(inverse(a), b);
    }

    /**
     * Extracts translation and orientation from a model transform, not its scale or shear.
     * @param transform source model transform
     * @return new rigid pose
     */
    public static Pose poseOf(Transform transform) {
        return new Pose(transform.getPosition(), transform.getRotation());
    }

    /**
     * Creates a model transform containing only the pose's translation and rotation.
     * @param pose rigid pose to convert
     * @return new model transform
     */
    public static Transform transformOf(Pose pose) {
        return new Transform().set(new Matrix4f().translationRotate(pose.position, pose.rotation));
    }

    /**
     * Builds a quaternion using JOML's XYZ Euler convention.
     * @param euler XYZ angles in radians
     * @return new rotation quaternion
     */
    public static Quaternionf quaternionFromEuler(Vector3f euler) {
        return new Quaternionf().rotationXYZ(euler.x, euler.y, euler.z);
    }

    /**
     * Extracts XYZ Euler angles and wraps each component.
     * @param rotation orientation to convert
     * @return new vector of angles in radians
     */
    public static Vector3f euler(Quaternionf rotation) {
        Vector3f result = rotation.getEulerAnglesXYZ(new Vector3f());
        result.set(wrapPi(result.x), wrapPi(result.y), wrapPi(result.z));
        return result;
    }

    /**
     * Wraps an angle modulo one full turn.
     * @param angle angle in radians
     * @return equivalent angle in [-pi, pi), subject to float rounding
     */
    public static float wrapPi(float angle) {
        float twoPi = (float) (Math.PI * 2.0);
        float wrapped = (angle + (float) Math.PI) % twoPi;
        if (wrapped < 0f) wrapped += twoPi;
        return wrapped - (float) Math.PI;
    }

    /** Normalized quaternion with a non-negative scalar part. */
    public static Quaternionf canonical(Quaternionf rotation) {
        Quaternionf value = new Quaternionf(rotation).normalize();
        if (value.w < 0f) value.set(-value.x, -value.y, -value.z, -value.w);
        return value;
    }

    /** Twist component of {@code rotation} around {@code axis}. */
    public static Quaternionf decomposeTwist(Quaternionf rotation, Vector3f axis) {
        float projection = rotation.x * axis.x + rotation.y * axis.y + rotation.z * axis.z;
        Quaternionf twist = new Quaternionf(axis.x * projection, axis.y * projection,
                axis.z * projection, rotation.w);
        return twist.lengthSquared() > EPSILON ? canonical(twist) : new Quaternionf();
    }

    /**
     * Recovers a signed twist angle about the supplied axis.
     * @param twist rotation containing the twist component
     * @param axis unit axis that determines the sign
     * @return wrapped angle in radians
     */
    public static float signedTwistAngle(Quaternionf twist, Vector3f axis) {
        float sinHalf = twist.x * axis.x + twist.y * axis.y + twist.z * axis.z;
        return wrapPi(2f * (float) Math.atan2(sinHalf, twist.w));
    }

    /**
     * Returns the shortest unsigned angle represented by a rotation.
     * @param rotation quaternion to normalize and measure
     * @return angle in radians between zero and pi
     */
    public static float quaternionAngle(Quaternionf rotation) {
        return 2f * (float) Math.acos(Math.clamp(canonical(rotation).w, -1f, 1f));
    }

    /**
     * Returns the axis of the canonical rotation, using positive X for a near-zero rotation.
     * @param rotation quaternion to normalize and measure
     * @return new unit axis vector
     */
    public static Vector3f quaternionAxis(Quaternionf rotation) {
        Quaternionf value = canonical(rotation);
        Vector3f axis = new Vector3f(value.x, value.y, value.z);
        return axis.lengthSquared() > EPSILON ? axis.normalize() : new Vector3f(1f, 0f, 0f);
    }
}
