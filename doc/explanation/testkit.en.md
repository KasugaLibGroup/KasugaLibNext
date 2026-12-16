# Testkit: two execution shapes, the thread bridge, and multiplayer barriers

Testkit answers not "how do I run an assertion in a JVM" but "how does a test own game time, and how does it prove that what it saw really came from the game itself".
It offers two execution shapes: **single-instance** (one client JVM with its integrated server, report schema v1) and **multiplayer** (one dedicated server plus N real clients, report schema v2).
Both shapes share the same thread bridge and tick-budget semantics, but their evidence sources, topologies, and pass rules differ.

## The problems it solves

| Need | Mechanism | Visible outcome |
|---|---|---|
| Tests must advance by game ticks, not by sleeping on the wall clock | `ThreadBridgeRuntime` queues callbacks into a target tick queue; timeouts are counted in ticks and in wall clock | Results do not drift with machine load |
| One suite must run quickly on an integrated server and also be verified on a real dedicated server | Two host paths: `ClientServerBackend` for single-instance, `MultiplayerRuntime` for multiplayer | Fast path and real topology each get their own report |
| Client and server code must compare state at the same point | Multiplayer barrier `Arrive → Commit → CommitSeen → Advance` | Every participant is released on the same epoch |
| Process crashes, disconnects, and tick stalls must fail immediately instead of waiting out a timeout | Heartbeats, pulses, connection hooks, and launcher observation as four independent channels | The failure names the participant that broke |
| A pass must be independently re-checkable | Each game host writes its own report; the launcher only validates and aggregates | `PASS` is never one process's word |

## The two execution shapes

| Aspect | Single-instance (schema v1) | Multiplayer (schema v2) |
|---|---|---|
| Topology | One client JVM; the integrated server lives in the same process | One dedicated server plus N client JVMs |
| Entry point | `TestkitMod` calls `TestProcessHost.arm()` on `FMLLoadCompleteEvent` | `MultiplayerMod` calls `MultiplayerRuntime.arm()` on `FMLLoadCompleteEvent` |
| Activation | System properties `lattice.test.*` are present | System property `lattice.mp.topologyRunId` is present |
| Connection | In-memory connection, no real login | Real TCP to `127.0.0.1:port` with `online-mode=false` |
| Reports | `report.json` (execution) plus `summary.json` (aggregate) | Per-participant `report.json`, `topology-report.json`, `summary.json` |
| Orchestrator | `GradleTestTask` | `MultiplayerExecution` |

### Single-instance: one client JVM with an integrated server

`TestProcessHost` is the single owner of client-side events. It first builds a `TestLaunchConfig` from system properties, then checks readiness after every client tick:
the client world and player exist, the integrated server exists, the server side already has the matching `ServerPlayer`, both worlds are non-null, and no screen or overlay is open.
Once ready it verifies the fixture, then starts `TestRunner` on a dedicated `lattice-test-runner` thread and installs a `TestLifecycleWatchdog` for that thread at the same moment.
The process exit code is the test verdict: `TestRunner` writes the report and the host calls `System.exit(exit)`.

Three easily overlooked actions are mandatory:

- **Backup confirmation**: entering an unbacked world through `quickPlay` raises the vanilla `BackupConfirmScreen`. The host accepts exactly one `selectWorld.backupJoinConfirmButton`, presses it, and expects the screen to be gone within 5 seconds, otherwise the run fails in `WORLD_READY`.
- **Fixture verification**: the real world directory, the `DataVersion` in `level.dat`, and the dimension set must all match the launch parameters. A mismatch fails immediately instead of letting the test body "pass" on the wrong world.
- **Readiness budget**: no ready world within 360 seconds is `WORLD_READY_TIMEOUT`, because that budget covers resource loading and world generation, not test logic.

`ClientServerBackend` implements both `GameOperations` and `ThreadBridgeRuntime.Dispatcher`: it owns two `TickQueue`s driven by `ClientTickEvent.Post` and `ServerTickEvent.Post`, tracking a tick counter and a heartbeat for each.
The integrated server shares the process and class loader with the client, so server logic is reachable from the test thread through `IntegratedServer`. That is exactly why the single-instance shape is fast, and why it cannot validate a real network path.

