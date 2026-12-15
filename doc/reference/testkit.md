# Testkit 游戏内测试 API

`modules/testkit` 在真实 Minecraft 进程里执行自动化测试：测试类由注解声明，测试体在游戏 tick 之外编排，
世界与玩家操作经线程桥投递到客户端或集成服务器 tick，结果写成严格 JSON 报告。
单实例模式是一个客户端加它的集成服务器（`HEADLESS_CLIENT` / `WINDOWED_CLIENT`）；
多人模式是一个 dedicated server 加固定数量的独立客户端进程，每个进程只驱动自己的参与者。

包名：`cn.kycraft.lattice.testkit`（公开测试 API）、`cn.kycraft.lattice.testkit.report`（报告模型）、
`cn.kycraft.lattice.testkit.processor`（编译期清单）。报告字段是闭集，多写、少写或未知枚举值都会被拒绝。

## 运行入口

Gradle 插件 `builder.lattice.testkit` 注册 `runInGameTests`（group `verification`）并声明 `inGameTest` source set。
测试清单由注解处理器生成，因此消费者必须把 `testkitProcessor` 配置接到 `inGameTestAnnotationProcessor`：

```groovy
plugins {
    id 'builder.lattice.testkit'
}

dependencies {
    inGameTestAnnotationProcessor project(path: ':modules:testkit', configuration: 'testkitProcessor')
}
```

选择属性：

| 属性 | 取值 | 作用 |
| --- | --- | --- |
| `-PtestId` | `@LatticeTest.id` / `@LatticeMultiplayerTest.id` | 按稳定 id 选中测试 |
| `-PtestClass` | 二进制类名 | 按测试类选中 |
| `-PtestTag` | tag 字符串 | 选中包含该 tag 的测试 |
| `-Pbackend` | `headless_client`、`windowed_client`、`gametest`、`all` | 单实例后端选择 |
| `-Ptopology` | 目前只有 `dedicated` | 切换到多人拓扑 |
| `-Pclients` | 正整数 | 多人客户端数量，必须与声明一致 |
| `-PclientMode` | `headless_client`、`windowed_client` | 多人客户端模式，缺省 `headless_client` |

`-PtestId`、`-PtestClass`、`-PtestTag` 必须恰好给一个，零个或多个都在预检阶段被拒绝。
`-Pbackend` 缺省时选测试声明列表的第一项；`all` 展开为全部声明后端；显式后端必须被该测试声明，否则预检拒绝。
无法识别的 `-Pbackend` 值会被当作「未指定」，不会报错。`gametest` 可以出现在声明和选择里，但当前 MVP 不可运行：
预检固定拒绝，启动任务本身也会抛出 `GAMETEST is unavailable in the MVP`。
`-Pbackend` 与 `-Ptopology` 互斥，多人模式下同时给出会得到 `BACKEND_AND_TOPOLOGY_MUTUALLY_EXCLUSIVE`。

## 注解

### `@LatticeTest`

```java
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.TYPE)
public @interface LatticeTest {
    String id();
    ExecutionEnvironment[] backends();
    TestCapability[] requires();
    String[] tags() default {};
    String fixtureId() default "";
}
```

| 字段 | 默认值 | 语义与约束 |
| --- | --- | --- |
| `id` | 无 | 稳定测试标识，全局唯一；空白或重复都编译失败 |
| `backends` | 无 | 有序后端列表，不能为空、不能重复；第一个是 `-Pbackend` 缺省时的选择 |
| `requires` | 无 | 必须显式书写（省略会编译失败）；可以是空数组表示不需要能力；取值来自 `TestCapability`，不能重复 |
| `tags` | `{}` | 可选选择标签，不能包含空白字符串 |
| `fixtureId` | `""` | 可选预加载 fixture 标识；空串表示不使用 fixture，非空时不能是空白 |

`ExecutionEnvironment` 取值为 `HEADLESS_CLIENT`、`WINDOWED_CLIENT`、`GAMETEST`；
`TestCapability` 取值为 `WORLD_TICK`、`SERVER_INTERACTION`、`PLAYER_STATE`、`PLAYER_MOVEMENT`、
`SAVE_LOADING`、`SERVER_READ`、`CLIENT_RENDERING`、`CLIENT_INPUT`。

被注解的类必须是 `public`、非抽象、无类型参数、直接或间接继承 `LatticeTestCase`，并具有可访问的无参构造；
嵌套类还必须是 `static`，外层类必须是 `public`。处理器把这些约束和全部字段写进
`META-INF/lattice/test-manifest-v1.json`，运行时再与注解逐字段比对，不一致报
`TEST_MANIFEST_ANNOTATION_MISMATCH`。

```java
@LatticeTest(
        id = "example-shovel-on-grass",
        backends = {ExecutionEnvironment.HEADLESS_CLIENT, ExecutionEnvironment.WINDOWED_CLIENT},
        requires = {TestCapability.WORLD_TICK, TestCapability.SERVER_READ,
                TestCapability.SERVER_INTERACTION, TestCapability.PLAYER_STATE,
                TestCapability.CLIENT_INPUT, TestCapability.CLIENT_RENDERING},
        tags = {"example", "block-interaction"},
        fixtureId = "vanilla-flat-v1")
public final class ExampleShovelOnGrassTest extends LatticeTestCase { /* ... */ }
```

### `@RequiresCapability`

```java
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.METHOD)
public @interface RequiresCapability {
    TestCapability[] value();
}
```

标注门面方法的声明式能力前置条件，写法和 `@LatticeTest.requires` 一样接受一个或多个 `TestCapability`。
它是元数据，运行时不通过反射读取；真正的检查在单实例门面方法体内调用
`context.capabilityGuard().require(...)`（多人门面改用 `ParticipantContext.require`，见下文），
两者必须保持同步。缺失能力时抛 `TestFailure`，代码为 `CAPABILITY_NOT_AVAILABLE`，
消息里分别给出 `missingDeclared` 与 `missingBackend`。

## 生命周期与步骤

### `LatticeTestCase`

```java
public abstract class LatticeTestCase {
    protected void prepare(TestContext context) throws Exception {}
    protected abstract void execute(TestContext context) throws Exception;
    protected void cleanup(TestContext context) throws Exception {}
    protected final TestWorld world();
    protected final TestPlayer player();
    protected final TestInput input();
    protected final void assertTrue(String step, boolean condition);
    protected final void assertEquals(String step, Object expected, Object actual);
    protected final <T> T step(String id, int timeoutTicks, TestAction<T> action) throws Exception;
    @RequiresCapability(TestCapability.CLIENT_RENDERING)
    protected final EvidenceRef capture(String stepName);
}
```

执行顺序固定为 `prepare` → `execute` → `cleanup`。一个测试实例只绑定一次，重复绑定抛
`IllegalStateException: A test instance can only run once`；`unbind` 后关闭 `TestContext`，
再访问任何门面都会抛 `IllegalStateException: TestContext is closed`。

