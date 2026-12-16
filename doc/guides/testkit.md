# Testkit 游戏内测试

Testkit 在真实 Minecraft 里跑测试并写出严格报告：单实例形态用一个 headless 或 windowed 客户端加集成服务端（schema v1）；多人形态用一个 dedicated 服务端加 N 个真实客户端（schema v2）。截图只是证据，不做像素比对。

## 最短路径

模块应用 `builder.lattice.testkit` 插件后会得到 `inGameTest` 源集和 `runInGameTests` 任务。测试源码放在 `src/inGameTest/java`，存档夹具放在 `src/inGameTest/fixtures/<fixtureId>/`。仓库内的接线参考 `modules/library/build.gradle`：

```groovy
plugins { id 'builder.lattice.testkit' /* 以及 NeoForge / java 等插件 */ }
dependencies {
    inGameTestAnnotationProcessor project(path: ':modules:testkit', configuration: 'testkitProcessor')
}
```

独立 composite 消费者需在 `settings.gradle` 把 `cn.kycraft.lattice:testkit` 替换到 `:modules:testkit`，并自行提供 `inGameTestCompileOnly 'cn.kycraft.lattice:testkit:1.0.0'`、处理器依赖，以及让 testkit 运行时进入测试 mod/classpath；非 composite 发布目前没有独立的 processor Maven 发布，别假定它自动存在。注解处理器在编译期生成 `META-INF/lattice/test-manifest-v1.json`，清单缺失或与注解不一致会在启动前失败。

一条测试类继承 `LatticeTestCase`，带 `@LatticeTest`：

```java
package test.lattice.modelling.testkit;

import cn.kycraft.lattice.testkit.*;

@LatticeTest(
        id = "my-shovel-on-grass",
        tags = {"vanilla", "interaction"},
        fixtureId = "vanilla-flat-v1",
        backends = {ExecutionEnvironment.HEADLESS_CLIENT, ExecutionEnvironment.WINDOWED_CLIENT},
        requires = {
                TestCapability.SAVE_LOADING, TestCapability.WORLD_TICK, TestCapability.PLAYER_MOVEMENT,
                TestCapability.PLAYER_STATE, TestCapability.CLIENT_INPUT, TestCapability.SERVER_INTERACTION,
                TestCapability.SERVER_READ, TestCapability.CLIENT_RENDERING
        })
public final class MyShovelTest extends LatticeTestCase {
    private static final BlockPos GRASS = new BlockPos(0, -61, 0);
    private static final Vec3 ABOVE_GRASS = new Vec3(0.5, -60.0, 0.5);

    @Override
    protected void execute(TestContext context) throws Exception {
        SaveRef save = context.fixtureRef().orElseThrow(() -> new IllegalStateException("fixture was not supplied"));
        step("load-fixture", 40, () -> world().loadFromSave(save));
        step("move-with-input", 100, () -> {
            Vec3 before = player().selfPos();
            player().moveToward(new Vec3(1.0, 0.0, 0.0));
            try {
                for (int tick = 0; tick < 16; tick++) world().tick();
            } finally {
                player().stopMoving();
            }
            Vec3 after = player().selfPos();
            assertTrue("input-moved-player", after.x() - before.x() > 0.01);
            return after;
        });
        step("teleport-and-give-item", 40, () -> {
            player().teleportTo(ABOVE_GRASS);
            int slot = player().getItem(ItemId.of("minecraft:iron_shovel"), 1);
            player().selectSlot(slot);
            return player().selfPos();
        });
        step("use-on-grass", 40, () -> {
            player().useItemOn(GRASS);
            return null;
        });
        step("assert-block-data", 40, () -> {
            BlockDataSnapshot after = world().getBlockData(GRASS);
            assertEquals("shovel-changed-grass-to-path", "minecraft:dirt_path", after.blockId());
            return after;
        });
        step("record-coverage-gap", 20, () -> {
            context.reportHandle().note("coverageGap",
                    "server-direct useItemOn does not cover client prediction or rollback");
            return null;
        });
        step("capture", 40, () -> capture("after-dirt-path"));
    }
}
```

新 id 必须写进夹具 `fixture.json` 的 `allowedTestIds`，测试的每个 tag 都必须在 `allowedTags` 里。仓库里已经跑通的对应测试是 `vanilla-shovel-on-grass`（`VanillaShovelOnGrassTest`）。

