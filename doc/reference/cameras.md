# Player / Free / Fixed Camera

通用数据位于 `cn.kycraft.lattice.rendering.output.camera`，Minecraft 接入位于
`cn.kycraft.lattice.rendering.output.mc`。原理见 [多机位与输出](../explanation/offline-rendering-and-multi-cam.md)。
所有创建、控制和关闭操作在渲染线程执行。

## 类型与创建

| `CameraType` | 姿态与配置来源 | 控制方式 |
| --- | --- | --- |
| `PLAYER` | 原生玩家摄像机、第一/第三人称、当前 FOV/roll、资源和着色器 | 原生玩家控制；句柄管理输出生命周期 |
| `FREE` | 独立世界位置、旋转、FOV、尺寸和 `CameraRenderSettings` | 直接控制、供应器或动画轨道 |
| `FIXED` | 目标插值位置/朝向与偏移；独立投影和 `CameraRenderSettings` | 跟随目标、偏移、朝向模式和投影控制 |

`FIXED` 表示绑定目标的跟随相机。静止机位可用固定姿态的 `FREE`。
`type()` 与 `CameraState` 的 `READY / PAUSED / FAILED / CLOSED` 生命周期独立。

```java
CameraHandle player = MinecraftCameras.createPlayer(frame -> consume(frame));
CameraHandle free = MinecraftCameras.createFree("example:free",
        new WorldCameraView(0, 80, 0, 90, 20, 0, 60, 1280, 720),
        CameraRenderSettings.defaults(), frame -> consume(frame));
CameraHandle fixed = MinecraftCameras.createFixed("example:follow", entity,
        new CameraProjection(60, 1280, 720),
        CameraRenderSettings.defaults(), frame -> consume(frame));
```

`createFree` 接受 `WorldCameraView` 或 `Supplier<WorldCameraView>`，各有省略 settings 的默认重载。
原有 `MinecraftCameras.create(...)` 保留为 Free Camera 的兼容入口。

`createFixed` 的签名如下，均返回 `CameraHandle`：

```java
createFixed(String viewId, Entity entity, CameraProjection projection,
            CameraRenderSettings settings, Consumer<OutputFrame<FrameTexture>> consumer)
createFixed(String viewId, Supplier<? extends Entity> entity, CameraProjection projection,
            CameraRenderSettings settings, Consumer<OutputFrame<FrameTexture>> consumer)
createFixed(String viewId, CameraTarget target, CameraProjection projection,
            CameraRenderSettings settings, Consumer<OutputFrame<FrameTexture>> consumer)
createFixed(String viewId, CameraTarget target, CameraProjection projection,
            CameraFollowSettings follow, CameraRenderSettings settings,
            Consumer<OutputFrame<FrameTexture>> consumer)
```

Free/Fixed 的 view ID 必须非空、唯一，且不能为 `minecraft:main`。Player 使用 `minecraft:main`，
只允许一个拥有生命周期的 Player 句柄；多个消费者通过
[`MinecraftFrameOutputs.open(MIRROR, ...)`](frame-output.md) 共享主画面。
Player 输出包含原生世界、手部、后处理、HUD/GUI，不额外渲染世界。暂停/关闭仅取消这个句柄的订阅，
玩家主窗口和其他主画面消费者继续运行。Free/Fixed 输出世界画面。

## 跟随数据与实体接入

```java
CameraTarget target = MinecraftCameraTargets.entity(() -> Minecraft.getInstance().player);
fixed.follow(target); // 切换目标，保留投影和偏移
fixed.updateFollowSettings(new CameraFollowSettings(
        0, 2, 4,       // 世界坐标偏移，不随实体朝向旋转
        0, 10, 0,      // yaw / pitch / roll，单位为度
        true));        // 跟随朝向，角度字段作为附加偏移
fixed.setVerticalFov(55);
fixed.zoom(2);
fixed.setProjection(new CameraProjection(50, 1920, 1080));
```