### Multiplayer: one dedicated server plus N real clients

There is no separate "test process" here: every participant is an ordinary game JVM.
When `runInGameTests` sees `-Ptopology=dedicated` it hands control to `MultiplayerExecution`, which exports ModDevGradle-generated launch scripts through the child build task `exportTestkitMultiplayerLaunch` and then starts `server:0`.
After the server is ready it substitutes the real port into each client's `--quickPlayMultiplayer 127.0.0.1:PORT` argument file and starts the clients.
Each JVM reads `lattice.mp.*` system properties into `ParticipantLaunchConfig`, loads and verifies `META-INF/lattice/test-manifest-v2.json`, and waits for its own world to become ready.

Before declaring readiness the server additionally checks: world path and `DataVersion` match, the dimension set matches, the spawn chunk is loaded, the listening address is a loopback address, and two consecutive ticks stay stable.
A client checks: it is not an integrated server, the connection is not an in-memory one, the remote port equals the agreed port, and the `ClientLevel` really contains this player with its chunk loaded.
Together these checks rule out "it looks connected, but it connected to a leftover process from the previous topology".

All state exchange between participants goes through a Minecraft custom payload (`SessionPayload`, protocol `testkit-mp/1`), never through a side channel.

### Why two versions instead of wrapping single-instance into v2

Because the two shapes can honestly claim different facts, and forcing them together would manufacture false evidence:

1. **Same-process and real-network are not the same test.** The integrated server has no login handshake, no position acknowledgement, and no latency; multiplayer has all three. Wrapping the single-instance report as v2 would mean forging `rosterDigest` and `finalCommitId` for an execution that has no roster and no commit.
2. **v2 fields only hold when every participant lives independently.** `participant.process.pid`, `processExitCode`, `rosterDigest`, and per-epoch `commitId` all require "each JVM writes its own account; the launcher may observe but never author". A single process cannot produce that structure.
3. **The reverse is just as wrong.** Giving every single-instance test a dedicated server would turn a run of seconds into a full server-plus-client bootstrap and would make fast failure worse.
4. **Report version is bound to shape, so readers can trust it.** `selectionReason`, `unrunBackends`, and `declaredCapabilities` in v1 describe which backend was chosen for one request and which were left unrun; v2 describes who was alive in one fixed topology and which epoch they agreed on. The two documents do different jobs.

This yields a boundary rule: **no new capability may exist only in v1.** A new observable capability must either be expressible in the v2 participant report, or be explicitly recorded in the v1 report as omitted coverage through `notes`/`omittedCoverage`, with a stated reason.
Two known asymmetries exist today: screenshots and logical keyboard/mouse input are single-instance only, while client-world observation and network barriers are multiplayer only.
Neither is silent: single-instance-only capabilities are rejected with `ROLE_API_NOT_AVAILABLE` on the multiplayer side, and multiplayer-only capabilities do not exist at all in v1's closed capability set (`ReportModels.TEST_CAPABILITIES` has neither `CLIENT_WORLD_READ` nor `NETWORK_BARRIER`).
Note that this rule is currently enforced by report convention and rejection paths; **no compile-time or runtime assertion prevents someone from adding a v1-only capability** (not implemented).

## Process and thread model

| Thread | Owner | Responsibility | Must not |
|---|---|---|---|
| client thread | Minecraft main loop | Client tick, input injection, frame readback | Block waiting for a server tick |
| server thread | Integrated server or dedicated server | Server tick, authoritative world state | Synchronously wait for a client tick |
| testkit runner | Created by `TestProcessHost` / `MultiplayerRuntime` | Run the test body, write reports | Touch world objects directly |
| watchdogs | Dedicated daemon threads | Readiness, lifecycle, cleanup, bridge heartbeat | Advance game state |

The test body always runs on the runner thread and only reaches game threads through `ThreadBridge`. That is the starting point of the whole design: game objects are touched only on their own tick thread.

### How the bridge queues, times out, and returns exceptions

