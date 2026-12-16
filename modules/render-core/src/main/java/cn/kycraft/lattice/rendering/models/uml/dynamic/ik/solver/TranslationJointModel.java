package cn.kycraft.lattice.rendering.models.uml.dynamic.ik.solver;

import java.util.List;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.DofState;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.JointDefinition;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.JointReference;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.ResolvedJointDof.ResolvedAxis;
import cn.kycraft.lattice.rendering.models.uml.math.Transform;

/** BIND-frame translation, in parent-local block units, independent of the joint rotation variables. */
public final class TranslationJointModel {
    private final Quaternionf bind;
    private final List<ResolvedAxis> axes;

    private TranslationJointModel(Transform bindLocal, JointDefinition joint) {
        bind = bindLocal.getRotation();
        axes = joint.resolveDof().translationAxes();
    }

    public static TranslationJointModel from(Transform bindLocal, JointDefinition joint) {
        if (joint.reference() != JointReference.BIND || !HingeJointModel.supportsLocalTransform(bindLocal)) {
            throw new IllegalArgumentException("translation requires finite affine positive-uniform-scale BIND geometry");
        }
        if (joint.resolveDof().translationAxes().stream().anyMatch(axis -> axis.state() == DofState.FREE)) {
            throw new IllegalArgumentException("FREE translation is unsupported until finite reachability bounds are defined");
        }
        return new TranslationJointModel(bindLocal, joint);
    }

    public int activeCount() { return axes.size(); }

    public float project(int variable, float value) {
        if (!Float.isFinite(value)) { throw new IllegalArgumentException("translation variable must be finite"); }
        var axis = axes.get(variable);
        return Math.clamp(value, axis.min(), axis.max());
    }

    public Vector3f parentAxis(int variable) {
        return bind.transform(axes.get(variable).boneLocalAxis());
    }

    public Vector3f parentOffset(float[] values, int offset) {
        Vector3f result = new Vector3f();
        for (int i = 0; i < activeCount(); i++) { result.fma(values[offset + i], parentAxis(i)); }
        return result;
    }

    /** correction translation is transformed through base's inverse linear part, preserving its authored origin/scale. */
    public Vector3f correctionOffset(Transform base, float[] values, int offset) {
        return base.invertTransform().transformDirection(parentOffset(values, offset));
    }

    public void extract(Transform base, Transform correction, float[] destination, int offset) {
        Vector3f parent = base.transform().transformDirection(correction.getPosition());
        for (int i = 0; i < activeCount(); i++) { destination[offset + i] = parent.dot(parentAxis(i)); }
    }
}
