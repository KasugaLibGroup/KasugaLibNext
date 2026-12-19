package cn.kycraft.lattice.scene;

import org.jetbrains.annotations.Nullable;

/**
 * Client render-thread view of a borrowed moving host. Sample the pose from the host's renderer
 * without advancing its clock. Apply the liveness check to the original host instance so an entity
 * that reuses its ID is treated as a different host.
 */
public interface SceneHost {
    /**
     * Checks liveness, including while the attachment is hidden and on client ticks.
     *
     * @return whether the original host can still own the attachment's world placement
     */
    boolean isAlive();

    /**
     * Samples the host frame for a view. The attachment composes its local placement with this pose.
     *
     * @param partialTick interpolation fraction for the view
     * @return the interpolated world pose, or {@code null} to permanently expire the attachment
     */
    @Nullable ScenePose pose(float partialTick);
}
