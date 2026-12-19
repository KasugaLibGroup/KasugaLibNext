# Testkit：两种执行形态、线程桥与多人屏障

testkit 要回答的不是「怎么在 JVM 里跑个断言」，而是「一个测试如何拥有游戏时间、如何证明自己看到的确实是游戏自身的结果」。
为此它提供两种执行形态：**单实例**（一个客户端 JVM 加内置集成服务端，报告 schema v1）和**多人**（一个 dedicated server 加 N 个真实客户端，报告 schema v2）。
两种形态共用同一套跨线程桥和 tick 预算语义，但证据来源、拓扑和判定方式不同。

## 它解决的问题

| 业务需求 | 系统机制 | 可见结果 |
|---|---|---|
| 测试需要按游戏 tick 推进，而不是按墙钟 sleep | `ThreadBridgeRuntime` 把回调排进目标 tick 队列，超时按 tick 与墙钟双计 | 结果不随机器负载漂移 |
| 同一个用例既要在集成服务端上快速跑，又要在真实专用服上验证 | 单实例 `ClientServerBackend` 与多人 `MultiplayerRuntime` 两条宿主路径 | 快路径与真拓扑各有一套报告 |
| 客户端和服务端代码必须停在同一点比较状态 | 多人屏障 `Arrive → Commit → CommitSeen → Advance` | 每个参与者都在同一 epoch 上被释放 |
| 进程崩溃、断连、tick 停滞要立刻失败，而不是等满超时 | 心跳、脉冲、连接钩子、launcher 观测四条独立通道 | 失败原因直接指向具体参与者 |
| 通过必须能被独立复核 | 每台游戏宿主写自己的报告，launcher 只校验与合成 | `PASS` 不是某个进程的一面之词 |

## 两种执行形态

| 维度 | 单实例（schema v1） | 多人（schema v2） |
|---|---|---|
| 拓扑 | 一个客户端 JVM，内置集成服务端与其同进程 | 一个 dedicated server 加 N 个客户端 JVM |
| 入口 | `TestkitMod` 在 `FMLLoadCompleteEvent` 调用 `TestProcessHost.arm()` | `MultiplayerMod` 在 `FMLLoadCompleteEvent` 调用 `MultiplayerRuntime.arm()` |
| 触发条件 | 系统属性 `lattice.test.*` 存在 | 系统属性 `lattice.mp.topologyRunId` 存在 |
| 连接 | 内存连接，无真实登录 | 真实 TCP，`127.0.0.1:port`，`online-mode=false` |
| 报告 | `report.json`（execution）+ `summary.json`（aggregate） | 每参与者 `report.json` + `topology-report.json` + `summary.json` |
| 编排者 | `GradleTestTask` | `MultiplayerExecution` |

### 单实例：一个客户端 JVM 加内置集成服务端

`TestProcessHost` 是客户端事件的唯一所有者。它先由系统属性构造 `TestLaunchConfig`，再在每次客户端 tick 后检查就绪条件：
客户端世界和玩家存在、集成服务端存在、服务端侧已有对应 `ServerPlayer`、两侧世界非空、没有界面与 overlay。
就绪后它先完成 fixture 校验，再在独立线程 `lattice-test-runner` 上启动 `TestRunner`，并在同一时刻为这个线程装上 `TestLifecycleWatchdog`。
进程退出码就是测试结论：`TestRunner` 写报告，宿主 `System.exit(exit)`。

有三个容易被忽略但必须存在的动作：

- **备份确认**：`quickPlay` 进入未备份世界时原版会弹出 `BackupConfirmScreen`，宿主只识别唯一一个 `selectWorld.backupJoinConfirmButton`，按下后 5 秒内必须离开该界面，否则按 `WORLD_READY` 失败。
- **fixture 校验**：世界目录的真实路径、`level.dat` 的 `DataVersion`、维度集合三项都必须与启动参数一致；不一致直接失败，不给测试体任何机会在错误世界上跑出「通过」。
- **就绪预算**：360 秒内没有就绪世界就算 `WORLD_READY_TIMEOUT`，因为这个预算覆盖的是资源加载和世界生成，不是测试逻辑。