`CameraTarget` 是通用函数接口 `CameraTarget.Pose sample(float partialTick)`；
`Pose(double x, double y, double z, float yaw, float pitch, float roll)` 不含 Entity 或模型格式类型。
自定义宿主可以绑定任意对象。Minecraft adapter 默认使用实体插值后的眼睛位置和视线朝向。
传入实体对象会持续绑定该对象；传入 supplier 可以在 respawn/维度切换后取得新对象。

默认 `CameraFollowSettings.defaults()` 所有偏移为 0，`followRotation=true`。
设为 `false` 时仍跟随位置，yaw/pitch/roll 作为世界中的绝对朝向。
FOV、zoom、projection 和渲染配置更新均保留目标绑定。此接口没有自动避墙或碰撞推离逻辑。

目标返回 null 表示暂时不可用。实体为 null、已移除或不属于当前源世界时，Minecraft adapter
跳过该视图、暂停其区块订阅并保留句柄和输出，目标可用后自动恢复。
等待期间 `CameraState` 仍为 `READY`，该视图帧号不增加；`pose()` 抛出 `IllegalStateException`，
不会使句柄失败。首次目标出现前也能设置 FOV/投影。目标抛出的运行时异常则使相机失败并释放资源。

`followTarget()` 返回 `Optional<CameraTarget>`；`followSettings()` 返回当前不可变配置。
对 Player/Free 调用跟随写入或 `followSettings()` 抛出 `UnsupportedOperationException`。
Fixed 不接受 `updatePose / moveTo / moveBy / rotateTo / rotateBy / animation()`；通过跟随配置控制它。

## Free 控制与渲染配置

Free 位置、旋转和动画接口见 [摄像机动画](camera-animation.md)。Player 不接受独立姿态、投影、
跟随、动画和渲染配置写入，对应操作抛出 `UnsupportedOperationException`。

```java
free.setProjection(new CameraProjection(65, 1280, 720));
CameraRenderSettings settings = free.renderSettings().orElseThrow();
free.updateRenderSettings(new CameraRenderSettings(12,
        CameraRenderSettings.Quality.FANCY,
        CameraRenderSettings.Shader.pack(shaderPack)));
```

`renderSettings()` 对 Player 返回 empty，对 Minecraft Free/Fixed 返回当前配置。
`updateRenderSettings` 在下一次目标可用的渲染帧重建该机位的 renderer/assets/Iris session，保留
pose/follow、动画、view ID 和输出订阅。当前帧和回调继续使用原 session 配置，回调中可安全请求更新。
相同配置不重建；渲染暂停时延迟生效。shader pack 需要 Iris，初始化失败遵循相机失败/释放契约。
字段与资源包规则见 [多机位配置](multi-camera-output.md)。

`CameraProjection` 要求垂直 FOV 在 `(0, 180)` 度内，宽高为正整数，提供 `from(view)`、
`withVerticalFov`、`zoom` 和 `apply(view)`。Free 修改投影会停止自身动画；更新渲染配置不会停止动画。
窗口拥有的 Free Camera 以实际 framebuffer/DPI 尺寸为准。

`WorldCameraView.forward(Vector3f out)`、`inverseView(Matrix4f out)` 和
`projection(float near, float far, Matrix4f out)` 将姿态转换为统一的方向、camera-to-world 和
OpenGL 透视矩阵，写入并返回传入对象。方向沿 Minecraft yaw/pitch 约定；逆视图包含 roll，
投影使用该视图的 FOV 与宽高比，要求有限的 `0 < near < far`。
自定义局部场景应先在同一局部参照系构造 view，避免直接把远世界坐标转为 float。
[Nebula demo](../guides/nebula-demo.md) 用同一组矩阵驱动 OBJ 光栅化与体积射线。

### 控制机位帧率和输出

Free 和 Fixed 默认在每个主帧渲染一次。预览或监控画面可以单独限帧。

```java
CameraRenderSettings current = free.renderSettings().orElseThrow();
free.updateRenderSettings(current.withFrameRate(30));
```

只修改帧率会保留地形、资源和 Iris 会话。机位按注册顺序错开渲染，卡顿后跳过错过的帧。
设为 `0` 恢复逐帧输出。逐帧离线导出时保持 `0`，限帧依据实际经过的时间。

