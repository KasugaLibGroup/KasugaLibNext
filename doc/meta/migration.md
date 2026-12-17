# 迁移指南

本页整理 `Lattice` 在数据驱动注册、模块化打包、渲染后端与物理/模型子系统演进过程中涉及的破坏性变更与对应迁移路径。

## 切换到 Lattice

本次直接切换，不提供旧模组 ID 的别名或存档转换。请重新构建下游模组、移除旧开发版 JAR，测试前备份已有存档。

- NeoForge 依赖 ID 改为 `lattice`，库资源使用 `lattice:`，Java 包改为 `cn.kycraft.lattice`。下游模组保留自己的命名空间。
- Gradle 插件 ID 改为 `builder.lattice.*`。复合构建将 `cn.kycraft.lattice:lattice` 替换为 `:modules:library`；整合包文件名为 `lattice-library-<version>-all.jar`。本地仓库目录无需改名。
- 库资源和数据迁到 `assets/lattice/` 与 `data/lattice/`，下游索引迁到 `data/<namespace>/lattice/data_driven/`。同步更新启动参数和 TestKit 的 `lattice.*` 属性。
- Blockbench [Model Components v1](../guides/mc-model-components.md) 的扩展字段同步切换为 `lattice`，嵌入 IK 位于 `lattice.ik`，求解器 ID 使用 `lattice:dls` 与 `lattice:caliko`，协议版本仍为 `1`；旧字段和旧求解器 ID 不再读取。插件编辑态字段使用 `lattice_bone`、`lattice_components`、`lattice_emitter`、`lattice_light`、`lattice_metadata`。
- 实时预览与编辑器插件同时切换到 `resourcepacks/lattice_live/`、`.lattice-sync.json` 和 `/lattice_models live`，不提供旧名称兼容。重新导出模型并更新开发资源包。

## 1. 数据驱动：从 v1 (`JsonTreeBuilder`) 迁移到 v2 (`DataDrivenBuildPipeline`)