`ClientServerBackend` 同时实现 `GameOperations` 和 `ThreadBridgeRuntime.Dispatcher`：它持有两个 `TickQueue`，分别由 `ClientTickEvent.Post` 和 `ServerTickEvent.Post` 驱动，并记录各自的 tick 号与心跳时间。
集成服务端与客户端同进程、共享类加载器，所以服务端逻辑可以从测试线程直接取到 `IntegratedServer`；这正是单实例能快速跑的原因，也是它无法验证真实网络路径的原因。

### 多人：一个 dedicated server 加 N 个真实客户端

多人形态里没有「测试进程」这一层：每个参与者就是一个被正常启动的游戏 JVM。
`runInGameTests` 在发现 `-Ptopology=dedicated` 时把控制权交给 `MultiplayerExecution`，后者先通过子构建 `exportTestkitMultiplayerLaunch` 导出 ModDevGradle 生成的启动脚本，启动 `server:0`；
服务器就绪后把真实端口回填进各客户端的 `--quickPlayMultiplayer 127.0.0.1:PORT` 参数文件，再启动客户端。
每个 JVM 从 `lattice.mp.*` 系统属性读出 `ParticipantLaunchConfig`，加载并校验 `META-INF/lattice/test-manifest-v2.json`，然后等自己的世界就绪。

服务端在就绪前要额外确认：世界路径与 `DataVersion` 匹配、维度集合匹配、出生点所在区块已加载、监听地址是回环地址、连续两个 tick 保持稳定。
客户端则要确认：不是集成服务端、连接不是内存连接、远端端口等于约定端口、`ClientLevel` 里确实有本玩家且所在区块已加载。
这两个检查共同排除了「看起来连上了，其实连的是上一个拓扑的残留进程」这类错误。

参与者之间的所有状态交换都走 Minecraft 自定义 payload（`SessionPayload`，协议 `testkit-mp/1`），而不是某个旁路信道。

### 为什么保留双版本，而不是把单实例包成 v2

因为两者能诚实声明的事实不同，强行统一会逼出假证据：

1. **同进程与真网络测的不是同一件事。** 集成服务端没有登录握手、没有位置确认、没有真实延迟；多人必须真连。把单实例报告包装成 v2，等于为一个没有 roster、没有 commit 的执行伪造 `rosterDigest` 和 `finalCommitId`。
2. **v2 的字段只有在每个参与者都独立存活时才成立。** `participant.process.pid`、`processExitCode`、`rosterDigest`、逐 epoch 的 `commitId` 都需要「自己的 JVM 自己写、launcher 只能观测不能代写」。单进程拿不到这个结构。
3. **反方向同样不成立。** 让每个单实例测试都起专用服，会把一个几十秒的用例变成一次完整的服务端加客户端引导，快失败能力也随之变差。
4. **报告版本和形态绑定，读者才能信任它。** v1 出现的 `selectionReason`、`unrunBackends`、`declaredCapabilities` 描述的是「同一请求里选了哪个后端、哪些没跑」；v2 描述的是一次固定拓扑里谁活着、谁在哪个 epoch 同意了什么。两份文档不做同一件事。

由此得到一条边界规则：**任何新能力都不许只存在于 v1。** 新的可观测能力要么能在 v2 的参与者报告里表达，要么必须在 v1 报告里以 `notes` 的 `omittedCoverage` 形式显式记录「未覆盖」，并说明原因。
当前实现里存在两处已知的不对称：截图与逻辑键鼠输入只有单实例路径，客户端世界观察与网络屏障只有多人路径。
它们不是静默成功：单实例专属能力在多人侧被 `ROLE_API_NOT_AVAILABLE` 拒绝，多人专属能力则在 v1 的封闭能力集合里根本不存在（`ReportModels.TEST_CAPABILITIES` 没有 `CLIENT_WORLD_READ` 与 `NETWORK_BARRIER`）。
需要说明的是，这条规则目前靠报告约定与拒绝路径执行，**没有任何编译期或运行期断言能阻止有人只在 v1 加能力**（实现未覆盖）。