```bash
./gradlew :modules:library:compileInGameTestJava
./gradlew :modules:library:runInGameTests \
  -PtestId=my-shovel-on-grass -Pbackend=headless_client \
  --no-configuration-cache --no-daemon --console=plain
```

`-PtestId`、`-PtestClass`、`-PtestTag` 必须恰好给一个。省略 `-Pbackend` 时选声明里的第一个后端；`-Pbackend=headless_client|windowed_client|all` 可显式指定或展开全部声明后端；`gametest` 在 MVP 中不可用。多人测试用 `-Ptopology=dedicated`，不要与 `-Pbackend` 混用。

作者不用给测试方法加 `@RequiresCapability`：它标注在 `world()`、`player()` 等门面方法上，运行时能力守卫同时核对「测试注解声明的 `requires`」和「后端实际提供的 `capabilities`」。作者要做的就是在 `@LatticeTest(requires = ...)` 里写全用到的能力；漏声明会抛 `CAPABILITY_NOT_AVAILABLE`。每个动作和断言都必须放在 `step(id, timeoutTicks, action)` 里，不支持嵌套 step，`timeoutTicks` 必须为正，`id` 不能为空。

## 准备存档

夹具目录结构：

```text
modules/<module>/src/inGameTest/fixtures/<fixtureId>/
  fixture.json
  world.zip          # 或者 relativePath 指向的文件
```

`fixture.json` 是 schema v1 严格闭集，必填这些键：

| 字段 | 说明 |
| --- | --- |
| `schemaVersion` | 固定为 `1` |
| `id` | 必须等于夹具目录名和测试的 `fixtureId` |
| `relativePath` | 夹具目录内的存档压缩包，不能含 `..` 或反斜杠，路径中不能有符号链接 |
| `sha256` | 压缩包字节的 64 位小写 SHA-256 |
| `minecraftVersion` | 必须等于构建的 `minecraft_version` 属性 |
| `dataVersion` | 存档 `level.dat` 的 `DataVersion`，加载就绪后再核对 |
| `dimensions` | 至少一个维度 id；就绪后与实际加载的全部维度集合严格比较 |
| `allowedTestIds` | 必须包含测试 id |
| `allowedTags` | 必须包含测试声明的全部 tag |
| `experimentalSettings` | 布尔值（必填，只校验类型） |
| `source`、`license` | 非空来源和许可说明 |

压缩包根目录必须有 `level.dat`，禁止 Zip 符号链接、绝对路径、`..` 路径、反斜杠、重复条目和 ZIP64 布局。**主档永远只读**：每次执行都会复制到独立目录，不修改源 ZIP。单实例副本位于 `build/lattice-test/runs/<runId>/<testIdSlug>/<backend>/game/saves/lattice_<fixtureSlug>_<runId8>`，并通过 Quick Play 打开；`world().loadFromSave(save)` 只校验当前副本和传入的 `SaveRef`，不能切换存档（否则 `FixtureSwitchNotSupported`）。多人形态把副本放在 `build/testkit-mp/<runId>/<topologyRunId>/server-0/game/worlds/fixture`，客户端不持有夹具（报告里 `fixture.not_used`）。

实际坑：仓库的 `vanilla-flat-v1` 平坦世界地表是 **y = -61**（草方块在 -61，玩家脚部在 -60），不是常见的 y = 64。照搬设计示例坐标会把玩家放到悬空位置并被服务器踢出；做新夹具时先确认自己的地表高度，并在测试里用受控坐标。夹具也被所有测试共享，不要依赖上一次运行在副本里留下的方块或玩家状态；需要不同初始状态就新建夹具或让测试自己准备。

## 两种形态

### 单实例：加载存档 → 输入移动 / 给物品 → 对方块使用 → 断言 → 截图

上面的 `MyShovelTest` 就是完整例子。每个门面方法在 `TestWorld` / `TestPlayer` 上，对应的能力守卫如下：

