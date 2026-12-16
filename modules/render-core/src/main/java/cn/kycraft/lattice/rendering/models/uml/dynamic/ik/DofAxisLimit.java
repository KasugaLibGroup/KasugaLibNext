package cn.kycraft.lattice.rendering.models.uml.dynamic.ik;

/** Immutable axis limit, in radians for rotation and blocks for translation. */
public record DofAxisLimit(DofState state, float min, float max) {
    public DofAxisLimit {
        if (state == null) {
            throw new IllegalArgumentException("DOF state must not be null");
        }
        if (!Float.isFinite(min) || !Float.isFinite(max)) {
            throw new IllegalArgumentException("DOF bounds must be finite");
        }
        if (state == DofState.LIMITED) {
            if (min > 0f || max < 0f || min >= max) {
                throw new IllegalArgumentException("LIMITED bounds must contain zero and satisfy min < max");
            }
        } else if (min != 0f || max != 0f) {
            throw new IllegalArgumentException("only LIMITED permits bounds; FREE/LOCKED require canonical zero bounds");
        }
    }
}