## 进程与线程模型

| 线程 | 所有者 | 职责 | 不应做 |
|---|---|---|---|
| client thread | Minecraft 主循环 | 客户端 tick、输入注入、帧读取 | 阻塞等待服务端 tick |
| server thread | 集成服务端或 dedicated server | 服务端 tick、世界权威状态 | 同步等待客户端 tick |
| testkit runner | `TestProcessHost` / `MultiplayerRuntime` 创建 | 执行用例体、写报告 | 直接读写世界对象 |
| 各 watchdogs | 独立守护线程 | 就绪、生命周期、清理、桥接心跳 | 推进游戏状态 |

测试体永远跑在 runner 线程上，通过 `ThreadBridge` 才能进入游戏线程。这是全部设计的起点：游戏对象只在它自己的 tick 线程上被访问。

### 桥接如何排队、超时、异常回传

`ThreadBridgeRuntime.call(target, action, timeoutTicks)` 的处理顺序是：

1. 取 dispatcher，检查是否已关闭（`acceptsSubmissions`）。
2. 如果调用者已经在目标线程上（`currentTarget` 或 `isTargetThread`），**直接执行** `action`。
3. 否则拒绝跨线程同步等待（见下）。
4. 计算 `deadlineTick = startTick + timeoutTicks`，把任务提交到目标 `TickQueue`，然后等待 future。

`TickQueue` 只在该 tick 线程上被排空：一次性任务按 FIFO 执行，重复任务在每个 tick 跑一次并递减剩余次数；任何任务在 `tick > deadline` 时都会被以 `TIMEOUT: callback missed target tick deadline` 失败，而不是无限期挂着。
等待侧还有一个 50 ms 周期的监控线程，负责三种提前失败：dispatcher 已关闭（`TargetThreadUnavailable("Test host is closed")`）、目标心跳 2 秒没前进（`TargetThreadUnavailable("... heartbeat did not advance for 2 seconds")`）、墙钟超过 `max(5s, ticks × 250ms)`（`TestTimeout`）。
取消时它调用 `dispatcher.onWaitCancelled(target)`，单实例实现会借此释放仍按下的按键与鼠标按钮——否则一次超时会把「按住 W」泄漏到下一个 step。

异常通过 future 原样回传：`ExecutionException` 的 cause 被解包后重新抛出，`Error` 保持 `Error`，其余包成 `RuntimeException`。
因此测试体看到的失败类型与在目标线程上抛出的完全一致，报告里也能保留原始堆栈。

### 为什么调用者已在目标线程时直接执行

因为 tick 线程是单线程的。如果调用者本身就在客户端 tick 里，把任务排进客户端队列意味着它要等「下一次 tick 排空队列」——而它自己正阻塞着当前 tick，队列永远排不空。
直接执行既避免了这次自锁，也符合语义：调用者要的「在客户端线程上做这件事」，此刻就已经成立了。

### 为什么拒绝跨线程同步等待

`rejectCrossWait` 在发现「当前线程已经在另一个目标线程上，却要同步等待本目标」时立刻抛 `CrossThreadWaitRejected`，`ticks()` 在目标线程上更是无条件拒绝。
原因是死锁方向是双向的：客户端线程等服务器 tick，而服务器 tick 又要等客户端发完包，两者互等；反过来同理。
这类等待如果放行，症状会是超时而不是确定性失败，排查成本远高于直接拒绝。**同步等待只在测试线程到游戏线程这一个方向上允许。**

关闭同样有明确预算：`ClientServerBackend.close()` 关闭两个队列、取消未完成任务、等待 drain 完成，最多 2 秒；超时则记录 `BRIDGE_DRAIN_TIMEOUT` 并把退出码改成失败，不会假装干净退出。