`free.setOutputEnabled(false)` 暂停该机位的主订阅。动画时钟和同一视图的其他订阅仍然运行。
单独的 `FrameOutputRouter.Registration` 可以调用 `setReceiving(false)`，窗口最小化时也会暂停接收。
最后一个订阅暂停后，独立世界视图停止渲染。传入 `true` 恢复接收。

用 `-PlatticeTestCameraPerformance=true` 运行相机测试，加入 `-PlatticeTestCameraFps=30` 可以对照限帧效果。
测试依次启用 0、1、2、4、0 路 1280×720 相机，每阶段预热 8 秒、记录 12 秒。结果保存在 `debug/camera-performance`。

## 渲染过滤

自由相机和跟随相机各自拥有一份 `CameraRenderFilter`。方块规则接收整数世界坐标和
`BlockState`，实体规则接收插值后的世界坐标和实体，粒子规则接收粒子在世界中的位置。
规则返回 `true` 时保留该对象。粒子规则涵盖 Minecraft 粒子、Lattice 模型发射器、
实例化粒子和公告板效果。

```java
CameraRenderFilter filter = CameraRenderFilter.GOD_VIEW
        .withBlocks((x, y, z, state) -> y >= 60 && y < 100)
        .withEntities((x, y, z, entity) -> entity.getType() == EntityType.VILLAGER)
        .withParticles((x, y, z) -> y >= 60 && y < 100);
MinecraftCameras.setRenderFilter(free, filter);
MinecraftCameras.setRenderFilter(free, CameraRenderFilter.ALL);
```

`GOD_VIEW` 隐藏 `#minecraft:leaves` 中 `persistent=false` 且 `distance<7` 的树叶。
预设从紧邻 `distance=1` 自然树叶的原木出发，沿同种原木的相邻和斜邻方块做广度优先搜索，
因此能识别跨区块的树干与分枝。它保留手工放置的树叶和未连接树冠的原木。与树干直接相接的同种
建筑原木也可能被归入同一棵树，因为原木方块状态没有来源信息。

每帧使用渲染前最后设置的规则。用 `withBlockBounds(AABB)` 移动方块范围时，
只重建进出范围的方块所影响的区段及相关邻区。改变方块匹配条件或切换 `GOD_VIEW` 会重建相机地形网格。
改变实体或粒子规则无需重建地形。筛掉的方块和流体在邻面计算时按空气处理。
区块工作线程也会调用方块规则，应使用线程安全的不可变条件。`PLAYER` 句柄订阅共享的原生画面。
脚本入口见 [游戏脚本 API](game-scripting.md)。

## God View 点击与拾取

对 Free / Fixed 相机，在渲染线程上从输出回调或鼠标事件调用。坐标以实际显示图像左上角为原点，
Y 轴向下；指针和宽高使用相同单位，扣除黑边。事件在客户端的 `NeoForge.EVENT_BUS` 上发布：

```java
MinecraftCameras.setEntityPickRule(camera, (entity, distance) ->
        entity instanceof Player ? Math.min(.45, distance * .01) : 0);

// Forward once per mouse press in an embedded image:
MinecraftCameras.click(camera, mouseX - imageLeft, mouseY - imageTop,
        imageWidth, imageHeight, button);

// In a client game-bus subscriber:
@SubscribeEvent
public static void onGodViewClick(GodViewClickEvent event) {
    var pick = event.result();
    if (!pick.isHit()) return;
    HitResult nativeHit = pick.hitResult();
    Vec3 point = pick.location();
    BlockPos cell = pick.blockPos();
    Vec3 from = pick.rayStart(), to = pick.rayEnd();
    Vec3 offset = pick.playerCameraOffset();
    pick.blockHolder().ifPresent(h -> System.out.println(h.value()));
    pick.entityHolder().ifPresent(h -> System.out.println(h.value().getId()));
}
```

