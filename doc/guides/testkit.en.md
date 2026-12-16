# Testkit in-game tests

Testkit runs tests inside real Minecraft and writes strict reports. The single-instance form uses one headless or windowed client plus an integrated server (schema v1); the multiplayer form uses one dedicated server plus N real clients (schema v2). Screenshots are evidence only and are never pixel-compared.

## Shortest path

Applying the `builder.lattice.testkit` plugin to a module creates the `inGameTest` source set and the `runInGameTests` task. Test sources live under `src/inGameTest/java`, fixture saves under `src/inGameTest/fixtures/<fixtureId>/`. The in-repo wiring is in `modules/library/build.gradle`:

```groovy
plugins { id 'builder.lattice.testkit' /* plus NeoForge / java and so on */ }
dependencies {
    inGameTestAnnotationProcessor project(path: ':modules:testkit', configuration: 'testkitProcessor')
}
```

A standalone composite consumer must substitute `cn.kycraft.lattice:testkit` to `:modules:testkit` in `settings.gradle`, supply `inGameTestCompileOnly 'cn.kycraft.lattice:testkit:1.0.0'` and the annotation processor dependency itself, and make testkit available at runtime in the test mod/classpath; there is currently no standalone processor Maven publication for non-composite consumption, so do not assume one exists. The annotation processor generates `META-INF/lattice/test-manifest-v1.json` at compile time; a missing manifest or a mismatch against the annotation fails before launch.

A test class extends `LatticeTestCase` and carries `@LatticeTest`:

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

A new id must be added to the fixture `fixture.json`'s `allowedTestIds`, and every test tag must be in `allowedTags`. The existing passing analogue in this repository is `vanilla-shovel-on-grass` (`VanillaShovelOnGrassTest`).

```bash
./gradlew :modules:library:compileInGameTestJava
./gradlew :modules:library:runInGameTests \
  -PtestId=my-shovel-on-grass -Pbackend=headless_client \
  --no-configuration-cache --no-daemon --console=plain
```

Exactly one of `-PtestId`, `-PtestClass`, and `-PtestTag` is required. When `-Pbackend` is omitted the first declared backend is selected; `-Pbackend=headless_client|windowed_client|all` overrides the backend or expands every declared backend; `gametest` is unavailable in the MVP. Multiplayer tests use `-Ptopology=dedicated` and must not combine it with `-Pbackend`.

Authors do not annotate their own test methods with `@RequiresCapability`: it is placed on facade methods such as `world()` and `player()`, and the runtime capability guard checks both the `requires` declared by the test annotation and the capabilities supplied by the selected backend. Your job is to declare the full union used in `@LatticeTest(requires = ...)`; omitting one throws `CAPABILITY_NOT_AVAILABLE`. Every action and assertion must live inside `step(id, timeoutTicks, action)`. Nested steps are unsupported, `timeoutTicks` must be positive, and `id` must be non-blank.

## Preparing a save

Fixture layout:

```text
modules/<module>/src/inGameTest/fixtures/<fixtureId>/
  fixture.json
  world.zip          # or the file named by relativePath
```

`fixture.json` is a strict closed schema-v1 object with these required keys:

| Field | Meaning |
| --- | --- |
| `schemaVersion` | Fixed at `1` |
| `id` | Must equal the fixture directory name and the test's `fixtureId` |
| `relativePath` | Archive inside the fixture directory; no `..` or backslashes, no symlinks in the path |
| `sha256` | 64 lowercase hex characters matching the archive bytes |
| `minecraftVersion` | Must equal the build's `minecraft_version` property |
| `dataVersion` | `DataVersion` from `level.dat`, verified again after the world is ready |
| `dimensions` | At least one dimension id; compared strictly against the complete loaded dimension set when ready |
| `allowedTestIds` | Must contain the test id |
| `allowedTags` | Must contain every declared test tag |
| `experimentalSettings` | Boolean (required; only its type is checked) |
| `source`, `license` | Non-empty provenance and license text |