`ThreadBridgeRuntime.call(target, action, timeoutTicks)` proceeds as follows:

1. Fetch the dispatcher and check that it still accepts submissions (`acceptsSubmissions`).
2. If the caller is already on the target thread (`currentTarget` or `isTargetThread`), **run the action inline**.
3. Otherwise reject a cross-thread synchronous wait (see below).
4. Compute `deadlineTick = startTick + timeoutTicks`, submit to the target `TickQueue`, and wait for the future.

A `TickQueue` is drained only on its tick thread: one-shot tasks run FIFO, repeated tasks run once per tick while decrementing their remaining count, and any task with `tick > deadline` fails with `TIMEOUT: callback missed target tick deadline` rather than hanging forever.
The waiting side also runs a 50 ms monitor that fails early in three ways: the dispatcher is closing (`TargetThreadUnavailable("Test host is closed")`), the target heartbeat has not advanced for 2 seconds (`TargetThreadUnavailable("... heartbeat did not advance for 2 seconds")`), or the wall-clock budget of `max(5s, ticks × 250ms)` expired (`TestTimeout`).
On cancellation it calls `dispatcher.onWaitCancelled(target)`; the single-instance implementation uses this to release keys and mouse buttons that are still held — otherwise one timeout would leak "W is held down" into the next step.

Exceptions travel back through the future unchanged: the cause of an `ExecutionException` is unwrapped and rethrown, `Error` stays an `Error`, everything else becomes a `RuntimeException`.
The test body therefore sees exactly the failure type that was thrown on the target thread, and the report keeps the original stack trace.

### Why a caller already on the target thread runs inline

Because the tick thread is single-threaded. If the caller is itself inside the client tick, queueing onto the client queue means waiting for "the next tick to drain the queue" — while it blocks the current tick, so the queue can never drain.
Running inline avoids that self-deadlock and matches the semantics: the caller asked for "do this on the client thread", and that is already true.

### Why cross-thread synchronous waits are rejected

`rejectCrossWait` throws `CrossThreadWaitRejected` as soon as it sees "the caller is already on another target thread and wants to synchronously wait for this one"; `ticks()` rejects unconditionally when called on the target thread.
The deadlock is mutual in both directions: the client thread waits for a server tick while the server tick waits for the client to finish sending, and the reverse holds too.
If such waits were allowed, the symptom would be a timeout instead of a deterministic failure, which is far more expensive to diagnose. **Synchronous waiting is legal in exactly one direction: from the test thread to a game thread.**

Shutdown has a budget as well: `ClientServerBackend.close()` closes both queues, cancels unfinished work, and waits at most 2 seconds for the drain. On timeout it records `BRIDGE_DRAIN_TIMEOUT` and turns the exit code into a failure instead of pretending the shutdown was clean.

## Multiplayer topology and barriers

The `testkit-mp/1` message set is closed: `HELLO`, `START`, `PULSE`, `ARRIVE`, `RELEASE`, `ACK`, `ADVANCE`, `DONE`, `FINAL_COMMIT`, `ABORT`.
Every message carries `protocol`, `runId`, `topologyRunId`, `testId`, `manifestDigest`, `generation`, `sessionToken`, the sender's `participant`, and an optional `rosterDigest`.
The receiver verifies each one; any mismatch is `SESSION_IDENTITY_OR_VERSION_MISMATCH`, `SESSION_TOKEN_MISMATCH`, `PARTICIPANT_CONNECTION_MISMATCH`, or `ROSTER_DIGEST_MISMATCH`, and aborts.
The redundancy is deliberate: multiple JVMs may share ports, disks, and leftover processes from a previous run, and a token plus a digest are identities that do not depend on timing.

### Phases