- `world().loadFromSave(save)`：`SAVE_LOADING`，在独立副本上校验并加载已预载的世界。
- `player().moveToward(direction)` / `player().stopMoving()` / `world().tick()`：`CLIENT_INPUT`、`PLAYER_STATE`、`WORLD_TICK`、`PLAYER_MOVEMENT` 中的相应组合；`moveToward` 只在当前朝向按下移动键，本身不寻路，必须自己 tick 并 `finally` 停止输入。`player().teleportTo(pos)` 是位置校正，不是输入路径。
- `player().getItem(ItemId.of("minecraft:iron_shovel"), 1)` 找第一个空快捷栏槽写入并返回槽号（满栏报 `HOTBAR_FULL`），`selectSlot(slot)` 选为主手；两者需要 `PLAYER_STATE`。
- `player().useItemOn(pos)`：`SERVER_INTERACTION`，在集成服务端直接调用 `ServerPlayerGameMode.useItemOn`，不经过客户端预测；它还会自动写一条 `SERVER_DIRECT_USE_ITEM_ON` note，`omittedCoverage` 为 `CLIENT_BLOCK_PREDICTION`、`CLIENT_OS_INPUT`、`REAL_USE_ITEM_ON_PACKET_SEQUENCE`。`useItem`、`attack`、`interactEntity` 同样自动记下对应缺口；`breakBlock` 没有自动 note。
- `world().getBlockData(pos)`：`SERVER_READ`，经内置 `testkit.block` 查询在服务端 tick 边界读取 `BlockDataSnapshot`（`blockId`、排序后的 `properties`、可空 `blockEntityData`）。自定义领域读取用 `world().onServerRead(ServerReadQuery.domain(adapterId, query), timeoutTicks)`，需要消费者注册 `TestReadAdapter`。
- `capture(name)`：`CLIENT_RENDERING`，必须在 step 内调用。它只把 PNG 写到报告目录的 `screenshots/` 并记录元数据（步骤名、UTC 时间、客户端 tick、分辨率、玩家位置与旋转）；不做图像比对，失败只产生 `SCREENSHOT_FAILED` note 且不改变逻辑 PASS/FAIL。一次执行只保留第一张截图；如果失败时还没有截图，执行器会尝试自动截首张失败步骤。

### 多人：声明拓扑 → 服务端放方块 → 客户端观察 → 潜行同步

多人测试继承 `LatticeMultiplayerTestCase`，用 `@LatticeMultiplayerTest` 声明固定 roster（1 个 dedicated server + 恰好 `clients` 个客户端）、每个参与者的显式能力和屏障名。`participants` 中的 `ParticipantId` 为 `server:0`、`client:0`、`client:1`……。

