package cn.kycraft.lattice.shader;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;

/**
 * One resource-identified fullscreen or vertex/fragment graphics shader program.
 *
 * <p>Programs are immutable shader IR containers. Construction links the stage interface, shared
 * uniforms and samplers, and all explicitly exposed parameters before a backend emits resources.
 * Use {@link #fullscreen(String, Consumer)} for a built-in fullscreen vertex stage, or
 * {@link #graphics(String, Consumer, Consumer)} when the vertex stage is custom.
 *
 * @param id lowercase {@code namespace:path} resource identifier
 * @param kind whether the program uses the built-in fullscreen stage or a custom graphics pair
 * @param vertexModule custom vertex module, or {@code null} for fullscreen programs
 * @param fragmentModule fragment module that produces the program output
 * @param parameterSchema immutable declarations for uniforms exposed to runtime controls
 */
public record ShaderProgram(
        String id,
        Kind kind,
        ShaderModule vertexModule,
        ShaderModule fragmentModule,
        ShaderParameterSchema parameterSchema
) {
    public ShaderProgram {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(fragmentModule, "fragmentModule");
        Objects.requireNonNull(parameterSchema, "parameterSchema");
        if (!id.matches("[a-z0-9_.-]+:[a-z0-9/._-]+")) {
            throw new IllegalArgumentException("Shader ID must be namespace:path: " + id);
        }
        if (kind == Kind.FULLSCREEN && vertexModule != null) {
            throw new IllegalArgumentException("Fullscreen programs use the built-in fullscreen vertex stage");
        }
        if (kind == Kind.GRAPHICS && vertexModule == null) {
            throw new IllegalArgumentException("Graphics programs require a vertex module");
        }
        if (kind == Kind.GRAPHICS) validateStageInterface(vertexModule, fragmentModule);
        validateLinkedResources(vertexModule, fragmentModule);
        validateExposedParameters(vertexModule, fragmentModule, parameterSchema);
    }

    /**
     * Creates a program without exposed runtime parameters.
     *
     * @param id lowercase {@code namespace:path} resource identifier
     * @param kind program stage configuration
     * @param vertexModule custom vertex module, or {@code null} for fullscreen programs
     * @param fragmentModule fragment module
     */
    public ShaderProgram(String id, Kind kind, ShaderModule vertexModule, ShaderModule fragmentModule) {
        this(id, kind, vertexModule, fragmentModule, ShaderParameterSchema.empty());
    }

    /**
     * Creates a program using the original fullscreen-only record shape.
     *
     * @param id lowercase {@code namespace:path} resource identifier
     * @param kind program kind; {@link Kind#FULLSCREEN} is required when the vertex module is absent
     * @param fragmentModule fragment module
     */
    public ShaderProgram(String id, Kind kind, ShaderModule fragmentModule) {
        this(id, kind, null, fragmentModule, ShaderParameterSchema.empty());
    }

    /**
     * Builds a fullscreen program with the built-in vertex stage.
     *
     * <p>The definition runs immediately and records typed shader operations in a fragment module.
     *
     * @param id lowercase {@code namespace:path} resource identifier
     * @param definition callback that declares fragment inputs, resources, and output statements
     * @return the validated fullscreen program
     * @throws NullPointerException if the definition is {@code null}
     * @throws IllegalArgumentException if the ID, resources, or exposed parameters are invalid
     */
    public static ShaderProgram fullscreen(String id, Consumer<FragmentShaderBuilder> definition) {
        Objects.requireNonNull(definition, "definition");
        FragmentShaderBuilder builder = new FragmentShaderBuilder(true);
        definition.accept(builder);
        ShaderModule fragment = builder.build();
        return new ShaderProgram(
                id, Kind.FULLSCREEN, null, fragment,
                ShaderParameterSchema.of(builder.exposedParameters())
        );
    }

    /**
     * Builds a program from a custom vertex stage and a fragment stage.
     *
     * <p>Every fragment input must match a vertex output by name and type. Resources with the same
     * name across stages must have identical declarations.
     *
     * @param id lowercase {@code namespace:path} resource identifier
     * @param vertexDefinition callback that declares vertex inputs, outputs, and statements
     * @param fragmentDefinition callback that declares fragment inputs, resources, and output
     * @return the validated graphics program
     * @throws NullPointerException if either stage definition is {@code null}
     * @throws IllegalArgumentException if the stage interface or linked resources conflict
     */
    public static ShaderProgram graphics(
            String id,
            Consumer<VertexShaderBuilder> vertexDefinition,
            Consumer<FragmentShaderBuilder> fragmentDefinition
    ) {
        Objects.requireNonNull(vertexDefinition, "vertexDefinition");
        Objects.requireNonNull(fragmentDefinition, "fragmentDefinition");
        VertexShaderBuilder vertex = new VertexShaderBuilder();
        FragmentShaderBuilder fragment = new FragmentShaderBuilder(false);
        vertexDefinition.accept(vertex);
        fragmentDefinition.accept(fragment);
        ShaderModule vertexModule = vertex.build();
        ShaderModule fragmentModule = fragment.build();
        List<ShaderParameter> exposed = new java.util.ArrayList<>(vertex.exposedParameters());
        exposed.addAll(fragment.exposedParameters());
        return new ShaderProgram(
                id, Kind.GRAPHICS, vertexModule, fragmentModule,
                ShaderParameterSchema.of(exposed)
        );
    }

    private static void validateStageInterface(ShaderModule vertex, ShaderModule fragment) {
        Map<String, ShaderGlobal> outputs = new LinkedHashMap<>();
        for (ShaderGlobal global : vertex.globals()) {
            if (global.storage() == ShaderStorage.OUTPUT) outputs.put(global.name(), global);
        }
        for (ShaderGlobal input : fragment.globals()) {
            if (input.storage() != ShaderStorage.INPUT) continue;
            ShaderGlobal output = outputs.get(input.name());
            if (output == null) {
                throw new IllegalArgumentException("Fragment input '" + input.name()
                        + "' has no matching vertex output");
            }
            if (!output.type().equals(input.type())) {
                throw new IllegalArgumentException("Stage interface type mismatch for '" + input.name()
                        + "': vertex=" + output.type() + ", fragment=" + input.type());
            }
        }
    }

    private static void validateLinkedResources(ShaderModule vertex, ShaderModule fragment) {
        Map<String, ShaderGlobal> resources = new LinkedHashMap<>();
        if (vertex != null) collectLinkedResources(resources, vertex);
        collectLinkedResources(resources, fragment);
    }

    private static void collectLinkedResources(Map<String, ShaderGlobal> resources, ShaderModule module) {
        for (ShaderGlobal global : module.globals()) {
            if (global.storage() != ShaderStorage.UNIFORM && global.storage() != ShaderStorage.SAMPLER) continue;
            ShaderGlobal existing = resources.putIfAbsent(global.name(), global);
            if (existing != null && !existing.equals(global)) {
                throw new IllegalArgumentException("Shader resource '" + global.name()
                        + "' has incompatible declarations across stages");
            }
        }
    }

    private static void validateExposedParameters(
            ShaderModule vertex,
            ShaderModule fragment,
            ShaderParameterSchema schema
    ) {
        Map<String, ShaderGlobal> resources = new LinkedHashMap<>();
        if (vertex != null) collectLinkedResources(resources, vertex);
        collectLinkedResources(resources, fragment);
        for (ShaderParameter parameter : schema.parameters()) {
            ShaderGlobal global = resources.get(parameter.name());
            if (global == null || global.storage() != ShaderStorage.UNIFORM || global.isArray()) {
                throw new IllegalArgumentException("Exposed shader parameter is not a scalar/vector/matrix uniform: "
                        + parameter.name());
            }
            if (global.type() != parameter.type().shaderType()) {
                throw new IllegalArgumentException("Exposed shader parameter type mismatch for '"
                        + parameter.name() + "': parameter=" + parameter.type()
                        + ", uniform=" + global.type());
            }
        }
    }

    /** Returns the namespace portion of this program's resource identifier. */
    public String namespace() {
        return id.substring(0, id.indexOf(':'));
    }

    /** Returns the path portion of this program's resource identifier. */
    public String path() {
        return id.substring(id.indexOf(':') + 1);
    }

    public enum Kind {
        /** Uses Minecraft's built-in fullscreen vertex stage and a custom fragment stage. */
        FULLSCREEN,
        /** Uses custom vertex and fragment stages linked by matching inputs and outputs. */
        GRAPHICS
    }
}
