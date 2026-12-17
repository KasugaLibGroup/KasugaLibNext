# 构建与验证入口

从仓库根目录执行。以下列出已有任务和证据用途，不表示本次文档整理重新运行了客户端或 GPU 验收。
主题专用的模型选择、配置和输出路径见相应 API reference。

## Create 可选加载回归

```bash
./gradlew :modules:create:createCompatTest
```

独立 JVM 检查缺 Create 的 Mixin 跳过、曲线 API 选择及自动事件订阅的方法类型隔离，不启动完整 FML 测试环境；`renderingReleaseCheck` 已包含该任务。它不能替代游戏启动或世界内行为验收。当前 macOS ARM64 已分别在无 Create/无 Iris 及有 Create/无 Iris 实例中验证到纹理加载后持续运行；其他组合与平台仍单独记录。

## JVM 与发布检查

```sh
./gradlew :modules:modelling:modelUnitTest
./gradlew :modules:formula:test
./gradlew :modules:shader-graal:check :modules:shader-graal:assemble :modules:shader:test
./gradlew renderingReleaseCheck
```

`modelUnitTest` 使用普通 JVM/JUnit 运行 modelling 测试，避开 NeoForge dedicated-server launcher。
配置了本平台 CMake 时包含 Box3D 原生测试；没有原生构建能力时会排除相应标签。
本地 PMX/glTF 资产测试还依赖本机 fixture，可选资产缺失时的 skipped 不能算作真实资产验证。

`shader-graal:check` 在 Java 21 普通 JVM 中使用真实 GraalJS，比较脚本与 Java 构造的 IR、GLSL、JSON 和参数 schema，并检查错误、访问限制、语句预算及上下文独立性；无需启动 Minecraft。

`renderingReleaseCheck` 包含 Gradle 插件测试、shader 测试/assemble、shader-graal check/assemble、render-core/render-opengl assemble、
modelling JVM 测试、contentTesting 编译及 jar/source/javadoc 产物，以及 library assemble。
该任务不等于运行真实 Minecraft 世界或执行全部独立 GL 回归。

## 动画逻辑基准

```sh
./gradlew :modules:modelling:modelBench '-PlatticeBenchmark=.*(ClipTick|StateMachine|ModelPoseTarget)Benchmark.*'
```

`ClipTickBenchmark` 使用同一段 64 骨骼循环动画，分别测量纯逻辑更新、直接输出姿态和求值器输出。
`ModelPoseTargetBenchmark` 测量单次渲染采样和写入的耗时分布及分配量，覆盖空姿态、单骨骼、双骨骼，以及清空、保持、插值和骨骼集合切换的混合负载。输入已预先生成，计时不含动画求值或绘制。
`StateMachineBenchmark` 比较 0 个与 32 个持久参数下的逐 tick 更新和事件处理。
耗时和每次操作的分配量见 `modules/modelling/build/reports/jmh/results.json`。

## ByteBuffer 与上传前的准备工作

```sh
./gradlew :modules:modelling:modelBench '-PlatticeBenchmark=.*(ByteBuffer|ParticleBuffer)Benchmark.*|.*FlatModelBenchmark\.(packedLight|lightAndAlpha|deferredLight|uniformLight)$'
./gradlew :modules:modelling:modelBench '-PlatticeBenchmark=.*NativeAllocationBenchmark.*'
```

`ByteBufferBenchmark` 固定底层内存，比较临时视图、保留切片、按位置复制和浮点数组批量写入。
复制和骨骼合批按单条记录计时，浮点写入按整个数组计时。每轮试验结束时检查输出内容。
`ParticleBufferBenchmark` 按整组粒子计时，分别覆盖打包、复制、深度排序、重排、可见性遍历和含排序的整组提交准备。
`sortedInput` 使用按相机距离排好序的数据，测量检查顺序和直接复用输入的成本。
`FlatModelBenchmark` 在 6,144 个顶点上比较只改光照、同时切换 alpha 读取、实例化和使用 uniform 的直接绘制。

`NativeAllocationBenchmark` 将申请释放与完整写入分开，直接内存上限设为 128 MiB，Java 堆固定为 256 MiB。
`gc.alloc.rate.norm` 只统计 Java 堆分配。以上测试都在 OpenGL 提交前结束，每次运行会覆盖 `modules/modelling/build/reports/jmh/results.json`。
本机有 Box3D 原生库时，还可以用 `'-PlatticeBenchmark=.*ContactQueryBenchmark.*'` 单独测接触查询。