```java
package test.lattice.modelling;

import cn.kycraft.lattice.testkit.*;
import java.time.Duration;
import static cn.kycraft.lattice.testkit.ParticipantRole.*;
import static cn.kycraft.lattice.testkit.ParticipantCapability.*;

@LatticeMultiplayerTest(
        id = "my-mp-block-and-sneak",
        fixtureId = "vanilla-flat-v1",
        clients = 2,
        tags = {"vanilla", "multiplayer-sync"},
        participants = {
                @Participant(role = SERVER, index = 0,
                        requires = {WORLD_TICK, SAVE_LOADING, SERVER_FIXTURE_CONTROL, NETWORK_BARRIER}),
                @Participant(role = CLIENT, index = 0,
                        requires = {WORLD_TICK, PLAYER_STATE, CLIENT_INPUT, CLIENT_WORLD_READ, NETWORK_BARRIER}),
                @Participant(role = CLIENT, index = 1,
                        requires = {WORLD_TICK, CLIENT_WORLD_READ, NETWORK_BARRIER})
        },
        barriers = {"setup", "baseline", "block-observed", "crouched", "restored"})
public final class MyMultiplayerSyncTest extends LatticeMultiplayerTestCase {
    private static final ParticipantId S = ParticipantId.server(0);
    private static final ParticipantId A = ParticipantId.client(0);
    private static final ParticipantId B = ParticipantId.client(1);
    private static final BlockPos Q = new BlockPos(0, -61, 0);   // grass
    private static final BlockPos P = new BlockPos(0, -60, 0);   // becomes stone
    private static final Vec3 POS_A = new Vec3(0.5, -60.0, 2.5);
    private static final Vec3 POS_B = new Vec3(2.5, -60.0, 0.5);

    @Override
    protected void execute(ParticipantContext ctx) throws Exception {
        if (ctx.participant().equals(S)) {
            ctx.player(A).teleportTo(POS_A);
            ctx.player(B).teleportTo(POS_B);
            int slot = ctx.player(A).getItem(ItemId.of("minecraft:stone"), 1);
            ctx.player(A).selectSlot(slot);
        }
        ctx.session().barrier("setup", Duration.ofSeconds(60));

        if (!ctx.participant().equals(S)) {
            ctx.clientWorld().awaitBlock(Q, b -> b.blockId().equals("minecraft:grass_block"), 80, 3);
            var before = ctx.clientWorld().awaitBlock(P, b -> b.blockId().equals("minecraft:air"), 80, 3);
            requireLocal(before.sourceParticipant(), before.worldKind(), ctx.participant());
            if (ctx.participant().equals(A)) {
                ctx.clientWorld().player(A).await(p -> near(p.position(), POS_A)
                        && p.mainHandItemId().equals("minecraft:stone") && p.mainHandCount() > 0, 80, 3);
            }
        }
        ctx.session().barrier("baseline", Duration.ofSeconds(60));

        if (ctx.participant().equals(S)) {
            ctx.player(A).useItemOn(Q); // server places stone at P
        } else {
            var after = ctx.clientWorld().awaitBlock(P, b -> b.blockId().equals("minecraft:stone"), 80, 3);
            requireLocal(after.sourceParticipant(), after.worldKind(), ctx.participant());
        }
        ctx.session().barrier("block-observed", Duration.ofSeconds(60));

        if (ctx.participant().equals(A)) {
            ctx.player().sneak(true);
            ctx.clientWorld().player(A).await(MyMultiplayerSyncTest::crouched, 80, 3);
        } else if (ctx.participant().equals(B)) {
            var crouched = ctx.clientWorld().player(A).await(MyMultiplayerSyncTest::crouched, 80, 3);
            requireLocal(crouched.sourceParticipant(), crouched.worldKind(), B);
        }
        ctx.session().barrier("crouched", Duration.ofSeconds(60));

        if (ctx.participant().equals(A)) ctx.player().sneak(false);
        if (!ctx.participant().equals(S)) {
            ctx.clientWorld().player(A).await(MyMultiplayerSyncTest::standing, 80, 3);
        }
        ctx.session().barrier("restored", Duration.ofSeconds(60));
    }

    @Override
    protected void cleanup(ParticipantContext ctx) throws Exception {
        if (ctx.participant().equals(A)) ctx.player().sneak(false);
    }

    private static boolean standing(ClientPlayerSnapshot p) {
        return !p.shiftKeyDown() && p.pose().equals("STANDING");
    }
    private static boolean crouched(ClientPlayerSnapshot p) {
        return p.shiftKeyDown() && p.pose().equals("CROUCHING");
    }
    private static boolean near(Vec3 actual, Vec3 expected) {
        return Math.abs(actual.x() - expected.x()) < 0.05
                && Math.abs(actual.y() - expected.y()) < 0.05
                && Math.abs(actual.z() - expected.z()) < 0.05;
    }
    private static void requireLocal(ParticipantId actual, String worldKind, ParticipantId expected) {
        if (!actual.equals(expected) || !worldKind.equals("client"))
            throw new AssertionError("CLIENT_LOCAL_OBSERVATION_REQUIRED");
    }
}
```

所有参与者执行同一个 `execute` 方法，用 `ctx.participant()` 分支；每个声明的 barrier 都必须被全员按声明顺序调用，否则 PASS 校验会失败（`session.barriers` 必须逐项完成）。能力由角色策略决定：服务端只能声明 `WORLD_TICK`、`SAVE_LOADING`、`SERVER_READ`、`SERVER_FIXTURE_CONTROL`、`NETWORK_BARRIER`；客户端只能声明 `WORLD_TICK`、`PLAYER_STATE`、`CLIENT_RENDERING`、`CLIENT_INPUT`、`CLIENT_WORLD_READ`、`NETWORK_BARRIER`。声明角色不可用的能力会在启动前被拒（例如服务端声明 `CLIENT_WORLD_READ`）。客户端只能控制自己的 `ctx.player()`；`ctx.player(otherId)` 只有服务端可用，未知参与者报 `UNKNOWN_PARTICIPANT`，客户端控制远端玩家报 `ROLE_API_NOT_AVAILABLE`。

这个例子由服务端直接代玩家 A 放方块，验证的是服务端权威变化复制到各客户端；真实用例 `MultiplayerBlockSyncTest` 改为让 A 客户端调用 `ctx.player().useItemOn(Q)`，多覆盖了原版客户端预测与发包路径。两种写法都不等于完整覆盖客户端预测/回滚链路，报告与提交说明里要写清这个边界。