| Phase | Initiator | `SessionCoordinator` reaction | Local participant action |
|---|---|---|---|
| `READY` / `HELLO` | Every participant | Record `ParticipantId → UUID`; once all are present, send `START` | Verify the roster and digest, bind each participant's UUID, start the runner |
| Arrive (`ARRIVE`) | The participant reaching the barrier | Once all are present, generate `commitId` and broadcast `RELEASE` | Record the local arrive tick |
| Commit (`RELEASE`) | Server | Record that generation's commit id and wait for all acknowledgements | Record `commitId`, `commitTick`, `commitServerTick` and reply `ACK` |
| CommitSeen (`ACK`) | Participant | With all `ACK`s, write `committed[epoch]`, run `epoch++`, clear arrivals and acks, broadcast `ADVANCE` | Only record the commit id it has seen |
| Advance (`ADVANCE`) | Server | Move on to the next barrier | Verify the commit id, complete the barrier future, `localEpoch++` |
| `DONE` → `FINAL_COMMIT` | All participants | Generate the final commit id once every epoch is complete | Write the candidate report |

`SessionCoordinator` is a pure state machine: it depends on neither Minecraft nor transport, runs only on the server tick, and is idempotent for duplicate arrivals (`at < epoch` with the same barrier name), so a replay cannot corrupt the epoch.

### Why alignment is by epoch, not by equal tick counts

Participants are independent JVMs whose tick cadence, load times, and GC pauses all differ; requiring "everyone arrives on tick 137" is neither implementable nor meaningful.
An epoch plus a barrier name forms the logical alignment point: one epoch accepts one barrier, everyone must report the same name, and once all are present the server issues a single `commitId` for that generation.
Tick numbers are kept only as evidence — `localArriveTick`, `localCommitTick`, `commitServerTick` — to explain who lagged, not to decide pass or fail.
`commitServerTick` is compared across participants, because it comes from the same server tick that produced one `ADVANCE`, so equality is strong evidence of topological alignment; equal local ticks are never required.

### Why passing a barrier does not mean state is synchronised

A barrier guarantees that every participant reached this point in the code; it does not guarantee that a client has already received the state the server sent before that moment.
Client state still has to travel through packets, chunk loading, and entity tracking, so the tick after the barrier can still hold stale values.
Client-side observation is therefore always conditional: `TestClientWorld.awaitBlock` and `TestClientPlayerObserver.await` use `StableObservation` to require **equal state across N distinct consecutive ticks** (default `stableTicks = 3`) and throw `ClientObservationTimeout` when the tick budget runs out, together with the last sample, the ticks already waited, and the actual consecutive-stable count.
Equal timestamps are deliberately excluded from the stability rule: sampling the same object twice within one tick does not count as stable.

### Why stdio only carries lifecycle fallback

stdin carries exactly three actions: `ABORT <participant>`, `PREPARE_SHUTDOWN`, `SHUTDOWN` (through the `testkit_mp` console command on the server and the control-line reader on clients), and all of them are "close or kill".
stdout carries only `TESTKIT_MP {json}` events (`BOOT`, `READY`, `PULSE`, `SESSION_START`, `BARRIER_*`, `DONE`, `CANDIDATE_WRITTEN`, `CLOSING`, `SHUTDOWN`, `FAIL`) for the launcher's bookkeeping and evidence assembly.
Test state never travels these channels: they offer no ordering guarantee relative to Netty and no backpressure, so a truncated or buffered log cannot distinguish "it did not happen" from "it was not printed".
State must be ordered together with the very connection the mod uses, otherwise barrier ordering means nothing.

## Fast failure

Four failure classes each have an independent detector, and each names who broke:

| Failure | Detector | Criterion | Propagation |
|---|---|---|---|
| Process exit | Launcher `process.onExit()` | Any unexpected exit code | `PROCESS_EXIT` event becomes `group.failure`; reports settle as `process_crashed` or `peer_aborted` |
| Connection loss | `channelInactive` pipeline hook and client connection check | Not already in a shutdown flow | `CONNECTION_DISCONNECTED` then an abort broadcast |
| Tick stall | `MultiplayerRuntime.monitor()` | Own tick unchanged for 2 s (`TARGET_TICK_STALLED`); a peer's reported tick unchanged for 2 s (`PARTICIPANT_TICK_STALLED`) | Immediate abort instead of waiting out the barrier timeout |
| Heartbeat loss | Same monitor, plus the launcher's pulse table | One pulse every 250 ms; 2 s without one (`PULSE_INTERRUPTED`) | Abort broadcast, and the launcher fails the group in the same loop |

