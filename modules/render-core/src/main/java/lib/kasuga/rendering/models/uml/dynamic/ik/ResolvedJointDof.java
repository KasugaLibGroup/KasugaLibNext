package lib.kasuga.rendering.models.uml.dynamic.ik;

import java.util.List;
import java.util.Objects;
import org.joml.Vector3f;

/** Definition-only compilation. Axes follow X/Y/Z order and exclude LOCKED axes. */
public record ResolvedJointDof(DofKind kind, List<ResolvedAxis> axes) {
    public ResolvedJointDof {
        Objects.requireNonNull(kind, "kind");
        axes = List.copyOf(axes);
    }

    public int activeCount() { return axes.size(); }

    /** Only rotation axes enter the current solver variable vector. */
    public int rotationCount() {
        return kind == DofKind.REVOLUTE || kind == DofKind.SPHERICAL ? axes.size() : 0;
    }

    public enum DofKind { REVOLUTE, SPHERICAL, PRISMATIC, FIXED, CONE_TWIST, LEGACY }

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