失败阶段按抛出处记录：`prepare` 中抛错记 `PREPARE`，`execute` 中记 `EXECUTE`，步骤内记 `STEP`，
清理中记 `CLEANUP`。`cleanup` 有独立的 5000 ms 预算：超时先中断 runner 线程，宽限
`min(100ms, budget/10)` 后仍未返回就 `Runtime.halt(124)`；`cleanupStatus` 记为 `INCOMPLETE`。
已经存在主失败时，清理失败不会覆盖它，只追加 `Secondary cleanup failure` 文本并补一条
`SECONDARY_CLEANUP_FAILURE` note。

整个 `prepare` 到 `cleanup` 还受 600 秒 wall-clock watchdog 约束。超时后中断 runner、等待 5 秒，
仍未结束就 `halt(124)`；报告被改写为 `terminalState=watchdog_terminated`，失败码
`TEST_LIFECYCLE_TIMEOUT`，之后的新步骤直接以同一代码拒绝。

`assertTrue(String step, boolean condition)` 在条件为假时抛 `TestFailure`，expected 为 `true`，
actual 为 `false`。`assertEquals(String step, Object expected, Object actual)` 把两侧转成 strict JSON 后比较，
所以 `1` 与 `1L`、`1` 与 `1.0` 都不相等；`step` 参数只是断言标签，用于失败消息和首失败定位。

### `step(String id, int timeoutTicks, TestAction<T> action)`

```java
@FunctionalInterface
public interface TestAction<T> {
    T run() throws Exception;
}
```

`step` 是唯一会把动作写进报告的单位。约束与行为：

- `id` 不能空白，`timeoutTicks` 必须为正；`action` 不能为 null。
- 不支持嵌套：已有活动步骤时再调用抛 `IllegalStateException: Nested steps are not supported`。
- 超时同时看 tick 与 wall clock。tick 预算从动作第一次真正进入目标线程所在的游戏 tick 起算；
  wall 预算是 `max(5000ms, timeoutTicks * 250ms)`，每 20 ms 检查一次。
- 超时后中断 runner 线程，步骤以 `TestTimeout` 结束，报告状态 `TIMEOUT`；若动作在中断后
  100 ms 内仍未返回，进程直接 `halt(124)`。
- 动作抛出 `InterruptedException` 且没有超时时，步骤状态记为 `CANCELLED`；其他异常记为 `FAIL`。
  首个失败会被保留为执行级 `failure`；如果测试捕获异常后继续，后续步骤结果仍会照常记录。
- 成功时返回动作值，并且该值会作为 `actual` 写入报告；`TestFailure` 自带的 expected/actual 优先。
- 步骤期间能力检查、输入释放和 `currentStep*` 值都由这个调用建立和清理。

完整的最小测试：

```java
@LatticeTest(
        id = "read-spawn-block",
        backends = {ExecutionEnvironment.HEADLESS_CLIENT},
        requires = {TestCapability.SERVER_READ})
public final class ReadSpawnBlockTest extends LatticeTestCase {
    @Override
    protected void execute(TestContext context) throws Exception {
        step("read-spawn", 40, () -> {
            BlockDataSnapshot block = world().getBlockData(new BlockPos(0, 63, 0));
            assertTrue("spawn-is-solid", !block.blockId().equals("minecraft:air"));
            return block;
        });
    }
}
```

### `capture(String stepName)`

截取当前客户端主帧，写入报告目录的 `screenshots/` 并登记到 `screenshots` 数组。
要求 `CLIENT_RENDERING` 能力，并且必须位于活动步骤内，否则抛
`TestFailure("ACTION_REQUIRES_STEP")`。返回 `EvidenceRef`，其 `relativePath()` 是相对报告目录的路径
（例如 `screenshots/01-after-use-t29-....png`）。抓取失败时不抛异常：返回
`screenshots/capture-failed.png` 并补一条 `SCREENSHOT_FAILED` note，报告里的
`captureStatus` 为 `failed`。当前执行器每个测试只保留第一张 screenshot；首个失败步骤若还没有截图，
执行器会自动补抓一次。

## `TestContext`

`TestContext` 由执行器创建和关闭，构造器不公开。所有访问器在 context 关闭后抛
`IllegalStateException: TestContext is closed`。

| 方法 | 返回 | 语义 |
| --- | --- | --- |
| `testId()` | `String` | 当前测试的稳定 id |
| `backend()` | `ExecutionEnvironment` | 本次执行选中的后端 |
| `declaredCapabilities()` | `Set<TestCapability>` | 注解声明的不可变能力集 |
| `backendCapabilities()` | `Set<TestCapability>` | 后端实际提供的能力集 |
| `capabilityGuard()` | `CapabilityGuard` | 声明与后端能力的联合检查器 |
| `currentStepId()` | `String` | 活动步骤 id，无步骤时为 null |
| `currentStepTimeoutTicks()` | `int` | 活动步骤的 tick 预算，无步骤时为 0 |
| `currentStepStartedTick()` | `long` | 步骤首次进入目标线程的 tick，未进入为 0 |
| `logSink()` | `Consumer<String>` | 追加式测试日志，写入标准输出 |
| `reportHandle()` | `TestReportHandle` | 追加 note，不改变通过状态 |
| `evidenceCollector()` | `EvidenceCollector` | 收集 `EvidenceRef`；当前 runner 传入空实现，截图以 `screenshots` 为准 |
| `fixtureRef()` | `Optional<SaveRef>` | 本次执行的预加载 fixture 引用 |
| `randomSeed()` | `long` | 由 test id 和 fixture id 派生的稳定种子 |
| `random()` | `Random` | 以该种子初始化、在 context 关闭后拒绝调用的随机源 |

`CapabilityGuard.require(TestCapability... required)` 逐项检查声明集和后端集，任一缺失都抛
`TestFailure`；`TestReportHandle.note(String key, String value)` 追加一条 code 为 `TEST_NOTE`、
message 为 `key=value` 的 note。

## `TestWorld` 与 fixture

```java
public final class TestWorld {
    public SaveRef loadFromSave(SaveRef save);
    public BlockDataSnapshot getBlockData(BlockPos pos);
    public <T extends TestValue> T onServerRead(ServerReadQuery<T> query, int timeoutTicks);
    public void tick();
    public List<EntityRef> entities(EntityQuery query);
    public Optional<EntityRef> nearest(String typeId, double radius);
}
```

除 `loadFromSave` 外，每个调用都要求活动步骤，并消耗该步骤的 tick 预算；缺少步骤时抛
`TestFailure("ACTION_REQUIRES_STEP")`。

