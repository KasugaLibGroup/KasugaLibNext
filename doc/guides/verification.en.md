# Build and Verification Entries

Run from the repository root. The tasks below are listed with the evidence they provide; this does not mean the current documentation pass re-ran client or GPU acceptance.
Model selection, configuration and output paths for a specific topic are in the matching API reference.

## Optional Create Loading Regression

```bash
./gradlew :modules:create:createCompatTest
```

A standalone JVM checks missing-Create Mixin skipping, curve API selection and automatic subscriber method-type isolation without bootstrapping the full FML test environment. `renderingReleaseCheck` includes this task. It does not replace game or in-world acceptance. macOS ARM64 startup was checked without Create/Iris and with Create but no Iris, through texture loading and continued execution; other combinations/platforms remain separate records.

## JVM And Release Checks

```sh
./gradlew :modules:modelling:modelUnitTest
./gradlew :modules:formula:test
./gradlew :modules:shader-graal:check :modules:shader-graal:assemble :modules:shader:test
./gradlew renderingReleaseCheck
```

`modelUnitTest` runs the modelling tests on a plain JVM/JUnit setup, avoiding the NeoForge dedicated-server launcher.
When CMake is configured for the current platform, the Box3D native tests are included; without native build capability the matching tags are excluded.
Local PMX/glTF asset tests also depend on a local fixture, so a skipped result for a missing optional asset cannot count as real-asset verification.

`shader-graal:check` runs real GraalJS on a plain Java 21 JVM. It compares scripted and Java-built IR, GLSL, JSON, and parameter schemas, and checks diagnostics, access restrictions, statement limits, and context isolation without starting Minecraft.

`renderingReleaseCheck` covers Gradle plugin tests, shader tests/assemble, shader-graal check/assemble, render-core/render-opengl assemble, the modelling JVM tests, contentTesting compilation and the jar/source/javadoc artifacts, plus library assemble.
That task is not the same as running a real Minecraft world or running every standalone GL regression.

## Animation logic benchmarks

```sh
./gradlew :modules:modelling:modelBench '-PlatticeBenchmark=.*(ClipTick|StateMachine|ModelPoseTarget)Benchmark.*'
```

`ClipTickBenchmark` measures the same 64-bone loop with no pose consumer, a direct pose sink, and a pose evaluator.
`ModelPoseTargetBenchmark` measures time percentiles and allocations for one render sample and write. It covers empty, one-bone and two-bone poses, plus a mix of clears, holds, interpolation and bone-set changes. Inputs are precomputed, so measurements exclude clip evaluation and drawing.
`StateMachineBenchmark` runs ticks and events with 0 or 32 persistent variables.
Compare time and allocation per operation in `modules/modelling/build/reports/jmh/results.json`.

## ByteBuffer and upload preparation

```sh
./gradlew :modules:modelling:modelBench '-PlatticeBenchmark=.*(ByteBuffer|ParticleBuffer)Benchmark.*|.*FlatModelBenchmark\.(packedLight|lightAndAlpha|deferredLight|uniformLight)$'
./gradlew :modules:modelling:modelBench '-PlatticeBenchmark=.*NativeAllocationBenchmark.*'
```

`ByteBufferBenchmark` uses fixed storage to compare temporary views, retained slices, indexed copies and bulk float writes.
Copy and palette merge scores cover one record. Float write scores cover one array. Each trial checks the output after timing.
`ParticleBufferBenchmark` measures whole groups, including packing, copying, sorting, reordering, visibility traversal and full sorted preparation.
`sortedInput` measures detecting and reusing an input buffer already in camera order.
`FlatModelBenchmark` uses 6,144 vertices to compare light changes, simultaneous alpha mode changes, instancing and direct draws using light uniforms.

`NativeAllocationBenchmark` separates allocation and release from writing the full payload. It uses a 128 MiB JVM direct memory limit and a fixed 256 MiB Java heap.
`gc.alloc.rate.norm` measures Java heap allocation only. All these benchmarks stop before OpenGL submission. Each run replaces `modules/modelling/build/reports/jmh/results.json`.
With a native Box3D library for the host, use `'-PlatticeBenchmark=.*ContactQueryBenchmark.*'` to measure contact queries separately.

## Standalone OpenGL Harness