## 独立 OpenGL harness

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

这些任务启动独立 OpenGL 上下文。shader、上传、framebuffer、GPU 读回与时间查询在当前平台执行，
不自动证明 Minecraft、Sodium/Iris 或其他平台的相同结果。云场场景选择见 [体积云 API](https://lib.kycraft.cn/docs/reference/README?type=cn.kycraft.lattice.rendering.cloud.SkyCloudSettings)。

`model-lighting` 使用 GPU 蒙皮，在 128 × 128 浮点帧缓冲区中绘制 96 和 6,144 个顶点。
两组使用同一生产 shader。`packed` 额外把光照和覆盖层写入顶点，`uniforms` 延后这些写入。
`mixed` 每八次更新切换一次 alpha，`fallback` 以同样的间隔要求补齐顶点数据，保持 shader 不变。
`replay` 每次更新绘制三次。`static` 保持光照不变，`alpha` 每次更新都切换 alpha。
每个样本取 17 次更新的平均耗时。报告给出完成提交和等待 `glFinish` 后的 P50/P95，单位为微秒，两者都包含 CPU 耗时。
读回在计时区间外。测试校验像素值、两组画面哈希、顶点上传次数和字节数。

`lights` 用 `GL_TIME_ELAPSED` 测量全分辨率点光源、面光源、体积光和混合光照的绘制耗时。
上传和读回放在计时区间外。`modules/modelling/build/reports/renderHarness/bench/report.json`
按场景记录 GPU P50/P95、分块数据字节数（直接遍历为 0）以及最后一帧浮点 RGBA 的 SHA-256。
请在同一 GPU 和驱动上比较哈希值。

## 开发客户端

```sh
./gradlew :modules:modelling:runClient -PlatticeTestModel=mmd
./gradlew :modules:modelling:runClientHeadless \
  -PlatticeClientDirectory=/absolute/path/to/isolated-client \
  -PlatticeQuickPlayWorld=world-view-test
```

Quick Play 的存档需预先存在于隔离目录 `saves/` 下，使用专用测试世界或副本。
`runClientHeadless` 仍是完整客户端：桌面平台默认 hidden，Linux 默认 EGL；驱动要求见
[headless API](offline-rendering.md)。

| 内容 | 参考 |
| --- | --- |
| MMD/glTF 模型、原生布娃娃 | [模型运行入口](modelling.md)、[配置/部署](mmd-ragdoll.md) |
| 完整 GUI 与最终输出逐像素检查 | [Frame Output](https://lib.kycraft.cn/docs/reference/README?type=cn.kycraft.lattice.rendering.output.mc.MinecraftFrameOutputs) |
| 摄像机、共享时间轴与窗口 | [Camera Animation](https://lib.kycraft.cn/docs/reference/README?type=cn.kycraft.lattice.rendering.output.camera.CameraAnimationPlayer)、[多机位](https://lib.kycraft.cn/docs/reference/README) |
| Alpha/OIT 提交顺序与调试缓冲 | [Alpha/OIT](https://lib.kycraft.cn/docs/reference/README) |
| 世界 UI 自由光标、文本、滚轮和拖拽 | [World UI Input](https://lib.kycraft.cn/docs/reference/README?type=cn.kycraft.lattice.rendering.models.mc.backend.ui.WorldUiInputRouter) |
| GraalJS shader 生成、真实世界像素与参数面板 | [Shader DSL](shader-dsl.md)，`-PlatticeTestGraalShader=true`；检查 `debug/graal-shader/report.json` |
| 多层天空与单云 | [体积云](https://lib.kycraft.cn/docs/reference/README?type=cn.kycraft.lattice.rendering.cloud.SkyCloudSettings) |

## 记录验证范围

验证记录应分别说明编译/JVM、原生物理、独立 GL、真实客户端和平台/renderer 组合。
报告、截图和日志记录运行日期、硬件、配置、任务与成功标识；历史记录保留原日期，
不能把旧 JFR 采样、构建成功或独立场景 GPU 时间解释成当前游戏 FPS 或全平台兼容结论。