为什么客户端断言必须读自己的 `ClientLevel`：`ctx.clientWorld()` 只在观察者自己的客户端世界里采样，快照带 `sourceParticipant`、`worldKind=client`、`dimension`、`sampleTick`，不返回服务端状态。远端玩家的实体姿态、方块更新都是异步复制过来的；只有观察者本地世界读到的变化才能证明该玩家真的看到了同步，也才抓得到丢包或回滚。用 `requireLocal(...)` 再核对快照确实来自当前参与者，可以防止把服务端状态或别处快照当成客户端观测。

为什么等待要连续 tick 稳定：`awaitBlock` / `player(...).await` 的签名是 `（条件，tickBudget，stableTicks）`，要求同一条件在**连续且不重复**的客户端 tick 上成立，且 `stableValue` 相等达到 `stableTicks` 次（默认重载为 3）。单次命中不算通过，中途 miss 会清零重新计数，`tickBudget` 用完会抛 `ClientObservationTimeout`，其 `actual` 带 `lastObserved`、`lastTick`、`waitedTicks`、`budgetTicks`、`stableTicks`、`consecutiveTicks`、`reason`。这样排除了瞬时命中后又被原版包回滚、或只在一个 tick 碰巧采样到的情况。预算 `stableTicks >= 2` 且 `tickBudget >= stableTicks`，不满足会直接报参数错误。

```bash
./gradlew :modules:library:runInGameTests \
  -Ptopology=dedicated -PtestId=my-mp-block-and-sneak \
  -Pclients=2 -PclientMode=headless_client -PlatticeRendererMods=false \
  --no-configuration-cache --no-daemon --console=plain
```

`-Ptopology=dedicated` 与 `-Pbackend` 互斥；选择器同样只能给一个；如果传了 `-Pclients`，必须等于测试声明的 `clients`（否则 `CLIENT_COUNT_MISMATCH`）；`-PclientMode` 默认 `headless_client`，可选 `windowed_client`。仓库现成的多人正例 id 是 `mp-block-sync` 和 `mp-sneak-sync`。

## 断言与证据

- **step 预算**：`step(id, timeoutTicks, action)` 同时受游戏 tick 预算和 wall-clock 超时约束（上限取 `timeoutTicks * 250 ms` 与至少 5 秒）。超时会中断执行线程，若动作仍不返回会以 `Runtime.halt(124)` 强停；单步超时记为 `TIMEOUT`。不要在 step 里 `sleep` 或无限等待，用有界 `world().tick()` 循环或多人 `await`。`world().onServerRead` 的超时会被限制在当前 step 剩余预算内。
- **执行预算**：`prepare + execute + cleanup` 整个生命周期有 600 秒 wall watchdog，cleanup 固定最多 5 秒；世界就绪最多 360 秒；每个 Gradle wrapper 子调用最多 1200 秒。失败报告里 `terminalState` 为 `watchdog_terminated` 时先看是哪个阶段超时。
- **断言**：用 `assertTrue(label, condition)` 和 `assertEquals(label, expected, actual)`。失败会被记录到 step 的 `expected` / `actual` 与 `failure`，必须至少有一个 step 且全部 PASS 才算通过；空测试会报 `EMPTY_TEST`。
- **证据**：`capture` 只提供截图证据，不参与判定；报告只保留第一张截图和元数据。多人 participant 门面目前没有截图接口，客户端渲染能力主要用于单实例截图。
- **notes**：单实例直接调用 `useItemOn` 等会由 testkit 自动写 `SERVER_DIRECT_*` note，明确列出未覆盖的客户端预测、OS 输入和真实包序列；自定义补充用 `context.reportHandle().note("coverageGap", "server-direct useItemOn does not cover client prediction or rollback")`。它生成 `TEST_NOTE`，`message` 为 `key=value`，`omittedCoverage` 是空数组，所以覆盖缺口要写进值文本里。note 不影响 PASS/FAIL，也不能代替断言。

## 跑与看结果

单实例：

```text
build/reports/lattice-test/<runId>/summary.json                          # schema v1 aggregate
build/reports/lattice-test/<runId>/<testIdSlug>/<backend>/report.json   # schema v1 execution
build/reports/lattice-test/<runId>/<testIdSlug>/<backend>/screenshots/   # capture 的 PNG
```

多人：

