package cn.kycraft.lattice.shader;

import java.util.List;
import java.util.Objects;

/**
 * A stage-global input, output, uniform, or sampler declaration.
 *
 * <p>Uniform defaults belong to program metadata; they are not initializers in the
 * generated GLSL declaration.
 *
 * @param storage stage storage qualifier
 * @param type shader value type of the declaration or its array elements
 * @param name GLSL identifier
 * @param arrayLength zero for a non-array or greater than one for an array
 * @param defaultValues ordered default values, copied on construction
 */
public record ShaderGlobal(
        ShaderStorage storage,
        ShaderValueType type,
        String name,
        int arrayLength,
        List<Number> defaultValues
) {
    /**
     * Validates a declaration and stores an immutable copy of its defaults.
     *
     * @throws NullPointerException if a required component or default value is null
     * @throws IllegalArgumentException if the identifier or array length is invalid, a stage input
     *         or output is an array, a uniform default is non-finite, or sampler storage uses a non-sampler type
 */
    public ShaderGlobal {
        Objects.requireNonNull(storage, "storage");
        Objects.requireNonNull(type, "type");
        ShaderNames.requireIdentifier(name);
        if (arrayLength < 0 || arrayLength == 1) {
            throw new IllegalArgumentException("arrayLength must be 0 for scalar/vector or greater than 1");
        }
        defaultValues = List.copyOf(defaultValues);
        if (storage == ShaderStorage.UNIFORM) {
            for (Number value : defaultValues) {
                if (!Float.isFinite(value.floatValue())) {
                    throw new IllegalArgumentException("Uniform default must be finite");
                }
            }
        }
        if ((storage == ShaderStorage.INPUT || storage == ShaderStorage.OUTPUT) && arrayLength != 0) {
            throw new IllegalArgumentException("Stage inputs and outputs cannot be arrays in this profile");
        }
        if (storage == ShaderStorage.SAMPLER && type != ShaderType.SAMPLER_2D) {
            throw new IllegalArgumentException("Sampler storage requires a sampler type");
        }
    }

    /**
     * Returns whether this declaration has array storage.
     *
     * @return true if the declared array length is greater than one
 */
    public boolean isArray() {
        return arrayLength > 0;
    }
}