早期单文件平铺布局与旧注册入口已被 v2 多来源严格管线取代（细节与逐条排查见 [排查与迁移](../explanation/data-driven/08-troubleshooting-migration.md) 与 [数据驱动注册专题](https://lib.kycraft.cn/docs/reference/README?type=cn.kycraft.lattice.registration.data_driven.TypeHandler)）：

| 变更点 | 旧写法（已废弃 / 兼容受限） | 现行写法（v2） |
| --- | --- | --- |
| 索引清单路径 | `data/<modid>/kasugalib/*.json`（旧目录当前不再读取） | `data/<namespace>/lattice/data_driven/<name>.json` |
| 清单顶层字段 | `"sources": [...]` | `"on_register": [...]`（注册期）与 `"on_reload": [...]`（reload 期），路径相对 `data/<namespace>/` 且互不重叠 |
| 重载文件发现 | 依赖单一路径清单或隐式扫描 | `state_machines/` 支持目录 glob 发现；`animation_clips/` 必须在 `"on_reload"` 显式列出 |
| 注册期宿主接入 | 默认单一来源 `JsonTreeBuilder` 自动扫描 | 通过 `DataDrivenRegistrationProviders.install(modId, ...)` 接管宿主，使用 `DataDrivenBuildPipeline`（推荐 `BuildOptions.STRICT`） |
| 内容身份标识 | 裸 `id` 或 `minecraft:id` 自动改写为宿主命名空间 | `STRICT` 模式下要求显式 `"namespace:path"`（裸 `id` 会触发 `INVALID_IDENTITY`，`minecraft:` 会按字面原版命名空间处理） |
| Handler 与工厂安装 | 依赖静态隐式加载 | 自定义/复用管线在首次 prepare 前显式调用 `JsonTreeBuilder.ensureHandlersRegistered()` 与 `FsmBlockEntityFactories.registerBuiltin()`；自定义 `TypeHandler` 声明 `STRICT_PREFLIGHT` 及唯一角色（`REGISTRY_CLAIMS` 或 `NON_REGISTRATION`） |
| 冲突防线 | 仅依赖注册时报错 | 构建前用 `RegistryClaimSnapshot.collect(hostRoot)` 收集代码侧保留 key；按 `BuildResult` / `BuildDiagnostic` 阻断发布 |

> 如果只需要单一内置 JAR、无多包覆盖且不需要严格 claim 预检，`JsonTreeBuilder` 兼容入口仍可保留，但新索引路径与 `on_register` / `on_reload` 字段同样适用。

## 2. 模块结构、打包与依赖配置变更

近期架构整理与构建更新引入了以下工程与类加载边界调整：

- **统一生成唯一的子项目 JAR 名称**（根 `build.gradle`）：
  - 所有子项目统一设置 `base { archivesName = "lattice-${project.name}" }`，移除了各子模块把 JAR 改名为 `lattice` 的配置，避免 ModDev 运行时 JPMS 模块层把多个同名 JAR 合并而导致 `NoClassDefFoundError`。
- **Maven 发布与版本前缀**（`gradle/publication-channel.gradle`）：
  - 主发布族采用 `cn.kycraft.lattice:lattice`（无 classifier 的 Shadow 聚合 JAR）、`cn.kycraft.lattice:inject`、`cn.kycraft.lattice:utils`、`cn.kycraft.lattice:resource-compiler`、`cn.kycraft.lattice:shader`，以及 `lattice.build:gradle-plugin` 与各插件 marker；generator 保持内部、不发布。
  - 发布版本由 `mod_version` 基础版本 + channel 后缀生成（`nightly`/`internal` 使用 12 位源码 SHA，如 `1.0.0-nightly-abcdef123456`；alpha/beta/rc 使用 `snapshot_serial`；release 为 `1.0.0-release`）。POM 的 `lattice.buildId` / `lattice.sourceSha` 记录稳定的源码标识，Run ID/Attempt 保留在 CI 回执中。
  - 发布目标为 `https://maven.kycraft.cn/maven/{nightly,snapshots,releases,internal}/`，由 `latticeMaven*Url` 与同名凭据属性配置；各模块内旧的本地 `file://.../repo` 目标已移除。新增 `publishLatticeToMavenLocal` / `publishLatticeChannel` 任务，可用 `-PlatticeLibraryArtifact` 发布已合并原生库的最终 JAR。
- **CI 发布与验证流水线**（`.github/workflows/reuse-*.yml`、`.github/ci/pipeline.py`）：
  - `build.yml` 调用可复用的发行流水线，`build-nightly-lattice.yml` 负责 nightly 计划与手动触发；流水线包含 JVM 构建、三平台 Box3D 原生构建、独立合并、独立 Maven 消费者、JNI 矩阵、客户端启动矩阵、公开仓库回读校验与 Reposilite 发布。
  - 三平台原生库与 JNI 验证证据支持精确键缓存：ubuntu 预检查计算指纹、恢复命中缓存并上传正常命名的原生/证据制品，只有未命中平台进入对应系统的动态矩阵；仅可信的 `nightly`/`internal` 运行复用缓存，`release` 强制新鲜构建与验证，证据复用有 30 天 TTL。
- **单包所有者约束（`lattice-library` 与 `lattice-utils`）**：
  - `modules/library` 的 `shadowJar`（`-all`）内嵌了 `modules/utils` 与重定位后的 `cn.kycraft.lattice.vendors.*`（Micronaut / Jakarta / `inject`）。
  - 外部模组同时依赖 `cn.kycraft.lattice:lattice`（`Bundling.SHADOWED`）与 `cn.kycraft.lattice:inject` 时，需要在 `runtimeClasspath*` / `additionalRuntimeClasspath` 中排除独立的 `cn.kycraft.lattice:utils`，否则 FML 启动阶段会因 `cn.kycraft.lattice.utils` 双重导出抛出 `ResolutionException`（参考 [使用方](users.md)）。
- **Iris 兼容层隔离到 `:modules:iris-compat`（提交 `c39864f4`）**：
  - 原先位于 `modules/modelling` 内的 Iris/Sodium Mixin（`WorldViewIris*`）、`IrisVertexBuffer`、`CameraIrisSession` 等已移入 `modules/iris-compat`（`lattice_iris.mixins.json`、`IrisCameraMixinPlugin`、`IrisRenderingIntegration`）；旧 `IrisConstants` 已在 `c39864f4` 中删除，并由 `IrisModelFormats`、`IrisRenderingIntegration` 与 `IrisWorldFramebuffer` 接管隔离适配。
  - `modelling` 核心仅保留 `IrisIntegration` 接口与 `CompatCapability` 探测桥接；发布 JAR 会打包 `iris-compat` 编译产物并继续排除 `libs:iris` / `libs:sodium`。
- **历史建模 UI 移出默认构建（提交 `293ac7b5`）**：
  - 原 `modules/modelling/old` 已整体迁移至 `:modules:old`，默认 `settings.gradle` 不再包含它；仅浏览历史原型源码时可通过 `-PlatticeIncludeOld=true` 临时挂入 Gradle。
- **全局 Lombok 启用（提交 `050cf87d`）**：
  - 根 `build.gradle` 为所有 Java 子项目统一注入 `org.projectlombok:lombok:1.18.42`，子模块无需各自重复声明。
- **渲染内核与 OpenGL 后端拆分**（[渲染后端接入参考](https://lib.kycraft.cn/docs/reference/README)）：
  - 图形 API 无关的 UML 模型结构、调度、`UploadRing` 与 `FrameOutputRouter` 位于 `modules/render-core`；OpenGL 实现（`GpuUploadRing`、`MacTboUploadDevice`、`FrameTexture`、`FramePreviewWindow`）位于 `modules/render-opengl`。接入新图形后端只依赖 `render-core`。

## 3. 模型、物理与坐标系统迁移

- **物理与 IK 统一入口**（[PMX 与 glTF 布娃娃配置](../guides/mmd-ragdoll.md)）：
  - 物理刚体和姿态约束仍在 `Skeleton.getDynamics()` 下；IK 链与菱形闭环挂载到 `Skeleton.getIkRig()`，由每实例的 `IkRuntime` 执行。
  - Box3D C17（`lattice_box3d`）替代旧的物理/流体实验路径成为唯一求解器：旧自研流体浮力模型已移除；`simulation.solver_iterations`、`max_angular_speed`、`limit_stiffness`、`sleeping.delay_seconds` 在 JSON 中仅保留读取兼容，不再生效；建议从旧欧拉盒限位 `rotation_min_degrees` / `rotation_max_degrees` 迁移至 `max_swing_degrees` + `min_twist_degrees` / `max_twist_degrees`。
- **大坐标浮动原点**：
  - 启用布娃娃或远距离场景显示时，不要把大世界坐标直接塞进单精度 `Transform` / `Matrix4f`；改用带 double `Vector3d worldOrigin` 的 `MinecraftRagdollDeployments.Request`、`*World(...)` 物理交互接口以及 `SceneModels.Entry.position(Vec3)`（[世界显示](../guides/world-display.md)）。
- **Proxy 方块与 Blockbench loader 边界**（[Modelling 模块](../guides/modelling.md)）：
  - 简单动画模型方块优先复用通用数据驱动工厂 `proxy_model` / `proxy_model_be` 与 `ProxyComposition` / `ScopedPlaybackCommandApplier`，减少手写方块与方块实体样板代码。
  - Blockbench `.bbmodel` 像素 UV 归一化与 Z→Y→X 内旋欧拉角逻辑限定在 `KsgBbModelLoader` 内部；切勿把像素 UV 归一化或 Bedrock 符号取反写进共享 `FlatModelData` 或其他格式路径。

## 4. 统一资源平台与 VFS 迁移

- 新增或重构跨注册、资源包与脚本的资产读取时，优先通过 `ResourceSystem`、`ResourceSources`、`ResourceSnapshot` 与 `VirtualFileSystem`（`VfsPath`、`MountTableVfs`、`VfsPackResourcesBridge`）传递不可变快照，避免直接读取零散文件路径而造成注册期与运行时包栈不一致（见 [统一资源平台](https://lib.kycraft.cn/docs/reference/README?type=cn.kycraft.lattice.core.resource.ResourceSystem) 与 [VFS 参考](https://lib.kycraft.cn/docs/reference/README?type=cn.kycraft.lattice.core.vfs.VirtualFileSystem)）。
- 对接资源生命周期事件时，使用 `ResourceEvent.HOST_BOOTSTRAP`（序列化名 `host_bootstrap`），注意旧版部分资料中曾误写为 `bootstrap`。
