package cn.kycraft.lattice.shader;

import java.util.Collection;

/**
 * Supplies shader programs to the generated-resource task.
 *
 * <p>Implement this interface in the dedicated shader source set. The Gradle plugin discovers
 * provider classes and compiles their programs into vertex, fragment, and Minecraft JSON resources.
 */
@FunctionalInterface
public interface ShaderProgramProvider {
    /** Returns the programs declared by this provider. */
    Collection<ShaderProgram> shaderPrograms();
}