## 多人拓扑与屏障

`testkit-mp/1` 的消息种类是封闭的：`HELLO`、`START`、`PULSE`、`ARRIVE`、`RELEASE`、`ACK`、`ADVANCE`、`DONE`、`FINAL_COMMIT`、`ABORT`。
每条消息都带 `protocol`、`runId`、`topologyRunId`、`testId`、`manifestDigest`、`generation`、`sessionToken`、发送者 `participant`，以及可选的 `rosterDigest`。
接收侧逐项校验，任何不匹配都是 `SESSION_IDENTITY_OR_VERSION_MISMATCH`、`SESSION_TOKEN_MISMATCH`、`PARTICIPANT_CONNECTION_MISMATCH` 或 `ROSTER_DIGEST_MISMATCH`，直接 abort。
之所以要这么多冗余字段：多个 JVM 可能共享端口、共享磁盘、共享上一次运行的残留进程，令牌与摘要是不依赖时间的身份。

### 阶段

| 阶段 | 发起方 | 服务端 `SessionCoordinator` 的反应 | 参与者本地动作 |
|---|---|---|---|
| `READY` / `HELLO` | 每个参与者 | 记录 `ParticipantId → UUID`，成员齐了发 `START` | 校验 roster 与摘要，绑定各参与者 UUID，启动 runner |
| Arrive（`ARRIVE`） | 到达屏障的参与者 | 集齐全部到达后生成 `commitId`，广播 `RELEASE` | 记本地到达 tick |
| Commit（`RELEASE`） | 服务端 | 记录该代提交号，等待全部确认 | 记 `commitId`、`commitTick`、`commitServerTick`，回 `ACK` |
| CommitSeen（`ACK`） | 参与者 | 收齐 `ACK` 后写 `committed[epoch]`、`epoch++`、清空到达与确认集合，广播 `ADVANCE` | 只记录已看到的提交号 |
| Advance（`ADVANCE`） | 服务端 | 继续下一个屏障 | 校验提交号一致，完成屏障 future，`localEpoch++` |
| `DONE` → `FINAL_COMMIT` | 全部参与者 | 所有 epoch 完成后生成最终提交号 | 写候选报告 |

`SessionCoordinator` 是纯状态机，不依赖 Minecraft 也不依赖传输：它只在服务端 tick 上被调用，并且对重复到达（`at < epoch` 且 barrier 名一致）幂等返回，这样一次重放不会破坏 epoch。

### 为什么按 epoch 对齐，而不是要求 tick 数相等

参与者是独立的 JVM，tick 节奏、加载时间、GC 停顿全都不一样，要求「所有人第 137 tick 到达」既不可实现也没有意义。
epoch + barrier 名构成逻辑对齐点：同一 epoch 只认一个屏障，所有人必须报同一个名字，服务端在集齐后给这一代发唯一的 `commitId`。
tick 号只作为证据被记录下来——`localArriveTick`、`localCommitTick`、`commitServerTick`——用来解释「谁慢了多少」，而不是判定通过与否。
但 `commitServerTick` 会被跨参与者比对：它来自服务端一次 `ADVANCE` 的同一个 tick，所以它相等是拓扑对齐的强证据；本地 tick 相等则从来不是要求。

### 为什么屏障通过不等于状态已同步

屏障保证的是「每个参与者都执行到了这段代码」，不保证「客户端已经收到服务端在这一刻之前发出的状态」。
客户端状态要经过网络包、区块加载、实体追踪，屏障通过的下一 tick 完全可能还是旧值。
所以客户端侧的观察全部是条件等待：`TestClientWorld.awaitBlock` 与 `TestClientPlayerObserver.await` 用 `StableObservation` 要求**连续 N 个互不相同的 tick 上状态相等**（默认 `stableTicks = 3`），并在 tick 预算耗尽时抛 `ClientObservationTimeout`，附上最后样本、已等待 tick 数与实际连续稳定次数。
「时间相等」被刻意排除在稳定判定之外：同一次 tick 内重复采样同一对象不算稳定。

