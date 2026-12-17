package cn.kycraft.lattice.shader;

import java.util.List;

/** Immutable declarations and executable statements for one shader stage. */
public record ShaderModule(
        List<ShaderStructType> structs,
        List<ShaderGlobal> globals,
        List<String> rawPreamble,
        List<String> rawDeclarations,
        ShaderIr.Block entryPoint
) {
    /**
     * Creates a module containing stage declarations and an entry-point block.
     * All collections are defensively copied.
     *
     * @param structs nominal structs declared in this stage
     * @param globals uniforms, samplers, inputs, and outputs
     * @param rawPreamble trusted source lines emitted before declarations
     * @param rawDeclarations trusted declarations emitted before the entry point
     * @param entryPoint executable stage statements
     */
    public ShaderModule {
        structs = List.copyOf(structs);
        globals = List.copyOf(globals);
        rawPreamble = List.copyOf(rawPreamble);
        rawDeclarations = List.copyOf(rawDeclarations);
    }

    /** Creates a module without structs or raw source fragments. */
    public ShaderModule(List<ShaderGlobal> globals, ShaderIr.Block entryPoint) {
        this(List.of(), globals, List.of(), List.of(), entryPoint);
    }
}
