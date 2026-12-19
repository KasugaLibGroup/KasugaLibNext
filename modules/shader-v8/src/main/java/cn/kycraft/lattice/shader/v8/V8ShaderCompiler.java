package cn.kycraft.lattice.shader.v8;

import cn.kycraft.lattice.shader.ShaderProgram;
import com.caoccao.javet.exceptions.JavetException;
import com.caoccao.javet.interop.V8Guard;
import com.caoccao.javet.interop.V8Host;
import com.caoccao.javet.interop.V8Runtime;
import com.caoccao.javet.interop.executors.IV8Executor;
import com.caoccao.javet.values.V8Value;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * Executes JavaScript definitions against the existing typed Java shader DSL.
 * Each call owns and closes a standalone V8 runtime; returned programs contain no guest callbacks.
 * Instances are immutable and may be shared between threads.
 */
public final class V8ShaderCompiler {
    /** Default timeout for evaluating one shader definition, in milliseconds. */
    public static final long DEFAULT_TIMEOUT_MILLIS = 2_000;

    private final long timeoutMillis;

    /** Creates a compiler with {@link #DEFAULT_TIMEOUT_MILLIS}. */
    public V8ShaderCompiler() {
        this(DEFAULT_TIMEOUT_MILLIS);
    }

    /**
     * Sets the wall-clock timeout for V8 evaluation, including synchronous DSL callbacks.
     * This guards against runaway scripts, not excessive memory use.
     *
     * @param timeoutMillis positive timeout in milliseconds
     */
    public V8ShaderCompiler(long timeoutMillis) {
        if (timeoutMillis <= 0) throw new IllegalArgumentException("Timeout must be positive");
        this.timeoutMillis = timeoutMillis;
    }

    /**
     * Reads a UTF-8 definition. The path is retained in script diagnostics.
     *
     * @param source shader definition file
     * @return the constructed program
     * @throws IOException if the source cannot be read
     * @throws ShaderScriptException if evaluation or shader validation fails
     */
    public ShaderProgram compile(Path source) throws IOException {
        return compile(source, Map.of());
    }

    /**
     * Reads a UTF-8 script and makes caller-provided GLSL snippets available through
     * {@code glsl(name)}. The script cannot read files itself.
     *
     * @param source shader definition file
     * @param glslSources named, trusted GLSL snippets
     * @return the constructed program
     * @throws IOException if the script cannot be read
     * @throws ShaderScriptException if evaluation or shader validation fails
     */
    public ShaderProgram compile(Path source, Map<String, String> glslSources) throws IOException {
        Objects.requireNonNull(source, "source");
        return compile(source.toString(), Files.readString(source, StandardCharsets.UTF_8), glslSources);
    }

    /**
     * Reads the specified UTF-8 GLSL files before evaluating the UTF-8 script.
     * Keys are explicit source names, not paths resolved by the script.
     *
     * @param source shader definition file
     * @param glslFiles named, trusted GLSL files
     * @return the constructed program
     * @throws IOException if a script or GLSL file cannot be read
     * @throws ShaderScriptException if evaluation or shader validation fails
     */
    public ShaderProgram compileWithGlslFiles(Path source, Map<String, Path> glslFiles) throws IOException {
        Objects.requireNonNull(glslFiles, "glslFiles");
        Map<String, String> sources = new LinkedHashMap<>();
        for (Map.Entry<String, Path> entry : glslFiles.entrySet()) {
            sources.put(entry.getKey(), Files.readString(entry.getValue(), StandardCharsets.UTF_8));
        }
        return compile(source, sources);
    }

    /**
     * Evaluates a definition whose final expression must be a {@link ShaderProgram}.
     * Globals {@code Shader}, {@code ShaderParameter}, {@code ShaderParameterType},
     * {@code ShaderStructType} and {@code ShaderType} expose the Java DSL directly.
     * JavaScript control flow executes immediately; use builder control flow for GLSL.
     *
     * @param sourceName diagnostic source name, such as {@code screen-tint.js}
     * @param source JavaScript source text
     * @return a program that remains usable after this method closes the runtime
     * @throws ShaderScriptException if evaluation fails or times out, validation fails,
     *                               or the result is not a program
     */
    public ShaderProgram compile(String sourceName, CharSequence source) {
        return compile(sourceName, source, Map.of());
    }

    /**
     * Evaluates a script with named, caller-provided GLSL snippets accessible via
     * {@code glsl(name)}. Snippets are unchecked raw GLSL and must be trusted.
     *
     * @param sourceName diagnostic source name
     * @param source JavaScript source text
     * @param glslSources named, trusted GLSL snippets
     * @return the constructed program
     * @throws ShaderScriptException if evaluation or shader validation fails
     */
    public ShaderProgram compile(String sourceName, CharSequence source, Map<String, String> glslSources) {
        Objects.requireNonNull(sourceName, "sourceName");
        Objects.requireNonNull(source, "source");
        Map<String, String> snippets = Map.copyOf(glslSources);
        try (V8Runtime runtime = V8Host.getV8Instance().createV8Runtime();
             ShaderDslBindings bindings = new ShaderDslBindings(runtime)) {
            bindings.install(snippets);
            IV8Executor executor = runtime.getExecutor(source.toString()).setResourceName(sourceName);
            try (V8Guard guard = runtime.getGuard(timeoutMillis, true);
                 V8Value result = executor.execute()) {
                if (bindings.unwrap(result) instanceof ShaderProgram program) return program;
                throw new ShaderScriptException(sourceName, 0, 0,
                        "Shader script must evaluate to a ShaderProgram as its final expression", null);
            }
        } catch (JavetException exception) {
            throw ShaderScriptException.from(sourceName, exception);
        }
    }
}