The single-instance equivalents are the 2 s bridge heartbeat, the 360 s readiness budget, the 600 s lifecycle budget, the 5 s cleanup budget, and `max(5s, ticks × 250ms)` per step.
Multiplayer adds: 30 s for HELLO, a 60 s barrier wall clock (the `SessionCoordinator` deadline starts only at the first `arrive` of that epoch, so an epoch nobody reaches cannot hang forever), 60 s for `FINAL_COMMIT`, 30 s after `PREPARE_SHUTDOWN`, a 1.5 s abort grace before forced kill, 1200 s for compilation, and 1800 s for a whole topology.

These numbers are trade-offs, not physical constants: the 250 ms pulse interval sets the lower bound on failure detection, the 2 s stall threshold balances "fast enough not to waste CI time" against "tolerant enough to cross GC and chunk loading", and the 5 s cleanup budget covers a normal `cleanup()` while preventing a wedged process from contaminating later tests.
Changing them changes the failure modes of CI and should be reviewed as a design change.

## Reports and verdicts

### Layers

Schema v1 (single-instance) has two layers:

- **execution**: the game host writes its own `report.json` with `testId`, `backend`/`selectedBackend`/`declaredBackends`, `requestedBackend`, `selectionReason`, `unrunBackends`, `declaredCapabilities`/`backendCapabilities`, `environment`, `fixture`, `cleanupStatus`, `summary`, `result.steps`, `screenshots`, and `notes`.
- **aggregate**: `GradleTestTask` writes `summary.json` with references and counters only, and `TestkitReport.validateAggregate` asserts "exactly one reference per plan item" and "counters match the references".

Schema v2 (multiplayer) has three layers:

- **participant**: each game JVM writes a candidate report with `reportOrigin = game_host`, `rosterDigest`, `session.barriers[]`, `session.finalCommitId`, and `process.pid`.
- **topology**: one `topology-report.json` per test group, with `participantReports` references, `missingCount`, `notStartedCount`, `finalCommitId`, and `rosterDigest`.
- **aggregate**: one `summary.json` per run, referencing every topology.

The launcher never authors a participant's steps or verdict. It does three things: verify the candidate's identity against the launch plan it holds (`ReportV2.identity`), cross-check with what it actually observed (PID, UUID, fixture), and fill in the fields only it can know (`processExitCode`, `processTermination`, `durationMs`, copied `console.log`/`client.log`).

### Pass conditions

A single-instance PASS requires: host report `status = PASS`, `terminalState = completed`, at least one step and all steps PASS, `cleanupStatus = completed`, no failure, `exitCode = 0`, and an **observed** exit code of 0.
`reconcile` enforces the last part: if the host wrote PASS but the process exited non-zero, the launcher preserves the original as `report.pre-crash.json` and overwrites it with a synthetic `process_crashed` report.

A multiplayer PASS requires: all N+1 participant reports `PASS` with `reportOrigin = game_host`, `missingCount = 0`, `notStartedCount = 0`, one identical `finalCommitId` across participants, one identical `rosterDigest`, identical `commitId` and `commitServerTick` per epoch across participants, plus launcher-side exit codes of 0 for everyone, `server:0` as the last entry in the shutdown order, and all shutdown acknowledgements present.

Why it must be "N+1 raw reports plus one finalCommitId":

- Only the process that wrote a report can claim "I saw this". The launcher cannot say what a client saw, nor who the server received an `ACK` from.
- `finalCommitId` identifies the last committed generation of one session. If participants each PASS on different generations, the set is N unrelated successes, not one successful multiplayer execution.
- `rosterDigest` pins down "who is who in this generation", preventing reuse of old reports across runs or topologies.

### Why the three closures must stay distinct