| 方法 | 能力要求 | 语义 | 失败行为 |
| --- | --- | --- | --- |
| `loadFromSave(SaveRef)` | `SAVE_LOADING` | 校验并返回预加载 fixture 引用，不要求活动步骤 | `SaveRef` 不是预加载副本，或当前世界目录与副本不一致时抛 `FixtureSwitchNotSupported` |
| `getBlockData(BlockPos)` | `SERVER_READ` | 在服务器 tick 上读取方块 id、排序后的状态属性与持久 block entity 数据 | 目标线程超时抛 `TestTimeout` 或桥接超时失败 |
| `onServerRead(ServerReadQuery<T>, int)` | `SERVER_READ` | 在服务器 tick 上调用已注册的读适配器；`timeoutTicks` 会与当前步骤预算取较小值 | 非正超时抛 `IllegalArgumentException`；适配器不存在抛 `TestFailure` |
| `tick()` | `WORLD_TICK` | 等待一个受管理的服务器 tick 完成 | 超过步骤预算抛 `TestTimeout` |
| `entities(EntityQuery)` | `SERVER_READ` | 快照匹配 type id 的服务端实体，返回不可变引用列表 | `typeId` 为 null 抛 NPE |
| `nearest(String, double)` | `SERVER_READ` | 返回半径内最近的匹配实体 | `typeId` 空白或半径非有限/负数抛 `IllegalArgumentException` |

最小示例：

```java
step("load-fixture", 40, () -> world().loadFromSave(context.fixtureRef().orElseThrow()));
step("read-grass", 40, () -> {
    BlockDataSnapshot grass = world().getBlockData(new BlockPos(0, 63, 0));
    assertEquals("grass", "minecraft:grass_block", grass.blockId());
    return grass;
});
```

### `SaveRef`

```java
public final class SaveRef {
    public String id();
}
```

构造器是包可见的，测试只能从 `TestContext.fixtureRef()` 或 `ParticipantContext.fixtureRef()` 取得。
`id()` 是不透明稳定标识，对应预加载的隔离存档副本；testkit 不支持在一个进程内切换 fixture，
把其他 `SaveRef` 传给 `loadFromSave` 一律失败。

### 自定义服务器读适配器

`onServerRead` 的目标是 `TestReadAdapterRegistry`（进程级单例）里的适配器：

```java
public interface TestReadAdapter {
    String adapterId();
    int version();
    String querySchema();
    String resultSchema();
    TestValue read(ServerReadView view, TestValue query) throws Exception;
}

public interface ServerReadView {
    BlockDataSnapshot getBlockData(BlockPos pos);
    <T extends TestValue> T getDomainSnapshot(String adapterId, TestValue query);
}
```

```java
TestReadAdapterRegistry.register(new TestReadAdapter() {
    public String adapterId() { return "example.state"; }
    public int version() { return 1; }
    public String querySchema() { return "example-query-v1"; }
    public String resultSchema() { return "example-result-v1"; }
    public TestValue read(ServerReadView view, TestValue query) {
        return view.getBlockData(new BlockPos(0, 64, 0));
    }
});
```

`adapterId` 必须匹配 `[a-z0-9_.-]+(?::[a-z0-9_./-]+)?`；`version` 至少为 1；两个 schema 都不能空白。
重复注册同一 id 抛 `IllegalStateException`，消息里带新旧版本与 schema。内置的 `testkit.block`
适配器由宿主启动时注册，查询对象必须恰好含 `x`、`y`、`z` 三个精确 32 位整数。

### fixture manifest

fixture 目录位于消费者项目的 `src/inGameTest/fixtures/<fixtureId>/`，必须包含 `fixture.json`；
字段是闭集，全部必填：