The archive must contain `level.dat` at its root. ZIP symlinks, absolute paths, `..` paths, backslashes, duplicate entries, and ZIP64 layout are rejected. **The master archive is read-only**: every execution copies it into an isolated directory and never modifies the source ZIP. The single-instance copy lives at `build/lattice-test/runs/<runId>/<testIdSlug>/<backend>/game/saves/lattice_<fixtureSlug>_<runId8>` and is opened through Quick Play; `world().loadFromSave(save)` only verifies that the current copy matches the supplied `SaveRef` and cannot switch saves (otherwise `FixtureSwitchNotSupported`). The multiplayer form puts the copy at `build/testkit-mp/<runId>/<topologyRunId>/server-0/game/worlds/fixture`; clients do not own a fixture (their report says `fixture.not_used`).

Practical pitfall: the repository's `vanilla-flat-v1` flat world surface is **y = -61** (grass at -61, player feet at -60), not the usual y = 64. Copying design-example coordinates places the player in mid-air and gets them kicked; check the surface height of any new fixture and use controlled coordinates. The fixture is shared by all tests, so do not rely on blocks or player state left in a copy by a previous run; create a new fixture or let the test prepare its own state when the initial state needs to differ.

## The two forms

### Single instance: load save → input movement / give item → use on block → assert → screenshot

`MyShovelTest` above is the complete example. The facade methods live on `TestWorld` / `TestPlayer`; their capability guards are:

- `world().loadFromSave(save)`: `SAVE_LOADING`; verifies and loads the preloaded world copy in its isolated directory.
- `player().moveToward(direction)` / `player().stopMoving()` / `world().tick()`: the matching combinations of `CLIENT_INPUT`, `PLAYER_STATE`, `WORLD_TICK`, and `PLAYER_MOVEMENT`. `moveToward` only holds movement keys in the current facing direction; it does not pathfind, so tick yourself and always stop input in `finally`. `player().teleportTo(pos)` is position correction, not the input path.
- `player().getItem(ItemId.of("minecraft:iron_shovel"), 1)` writes into the first empty hotbar slot and returns the slot index (a full bar throws `HOTBAR_FULL`); `selectSlot(slot)` selects it as the main hand item. Both require `PLAYER_STATE`.
- `player().useItemOn(pos)`: `SERVER_INTERACTION`; calls `ServerPlayerGameMode.useItemOn` directly on the integrated server without client prediction. It also automatically adds a `SERVER_DIRECT_USE_ITEM_ON` note whose `omittedCoverage` is `CLIENT_BLOCK_PREDICTION`, `CLIENT_OS_INPUT`, and `REAL_USE_ITEM_ON_PACKET_SEQUENCE`. `useItem`, `attack`, and `interactEntity` record the corresponding gaps too; `breakBlock` has no automatic note.
- `world().getBlockData(pos)`: `SERVER_READ`; reads a `BlockDataSnapshot` (`blockId`, sorted `properties`, nullable `blockEntityData`) on the server tick boundary through the built-in `testkit.block` query. For custom domain reads use `world().onServerRead(ServerReadQuery.domain(adapterId, query), timeoutTicks)` after registering a consumer `TestReadAdapter`.
- `capture(name)`: `CLIENT_RENDERING`; must be called inside a step. It only writes a PNG under the report directory's `screenshots/` and records metadata (step name, UTC time, client tick, resolution, player position and rotation). No image comparison happens; a failure only produces a `SCREENSHOT_FAILED` note and never changes logical PASS/FAIL. Only the first screenshot per execution is kept; when a failure occurs with no screenshot yet, the executor tries to capture the first failed step automatically.

### Multiplayer: declare topology → server places a block → clients observe → sneak sync

Multiplayer tests extend `LatticeMultiplayerTestCase` and use `@LatticeMultiplayerTest` to declare a fixed roster (one dedicated server plus exactly `clients` clients), explicit capabilities per participant, and barrier names. `ParticipantId` values are `server:0`, `client:0`, `client:1`, and so on.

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

Every participant runs the same `execute` method and branches on `ctx.participant()`. Every declared barrier must be called by all participants in declaration order, otherwise PASS validation fails (`session.barriers` must complete one by one). Capabilities are fixed by role policy: the server may declare only `WORLD_TICK`, `SAVE_LOADING`, `SERVER_READ`, `SERVER_FIXTURE_CONTROL`, and `NETWORK_BARRIER`; a client may declare only `WORLD_TICK`, `PLAYER_STATE`, `CLIENT_RENDERING`, `CLIENT_INPUT`, `CLIENT_WORLD_READ`, and `NETWORK_BARRIER`. Declaring a capability unavailable to the role is rejected before launch (for example, a server declaring `CLIENT_WORLD_READ`). A client can control only its own `ctx.player()`; `ctx.player(otherId)` is server-only, an unknown participant reports `UNKNOWN_PARTICIPANT`, and a client controlling a remote player reports `ROLE_API_NOT_AVAILABLE`.