```text
build/reports/lattice-test/<runId>/summary.json                                      # schema v2 aggregate
build/reports/lattice-test/<runId>/<testIdSlug>/<topologyRunId>/topology-report.json # schema v2 topology
build/reports/lattice-test/<runId>/<testIdSlug>/<topologyRunId>/participants/<role>-<index>/report.json
build/testkit-mp/<runId>/<topologyRunId>/                                          # 原始 stdout、launch、进程观察
```

Gradle 任务只有在所有计划项都合法 PASS 时才退出 0；单实例失败抛 `GradleException` 并给出 `summary.json` 路径，多人失败抛 `GradleException` 并给出 `build/testkit-mp/<runId>/run.json` 路径（同时控制台打印 `TESTKIT_MP_RUN`，`summary.json` 在 `build/reports/lattice-test/<runId>/`）。`summary.json` 是运行级汇总，不要只看顶层的 `status`：

- 单实例 `summary.json` 的 `executionReports[]` 指向每个 `report.json`，含 `status`、`exitCode`、`processExitCode`、`terminalState`；`totalCount`/`passedCount`/`failedCount`/`notRunCount` 由引用报告重算，`notRunCount` 是 `not_started` 失败项的子集。
- 多人 `summary.json` 的 `topologyReports[]` 指向 `topology-report.json`；topology 里有 `expectedCount`、`passedCount`、`failedCount`、`missingCount`、`notStartedCount`、`participantReports[]` 和 `failure`。失败时先看 `failure.originParticipant` 找出根因参与者；其他参与者常是被连带取消的 `peer_aborted`。
- 每份 execution/participant 报告里有 `status`、`terminalState`、`exitCode`、`processExitCode`、`processTermination`、`cleanupStatus`、`summary`（`stepCount`、`passedSteps`、`failedSteps`、`timedOutSteps`、`cancelledSteps`、`firstFailedStepId`）、`result.steps[]`、`result.failure`、`screenshots`、`notes`。步骤里有 `status`、`movementMode`（`input`/`teleport`/`none`）、`startTick`/`endTick`、`expected`/`actual`、`failure`；`requestedPos`/`serverReceivedPos`/`actualPos` 记录移动证据。
- 报告是严格闭集 JSON，schema v1 与 v2 不能混读，也别手改；schema 不合法的原件会被保留为 `report.invalid.json`，PASS 候选之后进程崩溃会把原件保留为 `report.pre-crash.json`。

失败排查顺序：

1. 看 `terminalState`：`completed` 表示测试体跑过（问题在 step/断言）；`preflight_rejected` 在启动前失败；`launch_failed` 是宿主/世界就绪或启动失败；`watchdog_terminated` 是超时强停；`process_crashed` 表示报告写完后进程非零退出；`report_validation_failed` 表示报告本身不合法。多人还有 `peer_aborted`、`session_failed`。
2. 看 `result.failure`（或 participant 的 `result.failure`）里的 `phase`、`code`、`message`，再看 `expected`/`actual`。步骤断言失败通常是 `phase=step`、`code=TEST_FAILURE` 或带具体前缀的测试失败码；失败步骤的 `result.steps[].failure` 也有同样的字段。
3. 看 `summary.firstFailedStepId` 和对应 step 的 `actual`；多人再看 `topology-report.json` 的 `failure.originParticipant`、`missingCount`、`notStartedCount`，以及各 participant 的 `terminalState`/`processTermination`。
4. 需要独立复核时检查 `notes` 和原始日志：单实例 summary 的 `consoleLogPath`/`clientLogPath` 为 `null`；多人 participant 目录会复制 `console.log` 与客户端的 `client.log`，原始输出在 `build/testkit-mp/`。

## 常见失败

