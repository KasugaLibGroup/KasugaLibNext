/**
 * Minecraft scene hosts, temporary stages and world-space model/lights placement.
 *
 * <p>{@link cn.kycraft.lattice.scene.SceneModels} owns model and display targets inside a client
 * scene, while {@link cn.kycraft.lattice.scene.MinecraftStage} and
 * {@link cn.kycraft.lattice.scene.SceneWarmup} support disposable set pieces and readiness
 * gating. Scene poses use double-precision world origins and origin-relative float transforms.</p>
 */
package cn.kycraft.lattice.scene;
