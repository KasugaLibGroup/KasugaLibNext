package cn.kycraft.lattice.shader.compiler;

import cn.kycraft.lattice.shader.ShaderProgram;
import cn.kycraft.lattice.shader.ShaderProgramProvider;
import cn.kycraft.lattice.shader.backend.MinecraftGlsl150Backend;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * Compiles already-built Java shader programs into Minecraft resources.
 *
 * <p>This utility writes generated GLSL and shader JSON as UTF-8 files beneath the supplied
 * output directory. It does not discover providers or compile Java source itself; the Gradle
 * plugin owns provider discovery and task wiring.
 */
public final class ShaderResourceCompiler {
    private ShaderResourceCompiler() {}

    /**
     * Compiles every program returned by the supplied providers.
     *
     * @param providers shader program providers
     * @param outputDirectory destination root for generated resources
     * @return counts and resource contents produced by this call
     * @throws IOException if a generated resource cannot be written
     * @throws IllegalArgumentException if programs generate the same resource path
     */
    public static CompilationResult compileProviders(
            Collection<? extends ShaderProgramProvider> providers,
            Path outputDirectory
    ) throws IOException {
        Objects.requireNonNull(providers, "providers");
        return compile(
                providers.stream().flatMap(provider -> provider.shaderPrograms().stream()).toList(),
                outputDirectory
        );
    }

    /**
     * Generates and writes resources for the given programs.
     *
     * <p>Each program produces a vertex shader, fragment shader, and Minecraft shader JSON file.
     * Resource path collisions fail before files are written.
     *
     * @param programs validated shader programs
     * @param outputDirectory destination root; missing parent directories are created
     * @return counts and resource contents produced by this call
     * @throws IOException if a generated resource cannot be written
     * @throws IllegalArgumentException if two programs generate the same resource path
     */
    public static CompilationResult compile(
            Collection<ShaderProgram> programs,
            Path outputDirectory
    ) throws IOException {
        Objects.requireNonNull(programs, "programs");
        Objects.requireNonNull(outputDirectory, "outputDirectory");
        Map<String, String> resources = new LinkedHashMap<>();
        for (ShaderProgram program : programs) {
            MinecraftGlsl150Backend.generate(Objects.requireNonNull(program, "program"))
                    .resources()
                    .forEach((path, source) -> {
                        if (resources.putIfAbsent(path, source) != null) {
                            throw new IllegalArgumentException("Duplicate generated shader resource: " + path);
                        }
                    });
        }

        for (Map.Entry<String, String> resource : resources.entrySet()) {
            Path output = outputDirectory.resolve(resource.getKey());
            Files.createDirectories(output.getParent());
            Files.writeString(output, resource.getValue(), StandardCharsets.UTF_8);
        }
        return new CompilationResult(programs.size(), resources.size(), Map.copyOf(resources));
    }

    /**
     * Summary and generated text from one resource compilation.
     *
     * @param programCount number of input shader programs
     * @param resourceCount number of generated resource files
     * @param resources generated resource paths mapped to UTF-8 contents
     */
    public record CompilationResult(
            int programCount,
            int resourceCount,
            Map<String, String> resources
    ) {}
}