This example has the server place the block directly on behalf of player A, verifying that the authoritative server change replicates to each client. The real repository case `MultiplayerBlockSyncTest` instead has client A call `ctx.player().useItemOn(Q)`, additionally covering the vanilla client prediction and packet path. Neither form fully covers client prediction/rollback, so state that coverage boundary in reports or commit notes.

Why client assertions must read their own `ClientLevel`: `ctx.clientWorld()` samples only the observer's own client world. Snapshots carry `sourceParticipant`, `worldKind=client`, `dimension`, and `sampleTick`, and never return server state. Remote player pose and block updates replicate asynchronously; only a change observed in the observer's local world proves that player actually saw the sync, and that is what catches lost packets or rollbacks. `requireLocal(...)` additionally checks that the snapshot came from the current participant, preventing a server snapshot or another participant's sample from being treated as local client evidence.

Why waits require consecutive stable ticks: `awaitBlock` / `player(...).await` take `(condition, tickBudget, stableTicks)` and require the condition to hold on **consecutive, distinct** client ticks with equal `stableValue` for `stableTicks` samples (the default overload uses 3). A single match does not pass; an intermediate miss resets the count, and exhausting `tickBudget` throws `ClientObservationTimeout`, whose `actual` contains `lastObserved`, `lastTick`, `waitedTicks`, `budgetTicks`, `stableTicks`, `consecutiveTicks`, and `reason`. This rejects states that hit briefly and are rolled back by a later vanilla packet, or that only happen to be sampled on one tick. `stableTicks >= 2` and `tickBudget >= stableTicks` are required; otherwise argument validation fails.

```bash
./gradlew :modules:library:runInGameTests \
  -Ptopology=dedicated -PtestId=my-mp-block-and-sneak \
  -Pclients=2 -PclientMode=headless_client -PlatticeRendererMods=false \
  --no-configuration-cache --no-daemon --console=plain
```

`-Ptopology=dedicated` is mutually exclusive with `-Pbackend`; the same single-selector rule applies; if `-Pclients` is passed it must equal the test's declared `clients` (otherwise `CLIENT_COUNT_MISMATCH`); `-PclientMode` defaults to `headless_client` and also accepts `windowed_client`. The ready-made multiplayer passing ids in this repository are `mp-block-sync` and `mp-sneak-sync`.

## Assertions and evidence

- **Step budget**: `step(id, timeoutTicks, action)` is bounded by both a game-tick budget and a wall-clock timeout (the larger of `timeoutTicks * 250 ms` and at least 5 seconds). Timeout interrupts the runner thread, and if the action still does not return the process is force-stopped with `Runtime.halt(124)`; the step is recorded as `TIMEOUT`. Do not `sleep` or wait indefinitely inside a step; use bounded `world().tick()` loops or multiplayer `await`. The timeout passed to `world().onServerRead` is capped by the current step budget.
- **Lifecycle budget**: `prepare + execute + cleanup` has a 600-second wall watchdog, cleanup has a fixed 5-second budget, world readiness has 360 seconds, and each Gradle wrapper child invocation has 1200 seconds. When `terminalState` is `watchdog_terminated`, check which phase timed out.
- **Assertions**: use `assertTrue(label, condition)` and `assertEquals(label, expected, actual)`. Failures are recorded into the step's `expected` / `actual` and `failure`. A passing execution needs at least one step and all steps must be PASS; an empty test fails with `EMPTY_TEST`.
- **Evidence**: `capture` provides screenshot evidence only and never participates in judging; the report keeps the first screenshot and its metadata. The multiplayer participant facade currently has no screenshot method; client rendering capability is mainly used by single-instance capture.
- **Notes**: in single-instance mode, direct `useItemOn` and similar calls automatically produce `SERVER_DIRECT_*` notes that list uncovered client prediction, OS input, and real packet sequences. For custom notes use `context.reportHandle().note("coverageGap", "server-direct useItemOn does not cover client prediction or rollback")`. It creates a `TEST_NOTE` whose `message` is `key=value` and whose `omittedCoverage` is an empty array, so put the coverage gap in the value text. Notes never affect PASS/FAIL and never replace assertions.

