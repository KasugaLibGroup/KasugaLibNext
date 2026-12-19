package cn.kycraft.lattice.rendering.models.mc.proxies;

import cn.kycraft.lattice.rendering.models.uml.dynamic.fsm.TransformLerp;
import cn.kycraft.lattice.rendering.models.uml.math.Transform;

import java.util.Objects;

/**
 * Immutable previous/current model-group root used by every rigid part in one scope.
 *
 * @param previous root transform at the earlier logical sample
 * @param current root transform at the later logical sample
 */
public record RootSnapshot(Transform previous, Transform current) {

    /**
     * Copies both transforms and verifies that all matrix entries are finite.
     *
     * @throws NullPointerException if either transform is null
     * @throws IllegalArgumentException if either transform has a non-finite matrix entry
     */
    public RootSnapshot {
        previous = copyFinite(previous, "previous");
        current = copyFinite(current, "current");
    }

    /**
     * Returns a defensive copy of the previous root.
     *
     * @return independent mutable transform
     */
    @Override
    public Transform previous() {
        return previous.copy();
    }

    /**
     * Returns a defensive copy of the current root.
     *
     * @return independent mutable transform
     */
    @Override
    public Transform current() {
        return current.copy();
    }

    /**
     * Samples into the caller's result transform. This overload still allocates interpolation scratch space.
     *
     * @param partialTick finite interpolation fraction passed through to transform interpolation
     * @param target caller-owned destination
     * @return the supplied destination
     * @throws IllegalArgumentException if the fraction is not finite
     * @throws NullPointerException if the destination is null
     */
    public Transform at(float partialTick, Transform target) {
        return at(partialTick, target, new TransformLerp.Scratch());
    }

    Transform at(float partialTick, Transform target, TransformLerp.Scratch scratch) {
        if (!Float.isFinite(partialTick)) {
            throw new IllegalArgumentException("partialTick must be finite");
        }
        TransformLerp.lerpInto(previous, current, partialTick,
                Objects.requireNonNull(target, "target"), scratch);
        return target;
    }

    /**
     * Samples into a newly allocated result.
     *
     * @param partialTick finite interpolation fraction
     * @return new sampled root transform
     * @throws IllegalArgumentException if the fraction is not finite
     */
    public Transform at(float partialTick) {
        return at(partialTick, new Transform());
    }

    private static Transform copyFinite(Transform value, String name) {
        Transform copy = Objects.requireNonNull(value, name).copy();
        for (int row = 0; row < 4; row++) {
            for (int column = 0; column < 4; column++) {
                if (!Float.isFinite(copy.transform().get(row, column))) {
                    throw new IllegalArgumentException(name + " transform must be finite");
                }
            }
        }
        return copy;
    }
}