| Case | Evidence handling | Terminal state | Why it is separate |
|---|---|---|---|
| Missing member | Launcher synthesizes a report for that member with `reportOrigin = launcher_synthetic` and `processTermination = not_started` | `preflight_rejected` / `session_failed`, counted in `missingCount` | The member never ran, so no step evidence exists at all; merging it with "ran and failed" hides configuration or launch problems |
| Bad report | Preserve the original as `report.invalid.json` (keeping the observed `schemaVersion` and the parse error) and synthesize `report_validation_failed` | `report_validation_failed` | The host finished but produced untrustworthy evidence; merging it with ordinary failures turns a report-format regression into an apparent logic failure |
| PASS then crash | Preserve the PASS report as `report.pre-crash.json` and rewrite status to `FAIL` | `process_crashed`, or `peer_aborted` when a peer requested the abort | The verdict happened while the process was alive; the crash happened afterwards. Both must be kept, otherwise "the test was wrong" and "the test was right but the process was dirty" are indistinguishable |

The single-instance counterparts are `host_report_missing` (non-zero exit with no report), `report_missing` (clean exit with no report), `report_invalid` (present but unverifiable), and `passedThenCrashed`. The rule is the same: **a verdict always needs two independent evidences — the host's own account and the launcher's observation — and one missing evidence blocks PASS.**

## Known boundaries

- **No pathfinding.** `moveToward` only maps a direction to the forward/back/left/right key states; the actual displacement comes from vanilla movement. When a test needs an exact position it uses `teleport` and waits for the position acknowledgement instead of computing a route.
- **Client observation reads only its own world.** `TestClientWorld` reads `client.level` and never queries the server; `DedicatedPlayerBackend` on the server side cannot observe any client state either. Comparing "what the client sees" with "what the server has" requires sampling both sides and comparing explicitly.
- **Server-side direct calls drop client-side validation.** When `useItemOn`, `useItem`, `attack`, or `interactEntity` run directly on the server, they bypass client prediction, real OS input, and the real packet sequence; `omittedCoverage` records `CLIENT_BLOCK_PREDICTION`, `CLIENT_OS_INPUT`, `REAL_USE_ITEM_ON_PACKET_SEQUENCE` and similar items. Such a step validates server rules, not the full player path.
- **Renderer mods are off by default in test runs.** `library`'s `localRuntime` puts Iris/Sodium on the runtime classpath only when no testkit selector (`lattice.test.id` and friends) is present, or when `-PlatticeRendererMods=true` is explicit; when they are off, the synthetic note records `RENDERER_MODS_DISABLED` and the host adds a `RENDERER_MODS_ENABLED`/`_DISABLED` note based on what actually loaded. A PASS therefore says nothing about the production Sodium/Iris chain; covering that chain means enabling them explicitly and accepting their own instability.
- **N ≥ 3 and parallel groups are constrained by resources, physically.** Each participant JVM defaults to `-Xmx2G` and the Gradle launcher stays resident as well; topologies run **serially** (`MultiplayerExecution` runs one group at a time) while participants within a group run concurrently. Raising N increases memory, CPU, port, and world-directory contention together, so the practical ceiling comes from the machine, not the protocol; the protocol only requires the roster to be exactly `server:0` plus `client:0..N-1`.
- **Windowed and headless modes share the same host path.** They differ only in ModDevGradle launch arguments (`lattice.headless=hidden` and friends), and the report's `backend`/`selectedBackend` records the truth; consequently a headless PASS does not automatically generalise to a windowed PASS.

## Not implemented

The following have documented conventions or rejection paths but no corresponding mechanism, and must not be read as implemented:

- Enforcement of "no new capability only in v1": screenshots (`capture`) and logical keyboard/mouse input exist only in the single-instance backend, multiplayer has no equivalent, and no compile-time or runtime assertion prevents adding more v1-only capabilities.
- Multiplayer `screenshots`: the participant schema in `ReportV2` keeps the field, but no multiplayer backend ever fills it.
- World-state synchronisation across a barrier: the barrier aligns execution points only and neither transports nor snapshots world state; cross-participant comparisons must rely on each side's observation plus explicit assertions.
- Parallel topology groups: the comment in `MultiplayerExecution` reads "serial topologies, concurrent participants", and running several groups at once is not implemented.