## Running and reading results

Single instance:

```text
build/reports/lattice-test/<runId>/summary.json                          # schema v1 aggregate
build/reports/lattice-test/<runId>/<testIdSlug>/<backend>/report.json   # schema v1 execution
build/reports/lattice-test/<runId>/<testIdSlug>/<backend>/screenshots/   # PNGs from capture
```

Multiplayer:

```text
build/reports/lattice-test/<runId>/summary.json                                      # schema v2 aggregate
build/reports/lattice-test/<runId>/<testIdSlug>/<topologyRunId>/topology-report.json # schema v2 topology
build/reports/lattice-test/<runId>/<testIdSlug>/<topologyRunId>/participants/<role>-<index>/report.json
build/testkit-mp/<runId>/<topologyRunId>/                                          # raw stdout, launch specs, process observations
```

The Gradle task exits 0 only when every planned item is a valid PASS; single-instance failure throws `GradleException` with the `summary.json` path, while multiplayer failure throws `GradleException` with the `build/testkit-mp/<runId>/run.json` path (and logs `TESTKIT_MP_RUN`; its `summary.json` lives under `build/reports/lattice-test/<runId>/`). `summary.json` is the run-level aggregate; do not stop at its top-level `status`:

- In the single-instance `summary.json`, `executionReports[]` points at each `report.json` with `status`, `exitCode`, `processExitCode`, and `terminalState`; `totalCount`/`passedCount`/`failedCount`/`notRunCount` are recomputed from referenced reports, and `notRunCount` is a subset of failed items whose `processTermination` is `not_started`.
- In the multiplayer `summary.json`, `topologyReports[]` points at `topology-report.json`; the topology report has `expectedCount`, `passedCount`, `failedCount`, `missingCount`, `notStartedCount`, `participantReports[]`, and `failure`. On failure, look at `failure.originParticipant` first for the root cause; other participants are often collateral `peer_aborted`.
- Each execution/participant report has `status`, `terminalState`, `exitCode`, `processExitCode`, `processTermination`, `cleanupStatus`, `summary` (`stepCount`, `passedSteps`, `failedSteps`, `timedOutSteps`, `cancelledSteps`, `firstFailedStepId`), `result.steps[]`, `result.failure`, `screenshots`, and `notes`. Steps contain `status`, `movementMode` (`input`/`teleport`/`none`), `startTick`/`endTick`, `expected`/`actual`, and `failure`; `requestedPos`/`serverReceivedPos`/`actualPos` hold movement evidence.
- Reports are strict closed-set JSON. Schema v1 and v2 must not be mixed or hand-edited; an invalid report is preserved as `report.invalid.json`, and a process crash after a PASS candidate preserves the original as `report.pre-crash.json`.

Failure triage order:

