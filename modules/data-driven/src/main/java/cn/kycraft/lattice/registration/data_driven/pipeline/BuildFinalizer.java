package cn.kycraft.lattice.registration.data_driven.pipeline;

import cn.kycraft.lattice.registration.data_driven.context.BuildContext;

/**
 * One session-scoped hook that runs after every selected definition has been applied.
 */
@FunctionalInterface
public interface BuildFinalizer {
    /**
     * Runs after all selected definitions apply successfully. An unchecked exception
     * fails the session, skips later finalizers and does not undo prior mutations.
     *
     * @param context applied registration context
     * @param content prepared session that was applied
     * @return the value recorded in the build result, which may be null
     */
    Object afterBuild(BuildContext context, PreparedContent content);
}