### 为什么 stdio 只做生命周期兜底

stdin 上只有三个动作：`ABORT <participant>`、`PREPARE_SHUTDOWN`、`SHUTDOWN`（服务端走 `testkit_mp` 控制台命令，客户端走控制行读取），全部是「关或杀」。
stdout 上只写 `TESTKIT_MP {json}` 事件（`BOOT`、`READY`、`PULSE`、`SESSION_START`、`BARRIER_*`、`DONE`、`CANDIDATE_WRITTEN`、`CLOSING`、`SHUTDOWN`、`FAIL`），供 launcher 记账和拼证据。
被测状态从不走这两条通道：它们没有相对 Netty 的排序保证，也没有背压，日志被截断或被缓冲时无法判断是「没发生」还是「没打印」。
状态必须和 mod 自己用的那条连接一起排序，否则屏障顺序就失去了意义。

## 快失败

四类故障各有独立检测点，且都带「谁坏了」这一信息：

| 故障 | 检测位置 | 判据 | 传播 |
|---|---|---|---|
| 进程退出 | launcher `process.onExit()` | 任何非预期退出码 | `PROCESS_EXIT` 事件，成为 `group.failure`，报告按 `process_crashed` / `peer_aborted` 收口 |
| 连接断开 | `channelInactive` 管线钩子、客户端连接检查 | 未处于关闭流程 | `CONNECTION_DISCONNECTED` → abort 广播 |
| tick 停滞 | `MultiplayerRuntime.monitor()` | 自身 tick 2 秒未前进（`TARGET_TICK_STALLED`）；对端上报的 tick 2 秒未变（`PARTICIPANT_TICK_STALLED`） | 立即 abort，不等待屏障超时 |
| 心跳中断 | 同上，以及 launcher 侧脉冲表 | 250 ms 一次脉冲，2 秒未收到（`PULSE_INTERRUPTED`） | abort 广播，launcher 同步判失败 |

单实例侧对应的是桥接心跳 2 秒、就绪 360 秒、生命周期 600 秒、清理 5 秒、单 step `max(5s, ticks × 250ms)`。
多人侧还有：HELLO 30 秒、屏障墙钟 60 秒（`SessionCoordinator` 的 deadline 只在该 epoch 第一次 `arrive` 时起算，避免无人到达时永远不超时）、`FINAL_COMMIT` 60 秒、launcher 的 `PREPARE_SHUTDOWN` 之后 30 秒、abort 后 1.5 秒强杀、编译 1200 秒、整个拓扑 1800 秒。

这些数字是取舍，不是物理常数：250 ms 的脉冲间隔决定失败发现的下界，2 秒的停滞阈值要在「够快到不浪费 CI 时间」和「够宽容以跨过 GC 与区块加载」之间取中，5 秒的清理预算要覆盖正常 `cleanup()` 又要防止挂死进程污染后续用例。
改动这些值等于改变 CI 的失败模式，应该在评审里当设计变更对待。

## 报告与判定

### 分层

schema v1（单实例）分两层：

- **execution**：游戏宿主写自己的 `report.json`，包含 `testId`、`backend`/`selectedBackend`/`declaredBackends`、`requestedBackend`、`selectionReason`、`unrunBackends`、`declaredCapabilities`/`backendCapabilities`、`environment`、`fixture`、`cleanupStatus`、`summary`、`result.steps`、`screenshots`、`notes`。
- **aggregate**：`GradleTestTask` 写 `summary.json`，只做引用与计数，并通过 `TestkitReport.validateAggregate` 断言「每条计划项恰好一份引用」「计数与引用一致」。

schema v2（多人）分三层：

- **participant**：每个游戏 JVM 写候选报告，`reportOrigin = game_host`，带 `rosterDigest`、`session.barriers[]`、`session.finalCommitId`、`process.pid`。
- **topology**：每个测试组一份 `topology-report.json`，携带 `participantReports` 引用、`missingCount`、`notStartedCount`、`finalCommitId`、`rosterDigest`。
- **aggregate**：一次运行一份 `summary.json`，引用所有 topology。