| 字段 | 类型 | 校验 |
| --- | --- | --- |
| `schemaVersion` | int | 必须为 1 |
| `id` | string | 必须等于 `@LatticeTest.fixtureId` 和目录名 |
| `relativePath` | string | 指向目录内的 zip，不能是绝对路径、不能含 `\`、不能含 `.` 或 `..` 路径组件、不能经过符号链接 |
| `sha256` | string | 64 位小写十六进制，且与实际文件一致 |
| `minecraftVersion` | string | 必须等于构建使用的 Minecraft 版本 |
| `dataVersion` | int | 世界就绪后与 `level.dat` 的 `DataVersion` 比对 |
| `dimensions` | string[] | 非空；世界就绪后与服务器实际维度集合逐项比对 |
| `allowedTestIds` | string[] | 必须包含当前测试 id |
| `allowedTags` | string[] | 必须覆盖当前测试的全部 tag |
| `experimentalSettings` | boolean | 必须是 JSON boolean |
| `source` | string | 非空来源说明 |
| `license` | string | 非空许可证说明 |

zip 内不能有符号链接、反斜杠路径、绝对路径、`.`/`..` 组件或重复条目，并且根目录必须有 `level.dat`。
预检失败写 `phase=fixture_preflight`、`code=fixture_preflight_failed` 的合成报告，游戏进程不会启动；
世界就绪后发现路径、`level.dat`、DataVersion 或维度不一致，则记 `WORLD_READY` 阶段失败。

## `TestPlayer`

```java
public final class TestPlayer {
    public void teleportTo(Vec3 pos);
    public void moveToward(Vec3 direction);
    public void stopMoving();
    public void lookAt(BlockPos pos);
    public void useItemOn(BlockPos pos);
    public void useItem();
    public void attack(EntityRef entity);
    public void breakBlock(BlockPos pos);
    public void interactEntity(EntityRef entity);
    public void jump();
    public void sneak(boolean enabled);
    public void sprint(boolean enabled);
    public void jumpRepeatedly(boolean enabled);
    public int getItem(ItemId item, int count);
    public void selectSlot(int index);
    public void drop(boolean wholeStack);
    public Vec3 selfPos();
    public Vec3 selfEyePos();
    public PlayerRotation selfRotation();
    public PlayerSnapshot selfSnapshot();
}
```

单实例模式下能力要求就是方法上的 `@RequiresCapability` 集合；多人模式不同，见下文。
所有动作都必须位于活动步骤内，否则抛 `TestFailure("ACTION_REQUIRES_STEP")`。
超时使用当前步骤的 tick 预算，超预算抛 `TestTimeout`。

| 方法 | 单实例能力 | 语义 |
| --- | --- | --- |
| `teleportTo(Vec3)` | `PLAYER_MOVEMENT`、`WORLD_TICK` | 服务器侧瞬移，然后等待匹配的位置 ACK；结束后要求服务端位置与请求一致（1e-5 容差） |
| `moveToward(Vec3)` | `WORLD_TICK`、`PLAYER_STATE`、`CLIENT_INPUT` | 设置持续移动方向，方向向量不能为零；是 `movementMode=input` 的证据来源 |
| `stopMoving()` | `PLAYER_STATE`、`CLIENT_INPUT` | 清除移动方向并抬起四个方向键 |
| `lookAt(BlockPos)` | `PLAYER_STATE` | 让玩家视线朝向方块中心（服务端 `lookAt`） |
| `useItemOn(BlockPos)` | `SERVER_INTERACTION` | 直接调用服务器 `ServerPlayerGameMode.useItemOn`，不做客户端预测 |
| `useItem()` | `SERVER_INTERACTION` | 直接调用服务器 `useItem` |
| `attack(EntityRef)` | `SERVER_INTERACTION` | 解析 UUID/type 后调用 `ServerPlayer.attack`，潜行状态取当前客户端 shift |
| `breakBlock(BlockPos)` | `SERVER_INTERACTION` | 直接 `destroyBlock`，跳过挖掘进度 |
| `interactEntity(EntityRef)` | `SERVER_INTERACTION` | 解析实体后调用 `Player.interactOn` |
| `jump()` | `WORLD_TICK`、`PLAYER_STATE`、`CLIENT_INPUT` | 客户端按一次跳跃键 |
| `sneak(boolean)` | `PLAYER_STATE`、`CLIENT_INPUT` | 保持或释放潜行键 |
| `sprint(boolean)` | `PLAYER_STATE`、`CLIENT_INPUT` | 保持或释放疾跑键 |
| `jumpRepeatedly(boolean)` | `WORLD_TICK`、`PLAYER_STATE`、`CLIENT_INPUT` | 持续跳跃 |
| `getItem(ItemId, int)` | `PLAYER_STATE` | 把物品放进第一个空 hotbar 槽并返回槽号 |
| `selectSlot(int)` | `PLAYER_STATE` | 选择 hotbar 槽，范围 0–8 |
| `drop(boolean)` | `SERVER_INTERACTION` | 丢弃整组或单个物品 |
| `selfPos()` / `selfEyePos()` / `selfRotation()` / `selfSnapshot()` | `PLAYER_STATE` | 读取服务端玩家位置、眼睛位置、朝向或四项快照 |

`getItem` 的返回值是 **hotbar 槽号 0–8**，不是数量，也不保证是随手选中的槽：它扫描 0 到 8，
填入第一个空槽。`count` 必须为正且不超过物品默认最大堆叠；没有空槽抛 `TestFailure("HOTBAR_FULL")`，
未知物品抛 `UNKNOWN_ITEM`，超过堆叠上限抛 `ITEM_COUNT_EXCEEDS_STACK_LIMIT`。

`teleportTo` 的 ACK 语义：服务器先 `teleportTo`，读取 `ServerGamePacketListenerImpl.awaitingTeleport`
作为期望 id，然后逐 tick 等待 `awaitingTeleport` 仍等于该 id 且 `awaitingPositionFromClient` 变为 null；
id 变化说明位置包被新的瞬移取代，抛 `TELEPORT_ACK_MISMATCH`，预算耗尽抛 `TELEPORT_ACK_TIMEOUT`。
收到 ACK 后再读服务端实际位置，超过 1e-5 偏差抛 `TELEPORT_POSITION_MISMATCH`。
之后才会采样客户端位置并记一条 `TELEPORT_CLIENT_ACK_SAMPLE` note；客户端采样失败只记 note，不判失败。

`movementMode` 是报告里的证据字段，取值 `teleport`、`input`、`none`：`teleportTo` 写 `teleport` 并附带
`requestedPos`、`serverReceivedPos`、`actualPos`；`moveToward`、`stopMoving`、`jump`、`sneak`、`sprint`、
`jumpRepeatedly` 写 `input`；直接服务器动作与只读方法写 `none`。

`attack`、`interactEntity` 先解析 `EntityRef`：UUID 必须命中唯一实体、未被移除、仍然存活且 type id 一致，
否则抛 `TARGET_NOT_RESOLVED`；目标在 1.0 格交互距离外抛 `TARGET_OUT_OF_REACH`，世界边界外抛
`TARGET_OUTSIDE_WORLD_BORDER`。

```java
step("teleport-above-grass", 60, () -> {
    player().teleportTo(new Vec3(0.5, 65.0, 0.5));
    return player().selfSnapshot();
});
step("give-shovel", 40, () -> player().getItem(ItemId.of("minecraft:iron_shovel"), 1));
```

## `TestInput` 与逻辑输入

```java
public final class TestInput {
    public void tap(LogicalKey key);
    public void hold(LogicalKey key, int ticks);
    public void release(LogicalKey key);
    public void click(MouseButton button);
    public void hold(MouseButton button, int ticks);
    public void release(MouseButton button);
    public void moveMouse(int dxPixels, int dyPixels);
    public void tap(LogicalBinding binding);
    public void hold(LogicalBinding binding, int ticks);
    public void release(LogicalBinding binding);
}
```

所有方法要求 `CLIENT_INPUT`；带 `ticks` 的 `hold` 还要求 `WORLD_TICK`，`ticks` 必须为正。
`tap` 与 `hold` 都在 `finally` 中释放按键/按钮；`release` 是严格版本，释放失败会把原始异常抛给测试，
同时请求一次全局输入清理。

`LogicalKey` 是稳定的逻辑动作名，和当前按键绑定无关：

```java
public enum LogicalKey {
    FORWARD, BACK, LEFT, RIGHT, JUMP, SNEAK, SPRINT, ATTACK, USE,
    PICK_BLOCK, DROP, INVENTORY, SWAP_OFFHAND,
    HOTBAR_1, HOTBAR_2, HOTBAR_3, HOTBAR_4, HOTBAR_5,
    HOTBAR_6, HOTBAR_7, HOTBAR_8, HOTBAR_9;

