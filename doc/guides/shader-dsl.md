# Shader DSL

Lattice 的 Shader DSL 用 Java 构建带类型的 shader 中间表示，并生成 GLSL 150 与 Minecraft core-shader JSON。构建期会校验图形程序的阶段接口和资源声明。接口与成员说明见 [Javadoc](https://lib.kycraft.cn/docs/reference/README)。

## 功能概览

- Java lambda 在构建期立即执行，用来创建 shader IR；最终 GLSL 中的动态分支应使用 DSL 控制流构造。
- 支持 fullscreen 与 vertex/fragment 图形程序、常用向量和矩阵、uniform、sampler、局部变量、结构体及纹理采样。
- 可选的 V8 前端让 JavaScript 与 Java 构建相同的类型化 shader IR。
- ShaderParameter 可将 uniform 暴露给运行时界面或宿主配置。
- 运行时生成的 shader bundle 可与资源包 shader 配合使用。

## Gradle 接入

在使用 DSL 的模块应用 Shader 插件：

    plugins {
        id 'builder.lattice.shader'
    }

插件会收集 shader 源集中的 provider，生成顶点 shader、片元 shader 和 Minecraft JSON，并将生成目录加入主资源。

## 用 V8 执行 JavaScript

可选模块 `:modules:shader-v8` 与游戏脚本一样，通过 Javet `5.0.1` 调用 V8。它不依赖 Minecraft，也不随 `lattice-library` 打包。

本地接入时，先在 Lattice 仓库运行 `./gradlew :modules:shader:publishMavenJavaPublicationToMavenLocal :modules:shader-v8:publishMavenJavaPublicationToMavenLocal`。在使用方工程配置 `mavenLocal()` 和 `mavenCentral()`，将 `latticeVersion` 设为发布版本（默认 `1.0.0-nightly-local`），并按 JVM 所在的操作系统和架构选择 V8 原生库。以 Linux x86-64 为例：

```groovy
dependencies {
    implementation "cn.kycraft.lattice:shader-v8:${latticeVersion}"
    runtimeOnly 'com.caoccao.javet:javet-v8-linux-x86_64:5.0.1'
}
```

仓库内的测试和导出任务会自动选择原生库。若宿主已加载匹配的 V8 原生库，则无需重复引入。

```java
import cn.kycraft.lattice.shader.ShaderProgram;
import cn.kycraft.lattice.shader.v8.V8ShaderCompiler;
import java.nio.file.Path;

ShaderProgram program = new V8ShaderCompiler().compile(Path.of("examples/shader-dsl/prism-scan.js"));
```

脚本的最后一个表达式应返回 `ShaderProgram`，例如 `Shader.fullscreen(...)`。每次编译都会创建独立的 V8 运行时，默认执行超时为 2,000 毫秒，可用 `new V8ShaderCompiler(timeoutMillis)` 调整。超时机制用于中止失控的脚本，不限制内存用量。

## 资源与安全

GLSL helper 应放在独立的资源文件中，由宿主显式加载并传给 shader 编译流程。不要把 shader 源码嵌入 Java、Kotlin 或 JavaScript 字符串。

raw GLSL 是受信任内容的逃生口，不经过 DSL 类型检查。优先使用类型化 DSL；确需原生 GLSL 时，将片段保存在资源文件并限制插入位置。

## 查阅与验证

从 [ShaderProgram](https://lib.kycraft.cn/docs/reference/README?type=cn.kycraft.lattice.shader.ShaderProgram)、[ShaderParameter](https://lib.kycraft.cn/docs/reference/README?type=cn.kycraft.lattice.shader.ShaderParameter) 和 [ShaderResourceCompiler](https://lib.kycraft.cn/docs/reference/README?type=cn.kycraft.lattice.shader.compiler.ShaderResourceCompiler) 的 Javadoc 查看可用成员、参数和错误条件。

    ./gradlew :modules:shader:check
    ./gradlew :modules:shader-v8:check
