package cn.kycraft.lattice.rendering.models.uml.dynamic.ik;

import java.util.List;
import java.util.Objects;
import org.joml.Vector3f;

/** Definition-only compilation. Axes follow X/Y/Z order and exclude LOCKED axes. */
public record ResolvedJointDof(DofKind kind, List<ResolvedAxis> axes, int rotationCount) {
    public ResolvedJointDof {
        Objects.requireNonNull(kind, "kind");
        axes = List.copyOf(axes);
        if (rotationCount < 0 || rotationCount > axes.size()) {
            throw new IllegalArgumentException("invalid rotation variable slice");
        }
    }

    public int activeCount() { return axes.size(); }

    public ResolvedJointDof(DofKind kind, List<ResolvedAxis> axes) {
        this(kind, axes, kind == DofKind.REVOLUTE || kind == DofKind.SPHERICAL ? axes.size() : 0);
    }

    public int translationCount() { return axes.size() - rotationCount; }
    public List<ResolvedAxis> rotationAxes() { return axes.subList(0, rotationCount); }
    public List<ResolvedAxis> translationAxes() { return axes.subList(rotationCount, axes.size()); }

    public enum DofKind { REVOLUTE, SPHERICAL, PRISMATIC, MIXED, FIXED, CONE_TWIST, LEGACY }

    /** frameAxis is 0/1/2 for X/Y/Z, or -1 for an arbitrary preset axis. */
    public record ResolvedAxis(int frameAxis, Vector3f boneLocalAxis, DofState state, float min, float max) {
        public ResolvedAxis {
            if (frameAxis < -1 || frameAxis > 2 || !IkValidation.unitVector(boneLocalAxis)
                    || state == null || state == DofState.LOCKED || !Float.isFinite(min)
                    || !Float.isFinite(max) || min > max) {
                throw new IllegalArgumentException("invalid resolved DOF axis");
            }
            boneLocalAxis = new Vector3f(boneLocalAxis);
        }

        @Override
        public Vector3f boneLocalAxis() { return new Vector3f(boneLocalAxis); }
    }
}
