package cn.kycraft.lattice.rendering.models.uml.dynamic.tick_loop.handler;

import cn.kycraft.lattice.rendering.models.uml.dynamic.tick_loop.ModelTickLoop;
import cn.kycraft.lattice.rendering.models.uml.dynamic.tick_loop.PendingTransform;
import cn.kycraft.lattice.rendering.models.uml.structure.Model;
import org.joml.Vector3f;

import java.util.Objects;

/**
 * Writes a world-space position target for one named skeleton IK chain into the
 * skeleton as a transient, single-tick target. Mounted pre-IK via
 * {@code loop.addPreIk(...)}; the IK stage consumes (and the next tick's
 * preamble clears) whatever this module publishes.
 *
 * <p>The name is an <b>effective chain ID</b> of the mounted rig, not a bone
 * name. PMX-derived chains use their controller bone name as the chain ID, so
 * the two coincide there; data-authored chains (for example {@code components.ik})
 * keep the name recorded when the rig was bound, which may differ from any bone
 * name. Unknown IDs are rejected by {@code setFrameIkTarget} and this module
 * then publishes nothing for the tick.</p>
 */
public final class IkTargetModule implements ModelTickLoopModule {
    private final String chainId;
    private volatile Target target;

    public IkTargetModule(String chainId, Vector3f worldTarget) {
        this(chainId, worldTarget, 1f);
    }

    public IkTargetModule(String chainId, Vector3f worldTarget, float weight) {
        if (chainId == null || chainId.isBlank()) {
            throw new IllegalArgumentException("IK chain id must not be blank");
        }
        this.chainId = chainId;
        setTarget(worldTarget, weight);
    }

    /** Effective IK chain ID targeted by this module. */
    public String chainId() { return chainId; }

    /** Historical accessor name; the value is a chain ID, not a bone name. */
    public String controllerBone() { return chainId; }

    public Vector3f target() { return new Vector3f(target.position); }
    public float weight() { return target.weight; }
    public boolean enabled() { return target.enabled; }

    public void setTarget(Vector3f worldTarget) { setTarget(worldTarget, weight()); }

    public void setTarget(Vector3f worldTarget, float weight) {
        Vector3f position = new Vector3f(Objects.requireNonNull(worldTarget, "worldTarget"));
        if (!position.isFinite() || !Float.isFinite(weight) || weight < 0f || weight > 1f) {
            throw new IllegalArgumentException("IK target must be finite and weight within [0, 1]");
        }
        Target previous = target;
        target = new Target(position, weight, previous == null || previous.enabled);
    }

    public void setEnabled(boolean enabled) {
        Target value = target;
        target = new Target(value.position, value.weight, enabled);
    }

    @Override
    public void tick(Model model, PendingTransform[] transforms, ModelTickLoop loop, float deltaTime) {
        Target value = target;
        if (value.enabled) {
            loop.getInstance().getSkeletonInstance()
                    .setFrameIkTarget(chainId, value.position, value.weight);
        }
    }

    @Override
    public void destroy(Model model) {}

    private record Target(Vector3f position, float weight, boolean enabled) {
        private Target {
            position = new Vector3f(position);
        }
    }
}