launcher 从不代写参与者的步骤或判定。它做三件事：用自己持有的启动计划校验候选报告的身份（`ReportV2.identity`）、用实际观测到的 PID/UUID/fixture 交叉验证、补上只有它能知道的字段（`processExitCode`、`processTermination`、`durationMs`、复制的 `console.log`/`client.log`）。

### 通过条件

单实例的 PASS 需要同时满足：宿主报告 `status = PASS`、`terminalState = completed`、至少一个 step 且全部 PASS、`cleanupStatus = completed`、无 failure、`exitCode = 0`，以及 launcher **观测到**退出码为 0。
最后一条由 `reconcile` 强制：宿主写了 PASS 但进程以非零退出，launcher 会把原报告另存为 `report.pre-crash.json`，再用合成报告覆盖为 `process_crashed`。

多人的 PASS 需要：N+1 份参与者报告全部 `PASS` 且 `reportOrigin = game_host`、`missingCount = 0`、`notStartedCount = 0`、所有参与者 `finalCommitId` 相同、`rosterDigest` 相同、每个 epoch 的 `commitId` 与 `commitServerTick` 跨参与者相同，再加上 launcher 侧的退出码全为 0、关闭顺序最后一个必须是 `server:0`、关闭确认齐全。

为什么必须是「N+1 份原始报告 + 同一 finalCommitId」：

- 只有写出报告的进程才能声明「我看到了」。launcher 无法替客户端说它看见了什么，也无法替服务端说它收到了谁的 `ACK`。
- `finalCommitId` 是一次会话最后一代提交的编号。如果各参与者各自 PASS 但来自不同代次，拼起来只是 N 份互不相关的成功，而不是一次成功的多人执行。
- `rosterDigest` 固定了「这一代里谁是谁」，防止跨运行、跨拓扑复用旧报告。

### 三种收口为什么必须区别对待

| 情形 | 证据处理 | 终态 | 为什么要分开 |
|---|---|---|---|
| 缺成员 | launcher 为该成员合成报告，`reportOrigin = launcher_synthetic`，`processTermination = not_started` | `preflight_rejected` / `session_failed`，计入 `missingCount` | 这个成员从未运行，任何步骤证据都不存在；和「运行过但失败」混在一起会掩盖配置或启动问题 |
| 坏报告 | 原文件另存 `report.invalid.json`（保留观察到的 `schemaVersion` 与解析错误），合成 `report_validation_failed` | `report_validation_failed` | 说明宿主跑完了但交出的证据不可信；混进普通失败会让报告格式回归被当成测试逻辑失败 |
| PASS 后崩溃 | 原 PASS 报告另存 `report.pre-crash.json`，状态改写为 `FAIL` | `process_crashed`；若是被同伴请求中止则 `peer_aborted` | 判定发生在进程存活期间，崩溃发生在判定之后；两者都要保留，否则无法区分「测试错了」和「测试对了但进程不干净」 |

单实例侧的对应关系是 `host_report_missing`（进程非零退出且没交报告）、`report_missing`（正常退出却没报告）、`report_invalid`（存在但校验失败）和 `passedThenCrashed`。规则一致：**判定永远以「宿主自述」加「launcher 实测」两条独立证据为准，缺一条就不能 PASS。**

## 已知边界

