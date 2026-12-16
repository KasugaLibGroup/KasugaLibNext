package cn.kycraft.lattice.rendering.models.uml.dynamic.ik.runtime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.joml.Quaternionf;
import org.joml.Vector3f;

import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.IkPose;
import cn.kycraft.lattice.rendering.models.uml.math.Transform;

/** Pose measurements written independently of the production hinge/FK code. */
final class DlsPoseAssertions {

    private DlsPoseAssertions() {
    }

    /** Signed hinge angle implied by a local rotation, using reference direction and axis dot products. */
    static float angle(Quaternionf localRotation, DlsFixtures.HingeSpec spec) {
        Vector3f measured = new Quaternionf(localRotation).transform(new Vector3f(spec.reference()));
        float sin = measured.dot(new Vector3f(spec.axis()).cross(spec.reference()));
        float cos = measured.dot(spec.reference());
        return (float) Math.atan2(sin, cos);
    }

    /** |(R * reference) . axis|; must be zero for a pure single-axis rotation. */
    static float offAxis(Quaternionf localRotation, DlsFixtures.HingeSpec spec) {
        Vector3f measured = new Quaternionf(localRotation).transform(new Vector3f(spec.reference()));
        return Math.abs(measured.dot(spec.axis()));
    }

    static float rotationDistance(Quaternionf first, Quaternionf second) {
        Quaternionf relative = new Quaternionf(first)
                .mul(new Quaternionf(second).conjugate())
                .normalize();
        if (relative.w < 0f) {
            relative.set(-relative.x, -relative.y, -relative.z, -relative.w);
        }
        return 2f * (float) Math.acos(Math.clamp(relative.w, 0f, 1f));
    }

    static Quaternionf localRotation(RuntimeIkFixtures.TestPose pose,
            cn.kycraft.lattice.rendering.models.uml.structure.skeleton.Bone bone) {
        Transform baseLocal = pose.readBaseLocal(bone, new Transform());
        Transform correction = pose.readCorrection(bone, new Transform());
        return new Quaternionf(baseLocal.getRotation()).mul(correction.getRotation()).normalize();
    }

    static Transform localTransform(RuntimeIkFixtures.TestPose pose,
            cn.kycraft.lattice.rendering.models.uml.structure.skeleton.Bone bone) {
        Transform baseLocal = pose.readBaseLocal(bone, new Transform());
        Transform correction = pose.readCorrection(bone, new Transform());
        return baseLocal.mul(correction);
    }

    /** Host FK effector frame absolute * offset. */
    static IkPose effectorPose(RuntimeIkFixtures.TestPose pose,
            cn.kycraft.lattice.rendering.models.uml.structure.skeleton.Bone tip, IkPose offset) {
        Transform absolute = pose.readAbsolute(tip, new Transform());
        absolute.mul(new Transform().set(new org.joml.Matrix4f()
                .translation(offset.position()).rotate(offset.orientation())));
        return new IkPose(absolute.getPosition(), absolute.getRotation());
    }

    static double positionResidual(IkPose goal, IkPose actual) {
        return goal.position().distance(actual.position());
    }

    static double orientationResidual(IkPose goal, IkPose actual) {
        return new Vector3f(rotationVector(goal, actual)).length();
    }

    /** Solve-space shortest rotation vector of goal * inverse(actual), computed in double. */
    static org.joml.Vector3f rotationVector(IkPose goal, IkPose actual) {
        double[] relative = relative(goal.orientation(), actual.orientation());
        double length = Math.sqrt(relative[0] * relative[0] + relative[1] * relative[1]
                + relative[2] * relative[2]);
        if (length < 1.0e-14d) {
            return new Vector3f();
        }
        double angle = 2d * Math.atan2(length, Math.abs(relative[3]));
        double factor = angle / length;
        return new Vector3f((float) (relative[0] * factor), (float) (relative[1] * factor),
                (float) (relative[2] * factor));
    }

    /** Hamilton product goal * inverse(actual), in double; length 4: x,y,z,w. */
    private static double[] relative(Quaternionf goal, Quaternionf current) {
        double w1 = goal.w;
        double x1 = goal.x;
        double y1 = goal.y;
        double z1 = goal.z;
        double x2 = -current.x;
        double y2 = -current.y;
        double z2 = -current.z;
        double w2 = current.w;
        double w = w1 * w2 - x1 * x2 - y1 * y2 - z1 * z2;
        double x = w1 * x2 + x1 * w2 + y1 * z2 - z1 * y2;
        double y = w1 * y2 - x1 * z2 + y1 * w2 + z1 * x2;
        double z = w1 * z2 + x1 * y2 - y1 * x2 + z1 * w2;
        if (w < 0d) {
            w = -w;
            x = -x;
            y = -y;
            z = -z;
        }
        return new double[] { x, y, z, w };
    }

    static void assertAuthoredTranslationAndScale(Transform composed, Vector3f authoredOffset) {
        assertEquals(authoredOffset.x, composed.getPosition().x, 1.0e-5f);
        assertEquals(authoredOffset.y, composed.getPosition().y, 1.0e-5f);
        assertEquals(authoredOffset.z, composed.getPosition().z, 1.0e-5f);
        org.joml.Matrix4f matrix = composed.transform();
        Vector3f x = new Vector3f(matrix.m00(), matrix.m10(), matrix.m20());
        Vector3f y = new Vector3f(matrix.m01(), matrix.m11(), matrix.m21());
        Vector3f z = new Vector3f(matrix.m02(), matrix.m12(), matrix.m22());
        assertEquals(1f, x.length(), 1.0e-4f);
        assertEquals(1f, y.length(), 1.0e-4f);
        assertEquals(1f, z.length(), 1.0e-4f);
        assertTrue(Math.abs(x.dot(y)) < 1.0e-4f);
        assertTrue(Math.abs(x.dot(z)) < 1.0e-4f);
        assertTrue(Math.abs(y.dot(z)) < 1.0e-4f);
    }
}