1. Check `terminalState`: `completed` means the test body ran (look at steps/assertions); `preflight_rejected` failed before launch; `launch_failed` is a host/world-readiness or startup failure; `watchdog_terminated` is a timeout kill; `process_crashed` means the process exited non-zero after writing the report; `report_validation_failed` means the report itself is invalid. Multiplayer also has `peer_aborted` and `session_failed`.
2. Check `phase`, `code`, and `message` in `result.failure` (or the participant's `result.failure`), then `expected`/`actual`. A step assertion failure is usually `phase=step` with `code=TEST_FAILURE` or a specific prefixed test failure code; the failed step's `result.steps[].failure` has the same fields.
3. Check `summary.firstFailedStepId` and that step's `actual`. For multiplayer also check `failure.originParticipant`, `missingCount`, and `notStartedCount` in `topology-report.json`, plus each participant's `terminalState`/`processTermination`.
4. For independent review, check `notes` and raw logs: in single-instance mode the summary's `consoleLogPath`/`clientLogPath` are `null`; multiplayer participant directories copy `console.log` and the client's `client.log`, and raw output lives under `build/testkit-mp/`.

## Common failures

- **Missing save or hash mismatch**: fails before the game starts with `terminalState=preflight_rejected`, `result.failure.phase=fixture_preflight`, `code=fixture_preflight_failed`, `fixture.status=failed`, `processTermination=not_started`, and no steps. `failure.message` uses the stable template, for example `fixture=<id> stage=preflight expected=sha256:<hash> actual=sha256:<actual> cause=SHA-256 mismatch`. A missing directory or `fixture.json`, `allowedTestIds`/`allowedTags` not containing the current test, a `minecraftVersion` mismatch, a ZIP without root `level.dat`, or forbidden ZIP entries all end up here. Whenever `world.zip` changes, update `sha256`; never work around it by editing the master save.
- **`BackupConfirmScreen` not auto-confirmed and timing out**: if the backup confirmation screen appears when the world opens, the host automatically finds the single `selectWorld.backupJoinConfirmButton` button and presses it, waiting up to 5 seconds for the screen to disappear. Zero or multiple matching buttons report `BACKUP_CONFIRM_BUTTON_INVALID`; still being on the screen 5 seconds after pressing reports `BACKUP_CONFIRM_NOT_DISMISSED`; not becoming ready within 360 seconds reports `WORLD_READY_TIMEOUT`. All are `phase=world_ready` startup failures (`terminalState=launch_failed`). Long stalls usually mean a locked window/screen, resource loading not finished, or a resource pack that changed the translation key; check the game log and whether it is really sitting on the welcome/backup screen, then check whether the fixture's `experimentalSettings` or version triggers the prompt. When the fixture world becomes ready the host also verifies the actual world directory, `level.dat`, `DataVersion`, and dimension set, reporting `FIXTURE_WORLD_PATH_MISMATCH`, `FIXTURE_LEVEL_DAT_MISSING`, `FIXTURE_DATA_VERSION_MISMATCH`, or `FIXTURE_DIMENSIONS_MISMATCH`.
- **Iris/Sodium disabled in the submitted child build**: `modules/library/build.gradle` defaults `latticeRendererMods` to `false` whenever `lattice.test.id` or a test selector is present, so the child build started by `runInGameTests` does not load Iris/Sodium by default. An explicit `-PlatticeRendererMods=true` takes precedence and is forwarded by `runInGameTests`. Report `notes` record `RENDERER_MODS_DISABLED` or `RENDERER_MODS_ENABLED` with `omittedCoverage: ["Sodium/Iris 渲染链路未覆盖"]`; even when enabled, this MVP chain has not validated the production Sodium/Iris rendering combination. The generic testkit plugin does not know this property; it is the consumer's (library's) own switch. Do not assume renderer mods are loaded in rendering acceptance tests: enable them explicitly and provide compatible Iris/Sodium JARs when needed; keep them off for unrelated tests to reduce launch failure surface.
- **`walkTo` does not exist**: `TestPlayer` has no `walkTo` or pathfinding method. Position with `teleportTo(Vec3)`; drive test input with `moveToward(Vec3)` plus a `world().tick()` loop and `finally { player().stopMoving(); }`; aim with `lookAt(BlockPos)`. `moveToward` only holds movement keys in the current facing direction and does not avoid obstacles; player movement is reported as `movementMode=teleport` or `input`. A compile error saying `walkTo` does not exist is expected, not a missing dependency.
- **Client and server state out of sync**: troubleshoot in this order and do not turn a client assertion green using a server snapshot:
  1. Find `failure.originParticipant` and `participantReports[]` in `topology-report.json`; inspect the root-cause participant's steps first, not the other members marked `peer_aborted`.
  2. Read the failed step's `actual`. For `ClientObservationTimeout`, it contains `sourceParticipant` (must equal the observer itself), `worldKind=client`, `lastObserved`, `lastTick`, `waitedTicks`/`budgetTicks`, `stableTicks`/`consecutiveTicks`, and `reason`. A stale `lastObserved` means the update never arrived or was dropped; `reason=tick_budget_exhausted` means the tick budget ran out, while `wall_clock_limit` is the wall-clock fallback.
  3. Verify the observation came from that client's own `ctx.clientWorld()` and passed `requireLocal(...)`. Reading server state or another participant's snapshot does not prove this client saw the change.
  4. Verify preconditions: is the client chunk loaded (otherwise `CLIENT_CHUNK_NOT_LOADED`), did the player teleport into reach and receive/select the item, is the dimension the same, and did all participants pass `setup`/`baseline` and other barriers in order. If no side receives an update, first check whether the server action step actually ran and passed.
  5. Confirm `-Pclients` matches the declaration and every participant declared the capabilities used by its facade; `CLIENT_WORLD_READ` is client-only and `SERVER_*` capabilities are server-only. Fix the sync chain or choose a sensible observation budget; do not sleep inside the test or read server state directly.