    public static LogicalBinding binding(String optionsKeyName);
}
```

解析表是固定的 translation key：`FORWARD → key.forward`、`BACK → key.back`、`LEFT → key.left`、
`RIGHT → key.right`、`JUMP → key.jump`、`SNEAK → key.sneak`、`SPRINT → key.sprint`、
`ATTACK → key.attack`、`USE → key.use`、`PICK_BLOCK → key.pickItem`、`DROP → key.drop`、
`INVENTORY → key.inventory`、`SWAP_OFFHAND → key.swapOffhand`、`HOTBAR_n → key.hotbar.n`。

`LogicalBinding` 保存一个 options 键名，**每次输入调用都从当时的 `minecraft.options.keyMappings`
重新解析**：

```java
public record LogicalBinding(String optionsKeyName) {
    public LogicalBinding { Objects.requireNonNull(optionsKeyName, "optionsKeyName"); }
    public String optionsKeyName();
}
```

`LogicalKey.binding(String optionsKeyName)` 是工厂方法，空白名称直接抛 `IllegalArgumentException`。
解析不到对应 `KeyMapping` 时抛 `TestFailure`，代码 `UNKNOWN_BINDING`。释放阶段如果绑定已经被移除，
会忽略该陈旧逻辑键而不是让测试失败。

```java
step("walk-forward", 80, () -> { input().hold(LogicalKey.FORWARD, 20); return null; });
step("sneak-use", 60, () -> {
    input().tap(LogicalKey.SNEAK);
    input().tap(LogicalKey.USE);
    return null;
});
```

## 客户端观察

### `TestClientWorld`

```java
public final class TestClientWorld {
    public ClientBlockSnapshot block(BlockPos position);
    public ClientBlockSnapshot awaitBlock(BlockPos position, Predicate<ClientBlockSnapshot> condition, int tickBudget, int stableTicks);
    public ClientBlockSnapshot awaitBlock(BlockPos position, Predicate<ClientBlockSnapshot> condition, int tickBudget);
    public TestClientPlayerObserver player(ParticipantId participant);
    public TestClientPlayerObserver player(EntityRef entity);
}
```

只能由客户端参与者调用，只读**本进程自己的 `ClientLevel`**，从不查询服务器。
要求角色为 `CLIENT`，并且 `CLIENT_WORLD_READ` 与 `WORLD_TICK` 都已声明且由后端提供；
否则抛 `IllegalStateException("ROLE_API_NOT_AVAILABLE: client observation on ...")` 或
`CAPABILITY_NOT_DECLARED_OR_AVAILABLE`。

- `block` 立即采样一次。目标 chunk 未加载时抛 `IllegalStateException("CLIENT_CHUNK_NOT_LOADED: ...")`;
  这是一次性失败，不进入等待。
- `awaitBlock` 每 tick 采样，直到条件成立并连续稳定 `stableTicks` 个 tick；两参数重载使用
  `stableTicks = 3`。预算耗尽抛 `ClientObservationTimeout`。
- `player(ParticipantId)` 要求目标是 roster 中的客户端参与者，否则抛 `UNKNOWN_PARTICIPANT` 或
  `PARTICIPANT_HAS_NO_PLAYER`；roster 尚未绑定时抛 `ROSTER_NOT_BOUND`。
- `player(EntityRef)` 只接受 `typeId` 为 `minecraft:player` 的引用，否则抛
  `IllegalArgumentException("PLAYER_ENTITY_REF_REQUIRED")`；UUID 不在本客户端世界里会在采样时失败。

`ClientBlockSnapshot` 与 `ClientPlayerSnapshot` 都带 `sourceParticipant`、`dimension`、`sampleTick`，
并有 `worldKind() == "client"`；`stableValue()` 是稳定性比较使用的值集合，不含 `sampleTick`。

```java
step("observe-dirt-path", 100, () -> {
    ClientBlockSnapshot path = clientWorld().awaitBlock(
            new BlockPos(0, 63, 0),
            snapshot -> snapshot.blockId().equals("minecraft:dirt_path"),
            40);
    return path;
});
```

### `TestClientPlayerObserver`

```java
public final class TestClientPlayerObserver {
    public UUID uuid();
    public ClientPlayerSnapshot snapshot();
    public EntityRef entityRef();
    public ClientPlayerSnapshot await(Predicate<ClientPlayerSnapshot> condition, int tickBudget, int stableTicks);
    public ClientPlayerSnapshot await(Predicate<ClientPlayerSnapshot> condition, int tickBudget);
}
```

`snapshot()` 只采样一次；本地玩家或远端玩家不在这个世界、或已经被移除时抛
`CLIENT_PLAYER_NOT_TRACKED`。`await` 的规则与 `awaitBlock` 相同，两参数重载 `stableTicks = 3`。
`entityRef()` 用快照构造一个 tag 为空的 `EntityRef`。

### `StableObservation`

位于 `cn.kycraft.lattice.testkit.internal.multiplayer`：类型是 public，但属于内部包，正常测试通过
`TestClientWorld.await*` 间接使用它。

```java
public final class StableObservation<T extends TestValue> {
    public StableObservation(ParticipantId source, int budget, int required, Predicate<T> predicate, Function<T, Object> state);
    public synchronized Optional<T> sample(long tick, Optional<T> sample);
    public synchronized ClientObservationTimeout timeout(String reason);
    public synchronized List<T> stableSamples();
    public synchronized int waitedTicks();
}
```

稳定性判据是「连续的客户端 tick + 相同的状态值」，不是时间戳相同。`sample` 对同一或更早 tick 的调用
直接返回空；tick 不连续时计数从 1 重新开始；条件不成立或没有样本时计数归零并清空样本。
`required < 2` 或 `budget < required` 在构造时抛 `IllegalArgumentException("OBSERVATION_BUDGET: ...")`。
超过 `budget` 个 tick 仍未稳定时抛由 `timeout(reason)` 生成的 `ClientObservationTimeout`。

### `ClientObservationTimeout`

```java
public final class ClientObservationTimeout extends RuntimeException implements TestValue {
    public ClientObservationTimeout(ParticipantId source, TestValue last, long lastTick,
                                    int waited, int budget, int stable, int consecutive, String reason);
    public TestValue lastObserved();
    public long lastTick();
    public int waitedTicks();
    public int budgetTicks();
    public int stableTicks();
    public Object toJsonValue();
}
```

消息格式固定为 `CLIENT_OBSERVATION_TIMEOUT source=... worldKind=client lastTick=... waitedTicks=...
budgetTicks=... stableTicks=... consecutive=... reason=... lastObserved=...`。
`toJsonValue()` 的键是 `sourceParticipant`、`worldKind`、`lastObserved`、`lastTick`、`waitedTicks`、
`budgetTicks`、`stableTicks`、`consecutiveTicks`、`reason`，可直接写进报告 `actual`。
门面抛出它时，多人报告把步骤状态记为 `TIMEOUT`，失败码 `client_observation_timeout`。

## 多人拓扑

```java
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.TYPE)
public @interface LatticeMultiplayerTest {
    String id();
    String fixtureId();
    int clients();
    Participant[] participants();
    String[] barriers();
    String[] tags() default {};
}