- **存档缺失或 hash 不符**：在启动游戏前就失败，`terminalState=preflight_rejected`，`result.failure.phase=fixture_preflight`，`code=fixture_preflight_failed`，`fixture.status=failed`，`processTermination=not_started`，没有 step。`failure.message` 会给出统一模板，例如 `fixture=<id> stage=preflight expected=sha256:<hash> actual=sha256:<actual> cause=SHA-256 mismatch`；目录或 `fixture.json` 缺失、`allowedTestIds`/`allowedTags` 不含当前测试、`minecraftVersion` 不符、ZIP 缺根 `level.dat` 或含非法条目也走这里。改了 `world.zip` 必须同步更新 `sha256`；不要靠改主档绕过。
- **`BackupConfirmScreen` 没自动确认导致超时**：世界启动时如果出现备份确认页，宿主会自动找唯一的 `selectWorld.backupJoinConfirmButton` 按钮并按下，等待最多 5 秒离开该页；按钮不是恰好一个报 `BACKUP_CONFIRM_BUTTON_INVALID`，按下后 5 秒还在该页报 `BACKUP_CONFIRM_NOT_DISMISSED`，360 秒内没就绪报 `WORLD_READY_TIMEOUT`，这些都属于 `phase=world_ready` 的启动失败（`terminalState=launch_failed`）。长时卡在这里常见原因是窗口/屏幕被锁、游戏还没完成资源加载、或资源包改了该翻译键；先看游戏日志和是否真的停在欢迎/备份界面，再查夹具 `experimentalSettings` 与版本是否触发确认页。夹具世界就绪时还会核对实际世界目录、`level.dat`、`DataVersion` 和维度集合，不符分别报 `FIXTURE_WORLD_PATH_MISMATCH`、`FIXTURE_LEVEL_DAT_MISSING`、`FIXTURE_DATA_VERSION_MISMATCH`、`FIXTURE_DIMENSIONS_MISMATCH`。
- **提交子构建里 Iris/Sodium 被关闭**：`modules/library/build.gradle` 在存在 `lattice.test.id` 或测试选择器时默认把 `latticeRendererMods` 设为 `false`，所以 `runInGameTests` 启动的子构建默认不加载 Iris/Sodium；显式 `-PlatticeRendererMods=true` 优先并被 `runInGameTests` 转发。报告 `notes` 会写 `RENDERER_MODS_DISABLED` 或 `RENDERER_MODS_ENABLED`，并带 `omittedCoverage: ["Sodium/Iris 渲染链路未覆盖"]`；即使显示 enabled，这条 MVP 链路也没有验证生产 Sodium/Iris 渲染组合。通用 testkit 插件不认识这个属性，它是 consumer（library）自己的开关。做渲染相关验收时不要默认以为它们已加载，需要的话显式打开并准备兼容的 Iris/Sodium JAR；不相关测试保持关闭以减少启动失败面。
- **`walkTo` 不存在**：`TestPlayer` 没有 `walkTo` 或寻路方法。定位用 `teleportTo(Vec3)`；测试输入移动用 `moveToward(Vec3)` + `world().tick()` 循环 + `finally { player().stopMoving(); }`，需要朝向时用 `lookAt(BlockPos)`。`moveToward` 只按当前朝向驱动移动键，不会绕障碍；玩家位置变化在报告中对应 `movementMode=teleport` 或 `input`。编译报 `walkTo` 不存在是预期行为，不是缺依赖。
- **客户端与服务端状态不同步**：按这个顺序排查，不要用服务端快照把客户端断言改绿：
  1. 在 `topology-report.json` 找 `failure.originParticipant` 和 `participantReports[]`；先看根因 participant 的 step，别先看被 `peer_aborted` 的其他成员。
  2. 看失败 step 的 `actual`。如果是 `ClientObservationTimeout`，里面有 `sourceParticipant`（必须等于观察者自己）、`worldKind=client`、`lastObserved`、`lastTick`、`waitedTicks`/`budgetTicks`、`stableTicks`/`consecutiveTicks`、`reason`；`lastObserved` 仍是旧值说明更新没到或被丢，`reason=tick_budget_exhausted` 说明预算耗尽，`wall_clock_limit` 是墙钟兜底。
  3. 核对观察动作确实来自该客户端自己的 `ctx.clientWorld()`，并且 `requireLocal(...)` 检查通过；服务端读状态、或另一个参与者的快照都不能证明这个客户端看到了变化。
  4. 核对前置条件：对应 client 的区块是否已加载（未加载报 `CLIENT_CHUNK_NOT_LOADED`）、玩家是否已 teleport 到可达位置并拿到/选中物品、维度是否一致、`setup`/`baseline` 等 barrier 是否全员按序通过。没有任何一方收到更新时，先查服务端动作步骤是否真的执行并且 PASS。
  5. 确认 `-Pclients` 与声明一致，且各参与者能力声明覆盖了使用的门面；`CLIENT_WORLD_READ` 只允许客户端声明，`SERVER_*` 能力只在服务端。修正同步链或把观察预算调到合理值，而不是在测试里 sleep 或直接读服务端状态。
