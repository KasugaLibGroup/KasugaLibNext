# Shader DSL

Lattice's Shader DSL builds a typed shader intermediate representation in Java and generates GLSL 150 with Minecraft core-shader JSON. It validates graphics-stage interfaces and resource declarations during construction. Interface and member documentation lives in [Javadoc](https://lib.kycraft.cn/en/docs/reference/README).

## Features

- Java lambdas run during construction to create shader IR. Use DSL control-flow builders for branches that must remain dynamic in GLSL.
- Supports fullscreen and vertex/fragment graphics programs, common vectors and matrices, uniforms, samplers, local variables, structs, and texture sampling.
- The optional V8 frontend lets JavaScript build the same typed shader IR as Java.
- ShaderParameter can expose uniforms to runtime controls or host configuration.
- Runtime-generated shader bundles can be used with resource-pack shaders.

## Gradle setup

Apply the Shader plugin to the module that uses the DSL:

    plugins {
        id 'builder.lattice.shader'
    }

The plugin collects providers from the shader source set, generates vertex shaders, fragment shaders, and Minecraft JSON, then adds the generated directory to main resources.

## JavaScript on V8

The optional `:modules:shader-v8` frontend uses Javet `5.0.1`, the same V8 binding as game scripts. It can run without Minecraft and is not bundled in `lattice-library`.

For a local build, run `./gradlew :modules:shader:publishMavenJavaPublicationToMavenLocal :modules:shader-v8:publishMavenJavaPublicationToMavenLocal` in the Lattice repository. In the consuming project, use `mavenLocal()` and `mavenCentral()`, set `latticeVersion` to the published version (default `1.0.0-nightly-local`), and select the V8 native JAR for your JVM. For example, on Linux x86-64:

```groovy
dependencies {
    implementation "cn.kycraft.lattice:shader-v8:${latticeVersion}"
    runtimeOnly 'com.caoccao.javet:javet-v8-linux-x86_64:5.0.1'
}
```

The repository's test and export tasks select the native JAR automatically. If the host already loads the matching V8 library, no second copy is needed.

```java
import cn.kycraft.lattice.shader.ShaderProgram;
import cn.kycraft.lattice.shader.v8.V8ShaderCompiler;
import java.nio.file.Path;

ShaderProgram program = new V8ShaderCompiler().compile(Path.of("examples/shader-dsl/prism-scan.js"));
```

The script's final expression must return a `ShaderProgram`, for example `Shader.fullscreen(...)`. Each compilation gets its own V8 runtime. The default execution timeout is 2,000 ms; `new V8ShaderCompiler(timeoutMillis)` sets a different timeout. This limits runaway execution, not memory use.

## Resources and safety

Keep GLSL helpers in separate resource files. Have the host load them explicitly and pass them to the shader compilation workflow. Do not embed shader source in Java, Kotlin, or JavaScript strings.

Raw GLSL is a trusted escape hatch and bypasses DSL type checking. Prefer the typed DSL; when native GLSL is required, keep snippets in resource files and restrict their insertion points.

## Reference and validation

See Javadoc for available members, parameters, and failure conditions in [ShaderProgram](https://lib.kycraft.cn/en/docs/reference/README?type=cn.kycraft.lattice.shader.ShaderProgram), [ShaderParameter](https://lib.kycraft.cn/en/docs/reference/README?type=cn.kycraft.lattice.shader.ShaderParameter), and [ShaderResourceCompiler](https://lib.kycraft.cn/en/docs/reference/README?type=cn.kycraft.lattice.shader.compiler.ShaderResourceCompiler).

    ./gradlew :modules:shader:check
    ./gradlew :modules:shader-v8:check