```sh
./gradlew :modules:modelling:renderGlTest
./gradlew :modules:modelling:renderPreview
./gradlew :modules:modelling:renderBench
./gradlew :modules:modelling:renderBench -PlatticeRenderScene=model-lighting \
  -PlatticeRenderWarmup=36 -PlatticeRenderFrames=128
./gradlew :modules:modelling:renderBench -PlatticeRenderScene=lights \
  -PlatticeRenderWidth=1920 -PlatticeRenderHeight=1080 \
  -PlatticeRenderWarmup=45 -PlatticeRenderFrames=200
```

These tasks start a standalone OpenGL context. Shaders, upload, framebuffer, GPU readback and timer queries run on the current platform; they do not by themselves prove the same results on Minecraft, Sodium/Iris or another platform. For cloud-field scene selection see [Volumetric clouds API](https://lib.kycraft.cn/en/docs/reference/README?type=cn.kycraft.lattice.rendering.cloud.SkyCloudSettings).

The `model-lighting` scene renders 96 and 6,144 vertices into a 128 × 128 floating-point framebuffer with GPU skinning.
Both paths use the production shader. `packed` also writes light and overlay into the vertices. `uniforms` defers those writes.
`mixed` toggles alpha every eighth update. `fallback` requests packed vertices at the same interval without switching shaders.
`replay` draws each update three times. `static` and `alpha` cover unchanged lighting and an alpha toggle on every update.
Each sample averages 17 updates. The report gives P50/P95 in microseconds at submission and after `glFinish`, including CPU work.
Readback is outside the timer. The harness checks pixel values, matching image hashes, upload counts and vertex bytes.

The `lights` benchmark times full-resolution point, area, volume and mixed lighting draws with `GL_TIME_ELAPSED`.
Uploads and readback run outside the timer. Each case records GPU P50/P95, the size of the tile data in bytes
(zero for direct iteration) and a SHA-256 of the last floating-point RGBA frame in
`modules/modelling/build/reports/renderHarness/bench/report.json`. Compare hashes on the same GPU and driver.

## Development Client

```sh
./gradlew :modules:modelling:runClient -PlatticeTestModel=mmd
./gradlew :modules:modelling:runClientHeadless \
  -PlatticeClientDirectory=/absolute/path/to/isolated-client \
  -PlatticeQuickPlayWorld=world-view-test
```

A Quick Play save must already exist under `saves/` in the isolated directory; use a dedicated test world or a copy.
`runClientHeadless` is still a full client: hidden by default on desktop platforms, EGL by default on Linux; for driver requirements see
[headless API](offline-rendering.md).

| Content | Reference |
| --- | --- |
| MMD/glTF models, native ragdoll | [model runtime entry points](modelling.md), [configuration/deployment](mmd-ragdoll.md) |
| Full GUI and pixel-by-pixel checks of the final output | [Frame Output](https://lib.kycraft.cn/en/docs/reference/README?type=cn.kycraft.lattice.rendering.output.mc.MinecraftFrameOutputs) |
| Cameras, shared timeline and windows | [Camera Animation](https://lib.kycraft.cn/en/docs/reference/README?type=cn.kycraft.lattice.rendering.output.camera.CameraAnimationPlayer), [multi-camera](https://lib.kycraft.cn/en/docs/reference/README) |
| Alpha/OIT submit order and debug buffers | [Alpha/OIT](https://lib.kycraft.cn/en/docs/reference/README) |
| World UI free cursor, text, scrolling, and dragging | [World UI Input](https://lib.kycraft.cn/en/docs/reference/README?type=cn.kycraft.lattice.rendering.models.mc.backend.ui.WorldUiInputRouter) |
| GraalJS shader generation, world pixels, and parameter editor | [Shader DSL](shader-dsl.md), `-PlatticeTestGraalShader=true`; check `debug/graal-shader/report.json` |
| Multi-layer sky and a single cloud | [Volumetric clouds](https://lib.kycraft.cn/en/docs/reference/README?type=cn.kycraft.lattice.rendering.cloud.SkyCloudSettings) |

## Recording The Verification Scope

A verification record should state the compile/JVM, native physics, standalone GL, real-client and platform/renderer combinations separately.
Reports, screenshots and logs record the run date, hardware, configuration, task and success marker; historical records keep their original dates, and old JFR samples, a successful build or standalone-scene GPU time must not be read as the current game FPS or as an all-platform compatibility conclusion.