@Retention(RetentionPolicy.RUNTIME)
@Target({})
public @interface Participant {
    ParticipantRole role();
    int index();
    ParticipantCapability[] requires();
}
```

`clients` 至少为 1；`participants` 必须恰好是 `server:0` 加 `client:0` 到 `client:N-1`，不能重复；
`barriers` 非空、无重复、无空白项；`fixtureId` 必填。测试类必须是 `public`、非抽象、可直接实例化，
并继承 `LatticeMultiplayerTestCase`。编译器同时生成 `test-manifest-v2.json`，存在多人类时还生成
`topology-capabilities-v1.json`（角色能力策略）；运行时校验两个文件与注解逐字段一致。

```java
public abstract class LatticeMultiplayerTestCase {
    protected void prepare(ParticipantContext context) throws Exception {}
    protected abstract void execute(ParticipantContext context) throws Exception;
    protected void cleanup(ParticipantContext context) throws Exception {}
    public final void runPrepare(ParticipantContext context) throws Exception;
    public final void runExecute(ParticipantContext context) throws Exception;
    public final void runCleanup(ParticipantContext context) throws Exception;
}
```

每个参与者进程各自执行同一份 `prepare` / `execute` / `cleanup`，用 `session().barrier(id, budget)`
同步：

```java
public interface TestSession {
    void barrier(String id, Duration wallBudget) throws Exception;
}
```

### 角色与能力

| 角色 | 后端环境 | 固定能力 |
| --- | --- | --- |
| `server:0` | `DEDICATED_SERVER` | `WORLD_TICK`、`SAVE_LOADING`、`SERVER_READ`、`SERVER_FIXTURE_CONTROL`、`NETWORK_BARRIER` |
| `client:N` | `HEADLESS_CLIENT` 或 `WINDOWED_CLIENT` | `WORLD_TICK`、`PLAYER_STATE`、`CLIENT_RENDERING`、`CLIENT_INPUT`、`CLIENT_WORLD_READ`、`NETWORK_BARRIER` |

`ParticipantCapability` 取值为 `WORLD_TICK`、`SERVER_INTERACTION`、`PLAYER_STATE`、`PLAYER_MOVEMENT`、
`SAVE_LOADING`、`SERVER_READ`、`CLIENT_RENDERING`、`CLIENT_INPUT`、`CLIENT_WORLD_READ`、
`SERVER_FIXTURE_CONTROL`、`NETWORK_BARRIER`。声明超出角色策略的集合会在构造
`ParticipantContext` 时抛 `ROLE_CAPABILITY_NOT_AVAILABLE`；`SERVER_INTERACTION` 与 `PLAYER_MOVEMENT`
只存在于枚举中，不在任何角色策略里，声明它们同样会被拒绝。

### `ParticipantContext`

```java
public ParticipantContext(String runId, String topologyRunId, String testId, ParticipantId participant,
                          ParticipantEnvironment backend, Set<ParticipantCapability> declared,
                          TestSession session, Optional<String> fixtureId);

public String runId();
public String topologyRunId();
public String testId();
public ParticipantId participant();
public ParticipantEnvironment backend();
public Set<ParticipantCapability> declaredCapabilities();
public Set<ParticipantCapability> backendCapabilities();
public TestSession session();
public Optional<SaveRef> fixtureRef();
public ParticipantId requireParticipant(ParticipantId target);
public TestPlayer player();
public TestPlayer player(ParticipantId target);
public TestClientWorld clientWorld();
public void require(ParticipantCapability... capabilities);
```

构造时同时校验角色与环境：`SERVER` 必须配 `DEDICATED_SERVER`，`CLIENT` 不能带 fixture；
不满足抛 `IllegalArgumentException("ROLE_ENVIRONMENT_OR_FIXTURE_MISMATCH")`。
`ParticipantEnvironment` 取值为 `DEDICATED_SERVER`、`HEADLESS_CLIENT`、`WINDOWED_CLIENT`。

- `requireParticipant` 只检查成员身份，目标不在 roster 抛 `IllegalArgumentException("UNKNOWN_PARTICIPANT: ...")`。
- `player()` 等价于 `player(participant())`。
- `player(target)` 要求目标在 roster 中且角色为 `CLIENT`，否则 `UNKNOWN_PARTICIPANT` 或
  `PARTICIPANT_HAS_NO_PLAYER`；**客户端参与者只能控制自己**，请求远程玩家立即抛
  `IllegalStateException("ROLE_API_NOT_AVAILABLE: remote player control from ...")`。
  roster 尚未绑定时抛 `FACADE_NOT_BOUND`，目标玩家断线时抛 `PLAYER_DISCONNECTED`。
- `clientWorld()` 只对客户端角色开放，要求 `CLIENT_WORLD_READ` 与 `WORLD_TICK`。
- `require(...)` 同时检查声明集与角色供给集，缺失抛
  `IllegalStateException("CAPABILITY_NOT_DECLARED_OR_AVAILABLE: ...")`。

这些检查都是**本地同步失败**：没有远程调用、没有重试。每个参与者只操作自己 JVM 里存在的游戏对象；
客户端 JVM 没有代理远端玩家的控制通道，因此缺失的参与者不可能被冒充，等待别人帮忙完成动作只会得到
立即失败，而不是挂起。

### 多人下的 `TestPlayer`

多人模式每次调用先执行角色的固定能力检查（服务端是 `SERVER_FIXTURE_CONTROL` 与 `WORLD_TICK`，
客户端是 `PLAYER_STATE`、`CLIENT_INPUT` 与 `WORLD_TICK`，都必须已声明且由角色策略提供），再执行操作；
方法上的 `@RequiresCapability` 在这个模式下不参与检查。每个动作有固定的 **80 tick** 预算，超出抛
`IllegalStateException("ACTION_BUDGET_EXHAUSTED: <operation> ticks=80")`。
在游戏线程上调用门面抛 `FACADE_WAIT_ON_GAME_THREAD`；会话未激活抛 `SESSION_NOT_ACTIVE`。

| 方法 | `server:0` | `client:N` |
| --- | --- | --- |
| `teleportTo` | 支持，等待位置 ACK 并比较目标位置（0.05 格容差） | `ROLE_API_NOT_AVAILABLE` |
| `moveToward` / `jump` / `jumpRepeatedly` | `ROLE_API_NOT_AVAILABLE` | 设置客户端按键 |
| `stopMoving` | 清零 delta movement | 清除客户端方向键 |
| `lookAt`、`useItemOn`、`useItem`、`attack`、`interactEntity`、`breakBlock`、`selectSlot`、`drop`、`sneak`、`sprint` | 服务端权威调用 | 客户端 `gameMode` 或按键 |
| `getItem` | 放入第一个空 hotbar 槽并返回槽号 | `ROLE_API_NOT_AVAILABLE` |
| `selfPos` / `selfEyePos` / `selfRotation` / `selfSnapshot` | 读服务端玩家 | 读本地玩家 |

`TestInput`、`TestWorld`、`step(...)`、`capture(...)` 属于单实例测试基类，多人类只通过
`ParticipantContext` 的玩家门面、`session()` 与 `TestClientWorld` 操作。

```java
@LatticeMultiplayerTest(
        id = "two-clients-see-block-change",
        fixtureId = "vanilla-flat-v1",
        clients = 2,
        participants = {
                @Participant(role = ParticipantRole.SERVER, index = 0,
                        requires = {ParticipantCapability.WORLD_TICK, ParticipantCapability.SAVE_LOADING,
                                ParticipantCapability.SERVER_FIXTURE_CONTROL}),
                @Participant(role = ParticipantRole.CLIENT, index = 0,
                        requires = {ParticipantCapability.PLAYER_STATE, ParticipantCapability.CLIENT_INPUT,
                                ParticipantCapability.CLIENT_WORLD_READ, ParticipantCapability.WORLD_TICK}),
                @Participant(role = ParticipantRole.CLIENT, index = 1,
                        requires = {ParticipantCapability.CLIENT_WORLD_READ, ParticipantCapability.WORLD_TICK})
        },
        barriers = {"block-placed", "observed", "check-cleanup"})
