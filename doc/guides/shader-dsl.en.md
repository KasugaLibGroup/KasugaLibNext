# Shader DSL

Lattice's Shader DSL builds a typed shader intermediate representation in Java and generates GLSL 150 with Minecraft core-shader JSON. It validates graphics-stage interfaces and resource declarations during construction. Interface and member documentation lives in [Javadoc](https://lib.kycraft.cn/en/docs/reference/README).

## Features

- Java lambdas run during construction to create shader IR. Use DSL control-flow builders for branches that must remain dynamic in GLSL.
- Supports fullscreen and vertex/fragment graphics programs, common vectors and matrices, uniforms, samplers, local variables, structs, and texture sampling.
- The optional GraalJS module runs the same DSL and produces the same shader IR.
- ShaderParameter can expose uniforms to runtime controls or host configuration.
- Runtime-generated shader bundles can be used with resource-pack shaders.

## Gradle setup

Apply the Shader plugin to the module that uses the DSL:

    plugins {
        id 'builder.lattice.shader'
    }

The plugin collects providers from the shader source set, generates vertex shaders, fragment shaders, and Minecraft JSON, then adds the generated directory to main resources. To use GraalJS, add the optional :modules:shader-graal module as a dependency; the main library does not include GraalVM by default.

## Resources and safety

Keep GLSL helpers in separate resource files. Have the host load them explicitly and pass them to the shader compilation workflow. Do not embed shader source in Java, Kotlin, or JavaScript strings.

Raw GLSL is a trusted escape hatch and bypasses DSL type checking. Prefer the typed DSL; when native GLSL is required, keep snippets in resource files and restrict their insertion points.

## Reference and validation

See Javadoc for available members, parameters, and failure conditions in [ShaderProgram](https://lib.kycraft.cn/en/docs/reference/README?type=cn.kycraft.lattice.shader.ShaderProgram), [ShaderParameter](https://lib.kycraft.cn/en/docs/reference/README?type=cn.kycraft.lattice.shader.ShaderParameter), and [ShaderResourceCompiler](https://lib.kycraft.cn/en/docs/reference/README?type=cn.kycraft.lattice.shader.compiler.ShaderResourceCompiler).

    ./gradlew :modules:shader:check
    ./gradlew :modules:shader-graal:check
