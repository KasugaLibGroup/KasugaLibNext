package lib.kasuga.rendering.models.uml.dynamic.ik.solver;

import org.joml.Quaternionf;
import org.joml.Vector3f;
import lib.kasuga.rendering.models.uml.dynamic.ik.JointDefinition;
import lib.kasuga.rendering.models.uml.dynamic.ik.ResolvedJointDof.DofKind;
import lib.kasuga.rendering.models.uml.math.Transform;

/** Per-joint slices of the chain variable vector; single-axis arithmetic stays in HingeJointModel. */
final class JointDofModel {
    final HingeJointModel hinge;
    final SphericalJointModel spherical;

    JointDofModel(Transform bind, JointDefinition joint) {
        hinge = joint.resolveDof().kind() == DofKind.REVOLUTE ? HingeJointModel.from(bind, joint) : null;
        spherical = hinge == null ? SphericalJointModel.from(bind, joint) : null;
    }

    private Vector3f dense(float[] values, int offset) {
        Vector3f angles = new Vector3f();
        for (int i = 0; i < spherical.activeCount(); i++) {
            angles.setComponent(spherical.frameAxis(i), values[offset + i]);
        }
        return angles;
    }

    Transform correction(Transform base, float[] angles, int offset) {
        return hinge != null ? hinge.correction(base, angles[offset])
                : spherical.correction(base, dense(angles, offset));
    }

    float projectAngle(int variable, float angle, float seed) {
        return hinge != null ? hinge.projectAngle(angle, seed) : spherical.projectAngle(variable, angle, seed);
    }

    void currentAngles(Quaternionf local, float[] seeds, float[] angles, int offset) {
        if (hinge != null) {
            angles[offset] = hinge.projectRotation(local, seeds[offset]);
        } else {
            Vector3f projected = spherical.projectRotation(local, dense(seeds, offset));
            for (int i = 0; i < spherical.activeCount(); i++) {
                angles[offset + i] = projected.get(spherical.frameAxis(i));
            }
        }
    }

    Vector3f parentAxis(int variable, float[] angles, int offset) {
        return spherical.parentAxis(variable, dense(angles, offset));
    }
}