public final class TwoClientsSeeBlockChangeTest extends LatticeMultiplayerTestCase {
    protected void execute(ParticipantContext context) throws Exception {
        if (context.participant().role() == ParticipantRole.SERVER) {
            context.player().breakBlock(new BlockPos(0, 63, 0));
        }
        context.session().barrier("block-placed", Duration.ofSeconds(30));
        if (context.participant().role() == ParticipantRole.CLIENT
                && context.participant().index() == 0) {
            context.clientWorld().awaitBlock(new BlockPos(0, 63, 0),
                    snapshot -> snapshot.blockId().equals("minecraft:air"), 40);
        }
        context.session().barrier("observed", Duration.ofSeconds(30));
        context.session().barrier("check-cleanup", Duration.ofSeconds(30));
    }
}
```

`ParticipantId` 是不可变记录：

```java
public record ParticipantId(ParticipantRole role, int index) implements Comparable<ParticipantId> {
    public static ParticipantId server(int index);
    public static ParticipantId client(int index);
    public static ParticipantId parse(String text);
    public String toString();   // "server:0" / "client:1"
}
```

`server` 的 index 只能为 0，负 index 一律拒绝；`parse` 接受 `role:index` 形式，角色名大小写不敏感。

```java
public record TestTopology(int clients) {
    public List<ParticipantId> participants();
    public void requireClientCount(int requested);
}
```

`TestTopology(int clients)` 生成 `server:0` 加 `client:0..clients-1` 的有序 roster，`clients < 1` 抛
`CLIENT_COUNT_INVALID`；`requireClientCount(int)` 不一致时抛 `CLIENT_COUNT_MISMATCH`。

## 报告

报告有两种 schema，字段集合都是闭集；多写、少写、未知枚举值都会被拒绝。

### schema v1：单实例

一次执行写一个 execution 报告，一次 `runInGameTests` 写一个 aggregate 汇总。

`execution` 顶层键：

`schemaVersion`、`reportType`（固定 `execution`）、`runId`、`requestedTestId`、`testId`、`className`、
`tags`、`backend`、`selectedBackend`、`declaredBackends`、`declaredCapabilities`、`backendCapabilities`、
`requestedBackend`、`selectionReason`、`unrunBackends`、`startedAt`、`durationMs`、`status`、
`terminalState`、`exitCode`、`processExitCode`、`processTermination`、`environment`、`fixture`、
`cleanupStatus`、`summary`、`result`、`screenshots`、`notes`。

| 分组 | 字段与取值 |
| --- | --- |
| 后端与选择 | `backend`/`selectedBackend` 为 `headless_client`、`windowed_client`、`gametest` 或 null；`requestedBackend` 额外允许 `all`；`selectionReason` 取 `capability_match`、`declared_preference`、`runtime_override`、`all_declared`、`rejected_empty_intersection`、`preflight_rejected`、`launch_not_started` |
| 终止状态 | `terminalState` 取 `completed`、`preflight_rejected`、`launch_failed`、`process_crashed`、`watchdog_terminated`、`report_validation_failed`；`processTermination` 取 `not_started`、`normal_exit`、`nonzero_exit`、`abnormal`、`unknown` |
| 汇总 | `summary` 含 `stepCount`、`passedSteps`、`failedSteps`、`timedOutSteps`、`cancelledSteps`、`firstFailedStepId`、`consoleLogPath`、`clientLogPath` |
| 结果 | `result.steps[]` 含 `id`、`action`、`status`（`PASS`/`FAIL`/`TIMEOUT`/`CANCELLED`）、`movementMode`（`none`/`input`/`teleport`）、`startedAt`、`durationMs`、`startTick`、`endTick`、`expected`、`actual`、`requestedPos`、`serverReceivedPos`、`actualPos`、`failure`；`result.failure` 为执行级失败 |
| 截图 | `screenshots[]` 含 `stepId`、`relativePath`、`captureStatus`（`success`/`failed`/`not_attempted`）、`capturedAt`、`tick`、`width`、`height`、`playerPosition`、`playerRotation`、`error` |
| note | `notes[]` 含 `stepId`、`code`、`message`、`omittedCoverage` |

`failure` 对象的键是 `phase`、`code`、`message`、`expected`、`actual`、`stackTrace`；
`phase` 取 `preflight`、`backend_selection`、`fixture_preflight`、`launch`、`world_ready`、
`prepare`、`execute`、`step`、`cleanup`、`shutdown`、`process_exit`、`report_validation`。

通过条件：`result.failure == null`、`steps` 非空、所有步骤 `status == PASS`，此时 `status = PASS`、
`exitCode = 0`；否则 `FAIL` / 1。空步骤的「通过」测试会被执行器改成 `EMPTY_TEST` 失败。
独立验证器对 v1 的 PASS 还额外要求 `processExitCode == 0`、`processTermination == normal_exit` 与
`cleanupStatus == completed`。
Gradle 侧还会额外要求游戏进程正常退出：先写 PASS 再崩溃会被改写成 `process_crashed` 合成报告，
原报告保留为 `report.pre-crash.json`。

`aggregate` 顶层键：

`schemaVersion`、`reportType`（固定 `aggregate`）、`runId`、`requestedBackend`、`startedAt`、
`durationMs`、`status`、`exitCode`、`executionReports`、`totalCount`、`passedCount`、`failedCount`、
`notRunCount`、`failure`。`executionReports[]` 的键是 `testId`、`backend`、`reportPath`、`status`、
`exitCode`、`processExitCode`、`terminalState`。

aggregate 的通过条件是所有 execution 都是 PASS 且 `failure == null`；计数必须与引用逐项一致，
`notRunCount` 统计 `status == FAIL` 且 `processTermination == not_started` 的报告。

### schema v2：多人

多人报告分三层：每个进程写 `participant`，拓扑汇总写 `topology`，一次 run 写 `aggregate`。
三层的 `schemaVersion` 都是 2，`reportType` 分别是 `participant`、`topology`、`aggregate`。

`participant` 复用 v1 execution 的多数执行字段，去掉后端选择相关的
`declaredBackends`、`requestedBackend`、`selectionReason`、`unrunBackends`，并增加拓扑字段：
`topologyRunId`、`manifestDigest`、`protocolVersion`（固定 `testkit-mp/1`）、`rosterDigest`、`topology`、
`expectedParticipants`、`participant`、`reportOrigin`、`process`、`session`；
`backend` 改取 `dedicated_server`、`headless_client`、`windowed_client`。
`participant` 对象含 `role`、`index`、`generation`（固定 1）、`playerUuid`（服务端必须为 null）。
`process` 含 `pid`、`launcherExitCode`、`lastPulseSeq`、`lastTargetTick`。
`session` 含 `completedEpochs`、`finalCommitId`、`barriers[]`；每条 trace 的键是 `id`、`epoch`、
`status`、`commitId`、`commitServerTick`、`localArriveTick`、`localCommitTick`、`durationMs`、
`missingParticipants`。v2 的步骤在 v1 步骤基础上增加 `tickClock`（`client`/`server`/`none`）、
`startServerEpoch`、`endServerEpoch`、`barrierId`；带 `barrierId` 的步骤必须使用 wall clock，
即 `tickClock == none`。

`participant` 的 PASS 条件比 v1 更严：

- `terminalState == completed`、`cleanupStatus == completed`、`result.failure == null`；
- 步骤非空且全部 PASS，每个 barrier 恰好对应一个 `barrierId` 相同的步骤；
- `session.finalCommitId` 非空，`session.barriers` 非空且按 epoch 连续、全部 PASS，每条 PASS trace
  都必须有 `commitId`、`commitServerTick`、`localArriveTick`、`localCommitTick`；
- `rosterDigest` 非空，`reportOrigin == game_host`，`backend == selectedBackend`；
- 客户端 `playerUuid` 必须已绑定；服务端 `fixture.status == loaded` 且 id/sha256/copyRelativePath 齐全；
- 独立验证（`candidate=false`）时还要求 `processExitCode == 0` 且 `processTermination == normal_exit`。

`topology` 顶层键：

`schemaVersion`、`reportType`（固定 `topology`）、`runId`、`topologyRunId`、`requestedTestId`、`testId`、
`className`、`tags`、`requestedTopology`（固定 `dedicated`）、`requestedClientCount`、`clientMode`、
`selectionReason`、`manifestDigest`、`protocolVersion`、`rosterDigest`、`expectedParticipants`、`fixture`、
`startedAt`、`durationMs`、`status`、`exitCode`、`terminalState`、`finalCommitId`、
`participantReports`、`expectedCount`、`passedCount`、`failedCount`、`missingCount`、`notStartedCount`、
`failure`。

`participantReports[]` 的键是 `participant`、`backend`、`schemaVersion`（必须为 2）、`reportPath`、
`status`、`exitCode`、`processExitCode`、`terminalState`、`reportOrigin`。

`topology` 的 PASS 条件：全部参与者 PASS、`missingCount == 0`、`notStartedCount == 0`、
`failure == null`、`terminalState == completed`；`rosterDigest` 必须等于按 `id=uuid`
（服务端 uuid 记 `-`）逐行拼接后的 SHA-256；`finalCommitId` 非空；
每个 epoch 的 `commitId` 与 `commitServerTick` 在所有参与者之间完全一致。

`aggregate` 顶层键：

`schemaVersion`、`reportType`（固定 `aggregate`）、`runId`、`startedAt`、`durationMs`、`status`、
`exitCode`、`totalCount`、`passedCount`、`failedCount`、`notRunCount`、`failure`、
`requestedTopology`、`requestedClientCount`、`clientMode`、`topologyReports`。

`topologyReports[]` 的键是 `testId`、`topologyRunId`、`reportPath`、`status`、`exitCode`、`terminalState`。
PASS 条件：`topologyReports` 非空、全部 topology PASS、`failure == null`；空计划必须带预检 failure，
否则 schema 校验失败。

### 报告校验器

仓库内独立验证脚本位于 `modules/gradle-plugin/src/test/resources/verify-testkit-report.py`。
它不依赖 Gradle 或 Java，只按 schema 重新读取文件和图片：

```bash
python3 modules/gradle-plugin/src/test/resources/verify-testkit-report.py \
    build/reports/lattice-test/<runId>/summary.json \
    --status PASS \
    --screenshot