- `click(camera, x, y, width, height, button)` 返回 `Optional<GodViewClickEvent>`。有效射线只发一次事件，
  包括没有命中的射线；画外、未出帧、已暂停或关闭时返回空，不发事件。`event.camera()` 给出来源，
  `event.button()` 是 GLFW 按键编号。不会覆盖 `Minecraft.hitResult` 或发送挖掘、交互请求。
- 只查询不发事件用 `MinecraftCameras.pick(camera, x, y, width, height)`，返回
  `Optional<GodViewPickResult>`；只查方块用 `pickBlock`，返回原版 `BlockHitResult`（含 MISS）。
- 独立窗口由 `MinecraftFrameWindows.createCamera(...)` 创建。对它调用 `window.enableGodViewPicking()`
  即可接收各按键的按下事件，无需再转发。按下时判定，下次帧开始时派发；方块点击轮廓缓存并短暂显示。
  空闲帧不做射线、实体查询或判定盒计算。调用 `disableGodViewPicking()` 或关闭窗口会释放回调。
  已有 GLFW 鼠标回调的窗口请直接转发，或调用 `window.pickUnderCursor()` 静默查询。
- `location()` 与射线两端为世界坐标，`playerCameraOffset()` = 命中点 − **玩家主相机**位置。
  `blockPos()` 在方块命中时是被击中的格子，而非相邻格；实体和 MISS 取所在格，MISS 的位置是射线末端。
  `holder()` 为可选命中对象；方块有注册表 `Holder<Block>`，实体有对应相机中该实例的
  `Holder<Entity>` 和 `entityTypeHolder()` 注册表类型，MISS 为空。

拾取使用本次渲染的矩阵、相机私有世界和已合并的树木、方块及实体过滤。射线从近裁剪面到远裁剪面，
最多 2048 格；方块走原版 OUTLINE，不选流体。默认 `CameraEntityPickRule.EXACT` 不扩大实体；
可传 `CameraEntityPickRule.fixed(.25)` 或按实体、从射线起点到插值位置的距离返回每面扩大量（格）。
动态值非法时不扩大，最大 4 格。只对空间索引候选做计算，不修改物理碰撞盒。直接命中优先于容错，
同类取最近，前方可见方块阻挡实体。索引按当前位置查找，预留 2 格插值余量；高速移动或传送可能漏选。
这是几何拾取，不是 GPU 像素查询；缺失区块、异步网格重建和着色器形变可能与画面有差异。

## 宿主扩展与生命周期

纯 Java 宿主使用 `CameraSource.Player(ViewProvider)`、`CameraSource.Free(Supplier<WorldCameraView>)`
或 `CameraSource.Fixed(CameraTarget, CameraProjection, CameraFollowSettings)` 创建通用数据，交给
`OwnedCamera(String viewId, CameraSource source, Producer producer, Output output, Runnable checkThread, Runnable onClosed)`。
原有接受姿态 supplier 的构造器仍创建 Free Camera。
Player `ViewProvider.sample(float partialTick)` 提供原生摄像机快照；实际输出 producer 由宿主实现。

`sampleAvailablePose(partialTick)` 返回 Optional，供宿主在固定目标不可用时跳过渲染；
`samplePose(partialTick)` 要求本帧有姿态。只对 Free 推进动画 tick，目标采样不推进模拟时间。
`Producer.renderSettings/updateRenderSettings` 是宿主配置扩展点。暂停、故障、关闭与资源所有权
遵循 [多机位生命周期](multi-camera-output.md)。

## 验证入口

```sh
./gradlew :modules:modelling:modelUnitTest
./gradlew :modules:modelling:runClientHeadless -PlatticeClientDirectory=/absolute/path/to/isolated-client -PlatticeQuickPlayWorld=camera-types -PlatticeTestCameraTypes=true
```

在隔离目录预备测试世界副本。客户端成功标识为 `CAMERA_TYPES_SMOKE_PASS`，报告在
`debug/camera-types.json`，覆盖原生主输出共享和暂停、Free 投影、实体插值、目标恢复、
回调修改配置后的 session 重建、实际世界纹理和 GL 错误检查。JVM 测试覆盖类型控制边界、
double 精度、偏移/朝向、投影保留目标以及失败释放。