- **不做寻路。** `moveToward` 只把方向换算成前进/后退/左右按键的状态，实际位移由原版移动逻辑决定。测试需要精确位置时用 `teleport`（并等待位置确认），不是让测试自己算路径。
- **客户端观察只读自己的世界。** `TestClientWorld` 读 `client.level`，不向服务端发查询；服务端侧的 `DedicatedPlayerBackend` 也无法观测任何客户端状态。想比较「客户端看到什么」和「服务端是什么」，必须在两侧各取一份并显式比对。
- **服务端直调会丢掉客户端侧校验。** `useItemOn`、`useItem`、`attack`、`interactEntity` 这类操作若直接在服务端执行，就绕过了客户端预测、真实操作系统输入与真实包序列，`omittedCoverage` 会记下 `CLIENT_BLOCK_PREDICTION`、`CLIENT_OS_INPUT`、`REAL_USE_ITEM_ON_PACKET_SEQUENCE` 等项。它验证的是服务端规则，不是完整玩家链路。
- **渲染模组在测试运行里默认关闭。** `library` 的 `localRuntime` 只有在没有 testkit 选择器（`lattice.test.id` 等）或显式 `-PlatticeRendererMods=true` 时才把 Iris/Sodium 放进运行时；关闭时合成 note 记为 `RENDERER_MODS_DISABLED`，宿主侧再按实际加载情况补一条 `RENDERER_MODS_ENABLED`/`_DISABLED`。这意味着 `PASS` 不代表生产 Sodium/Iris 渲染链路已验证；需要覆盖那条链路时得显式打开并接受它自身的不稳定性。
- **N ≥ 3 与并行组的资源约束是物理的。** 每个参与者 JVM 默认 `-Xmx2G`，Gradle launcher 还要常驻；拓扑之间是**串行**执行（`MultiplayerExecution` 一次只跑一个 group），参与者之间才并行。N 增大时内存、CPU 和端口/世界目录的争用同步增长，所以 N 的实际上限由机器决定，而不是协议决定；协议本身只要求 roster 恰好是 `server:0` 加 `client:0..N-1`。
- **窗口模式与无头模式共用同一条宿主路径。** 差别只在 ModDevGradle 启动参数（`lattice.headless=hidden` 等），报告里的 `backend`/`selectedBackend` 会如实记录；这也意味着「无头通过」不能自动推广到「有窗口通过」。

## 实现未覆盖

以下内容在代码里能读到约定或拒绝路径，但没有对应机制，不应被当作已实现：

- 「新能力不许只存在于 v1」没有强制手段：截图（`capture`）与逻辑键鼠输入目前只在单实例后端有实现，多人侧没有等价物，也没有编译期或运行期断言阻止继续只在 v1 增加能力。
- 多人的 `screenshots` 字段：`ReportV2` 的 participant schema 保留了这个字段，但没有任何多人后端会填它。
- 屏障期间的世界状态同步：屏障只对齐执行点，不传输或快照世界状态；跨参与者比较状态必须依靠各自的观察与显式断言。
- 并行拓扑组：`MultiplayerExecution` 的注释写的是「串行拓扑、并发参与者」，没有实现同时运行多个 group。
- 客户端设置、资源重载与光影能力只在单实例形态提供：`TestCapability.CLIENT_SETTINGS`、`RESOURCE_RELOAD`、`SHADERS` 由 `TestClient`（`TestSettings` / `TestResources` / `TestShaders`）实现，通过 `ClientServerBackend` 的客户端线程桥读写 `Options`、触发 `Minecraft.reloadResourcePacks()` 并等待完成、以反射调用可选的 Iris API。多人形态的 `ParticipantCapability` 保留了同名枚举值，但不在 `SERVER_NAMES` / `CLIENT_NAMES` 策略内，也在 `ReportV2` 的参与者能力集合之外，因此多人测试声明它们会在注解处理/启动校验阶段被 `ROLE_CAPABILITY_NOT_AVAILABLE` 拒绝，不会静默通过。Iris 是可选运行时依赖（`-PlatticeRendererMods=true`），缺失时 `state()` 返回 `available=false`，`setEnabled` 给出 `SHADERS_UNAVAILABLE`。
- 设置与光影的恢复不是自动的：`TestSettings.restore()` / `TestShaders.restore()` 由测试显式调用；每个测试 run 的 `gameDirectory` 虽已隔离，同一 run 内后续步骤仍会看到修改后的选项与光影开关。
