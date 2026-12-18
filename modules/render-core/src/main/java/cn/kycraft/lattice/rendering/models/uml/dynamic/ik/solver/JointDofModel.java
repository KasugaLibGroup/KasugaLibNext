package cn.kycraft.lattice.rendering.models.uml.dynamic.ik.solver;

import org.joml.Quaternionf;
import org.joml.Vector3f;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.JointDefinition;
import cn.kycraft.lattice.rendering.models.uml.math.Transform;

/** Per-joint slices of the chain variable vector; single-axis arithmetic stays in HingeJointModel. */
public final class JointDofModel {
    final HingeJointModel hinge;
    final SphericalJointModel spherical;
    final TranslationJointModel translation;
    private final Quaternionf bindRotation;
    private final int rotations;

    public JointDofModel(Transform bind, JointDefinition joint) {
        rotations = joint.resolveDof().rotationCount();
        hinge = rotations == 1 ? HingeJointModel.from(bind, joint) : null;
        spherical = rotations > 1 ? SphericalJointModel.from(bind, joint) : null;
        translation = joint.resolveDof().translationCount() > 0 ? TranslationJointModel.from(bind, joint) : null;
        bindRotation = bind.getRotation();
    }

    public int rotationCount() { return rotations; }
    public int translationCount() { return translation == null ? 0 : translation.activeCount(); }
    public int activeCount() { return rotations + translationCount(); }
    boolean isTranslation(int variable) { return variable >= rotations; }

    private Vector3f dense(float[] values, int offset) {
        Vector3f angles = new Vector3f();
        for (int i = 0; i < spherical.activeCount(); i++) {
            angles.setComponent(spherical.frameAxis(i), values[offset + i]);
        }
        return angles;
    }

    public Transform correction(Transform base, float[] angles, int offset) {
        Transform result = hinge != null ? hinge.correction(base, angles[offset])
                : spherical != null ? spherical.correction(base, dense(angles, offset))
                : new Transform().mul(new Quaternionf(base.getRotation()).conjugate().mul(bindRotation).normalize());
        if (translation != null) { result.setPosition(translation.correctionOffset(base, angles, offset + rotations)); }
        return result;
    }

    float projectAngle(int variable, float angle, float seed) {
        return isTranslation(variable) ? translation.project(variable - rotations, angle)
                : hinge != null ? hinge.projectAngle(angle, seed) : spherical.projectAngle(variable, angle, seed);
    }

    void currentAngles(Quaternionf local, float[] seeds, float[] angles, int offset) {
        if (hinge != null) {
            angles[offset] = hinge.projectRotation(local, seeds[offset]);
        } else if (spherical != null) {
            Vector3f projected = spherical.projectRotation(local, dense(seeds, offset));
            for (int i = 0; i < spherical.activeCount(); i++) {
                angles[offset + i] = projected.get(spherical.frameAxis(i));
            }
        }
    }

    public float[] extractSeed(Transform base, Transform correction, float[] seeds) {
        float[] reference = seeds != null && seeds.length == activeCount() ? seeds : new float[activeCount()];
        float[] values = new float[activeCount()];
        currentAngles(new Quaternionf(base.getRotation()).mul(correction.getRotation()).normalize(), reference, values, 0);
        if (translation != null) { translation.extract(base, correction, values, rotations); }
        for (int i = 0; i < values.length; i++) { values[i] = projectAngle(i, values[i], reference[i]); }
        return values;
    }

    public Transform projectCorrection(Transform base, Transform correction, float[] seeds) {
        return correction(base, extractSeed(base, correction, seeds), 0);
    }

    /** Compare reconstructed pose: checks both LOCKED directions and LIMITED bounds, including pure-translation rotation. */
    public boolean isLegalCorrection(Transform base, Transform correction, float[] seeds) {
        Transform projected = projectCorrection(base, correction, seeds);
        Transform actualLocal = base.copy().mul(correction);
        Transform projectedLocal = base.copy().mul(projected);
        Quaternionf actual = actualLocal.getRotation(), expected = projectedLocal.getRotation();
        float dot = Math.abs(actual.dot(expected));
        return dot >= 1f - 1.0e-7f
                && actualLocal.getPosition().distance(projectedLocal.getPosition()) <= 1.0e-5f;
    }

    Vector3f parentAxis(int variable, float[] angles, int offset) {
        return isTranslation(variable) ? translation.parentAxis(variable - rotations)
                : spherical.parentAxis(variable, dense(angles, offset));
    }
}