```

| 参数 | 作用 |
| --- | --- |
| 位置参数 `summary` | aggregate summary 路径 |
| `--status PASS\|FAIL` | 必填，断言 summary 的状态与退出码 |
| `--root <dir>` | 解析相对 `reportPath` 的根目录，缺省由脚本位置推导（`Path(__file__).resolve().parents[2]`）；验证 schema v1 时通常应显式指向仓库根 |
| `--schema 1\|2` | 断言 schema 版本；省略时按文件内容分派 |
| `--screenshot` | 检查 `captureStatus=success` 的截图文件存在、是 PNG，且宽高与报告一致 |
| `--failure-expected <text>` | 要求报告中至少有一个 failure 的 `expected` 等于该文本 |
| `--failure-actual <text>` | 与 `--failure-expected` 配对使用的 `actual` |

成功时打印一行 JSON 摘要并以 0 退出；任何断言失败打印 `{"valid": false, "error": ...}` 并以 1 退出。
schema v1 会逐个打开 `executionReports` 引用的报告并核对重复引用、计数与引用字段一致性；
schema v2 交给 `aggregate2` 逐层校验 topology 与 participant。

## 报告目录与执行规则

单实例报告：

```text
build/reports/lattice-test/<runId>/summary.json
build/reports/lattice-test/<runId>/<testIdSlug>/<backendSlug>/report.json
build/reports/lattice-test/<runId>/<testIdSlug>/<backendSlug>/screenshots/
```

隔离游戏目录是 `build/lattice-test/runs/<runId>/<testIdSlug>/<backendSlug>/game`。
slug 规则：转小写，非 `[a-z0-9]` 连续段替换成 `_`，去掉首尾下划线，空结果记为 `unnamed`。

多人报告：

```text
build/reports/lattice-test/<runId>/summary.json
build/reports/lattice-test/<runId>/<testIdSlug>/<topologyRunId>/topology-report.json
build/reports/lattice-test/<runId>/<testIdSlug>/<topologyRunId>/participants/<role>/report.json
build/testkit-mp/<runId>/run.json
```

`<role>` 中的冒号被替换成 `-`，例如 `server-0`、`client-1`。

执行规则：

- 单实例每次最多启动一个测试/后端组合；`-Pbackend=all` 会串行跑完声明的全部后端。
- 编译失败、manifest 缺失或重复、选择器无效、fixture 预检失败都不启动游戏，但仍写合法 aggregate；
  这些情况没有 execution 报告时，`notRunCount` 反映未启动项。
- wrapper 有 1200 秒 wall-clock 上限；超时生成 `watchdog_terminated` 合成报告。
- 报告先写临时文件再 `ATOMIC_MOVE` 替换；校验失败的原文件保留为 `report.invalid.json`。
- summary 中任一 execution 不是 PASS，任务以 `GradleException` 失败，退出码为 1。
- 测试控制台行 `TEST_STEP ...`、`TEST_PASS` / `TEST_FAIL ... report=<path>` 用于快速定位，正式判定以报告为准。
