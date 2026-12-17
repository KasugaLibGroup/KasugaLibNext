package cn.kycraft.lattice.rendering.models.mc.source.model;

import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Set;

/**
 * Thread-visible gate for the resource generation consumed by the MC model pipelines.
 *
 * <p>The gate closes synchronously when a {@link LatticeModelManager} starts a reload and only
 * opens after its textures have been applied and the new model generation has been published.
 * While closed (or after a failed reload), new mounts ({@code LatticeModelPipelines.createAndBind})
 * return {@code null} and library world drawing is skipped, so no backend instance observes a
 * half-swapped atlas.
 */
public final class ModelResourceReadiness {

    public enum State { UNREADY, RELOADING, READY, FAILED }

    private static final Object LOCK = new Object();
    private static final Set<Object> pending = Collections.newSetFromMap(new IdentityHashMap<>());
    // READY before any reload: nothing published yet, so lookups fail naturally instead of
    // blocking standalone pipelines/tests that publish models without a LatticeModelManager.
    private static State state = State.READY;

    private ModelResourceReadiness() {}

    /** Called at the synchronous entry of a model manager reload; referenced by owner identity. */
    public static void beginReload(Object owner) {
        synchronized (LOCK) {
            pending.add(owner);
            state = State.RELOADING;
        }
    }

    /** Called when the reload future completes. Failures keep the gate closed until a later reload succeeds. */
    public static void completeReload(Object owner, boolean success) {
        synchronized (LOCK) {
            pending.remove(owner);
            if (!success) state = State.FAILED;
            else if (pending.isEmpty()) state = State.READY;
        }
    }

    public static State state() {
        synchronized (LOCK) {
            return pending.isEmpty() ? state : State.RELOADING;
        }
    }

    public static boolean isReady() {
        return state() == State.READY;
    }
}
