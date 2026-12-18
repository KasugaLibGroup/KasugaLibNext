package cn.kycraft.lattice.testkit;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import cn.kycraft.lattice.testkit.internal.ExecutionSinkForwarder;
import cn.kycraft.lattice.testkit.internal.GameOperations;
import cn.kycraft.lattice.testkit.internal.RuntimeEnvironmentMetadata;
import cn.kycraft.lattice.testkit.internal.TestLaunchConfig;
import net.minecraft.client.Minecraft;
import cn.kycraft.lattice.testkit.report.ReportCodec;
import cn.kycraft.lattice.testkit.report.ReportModels;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.TimeUnit;

/** Resolves the generated manifest, executes one test, and writes the terminal execution report. */
public final class TestRunner {
    private static final String MANIFEST = "META-INF/lattice/test-manifest-v1.json";
    private final TestLaunchConfig config;
    private final Discovery discovery;
    private final Throwable discoveryFailure;
    private final ReportModels.Environment environment;

    public TestRunner(TestLaunchConfig config) {
        this(config, RuntimeEnvironmentMetadata.capture(null));
    }

    public TestRunner(TestLaunchConfig config, ReportModels.Environment environment) {
        this.config = Objects.requireNonNull(config);
        this.environment = Objects.requireNonNull(environment);
        Discovery found = null; Throwable failure = null;
        try { found = discover(config); } catch (Throwable t) { failure = t; }
        this.discovery = found; this.discoveryFailure = failure;
    }

    public static Discovery discover(TestLaunchConfig config) throws Exception {
        ClassLoader loader = Thread.currentThread().getContextClassLoader();
        try (InputStream stream = loader.getResourceAsStream(MANIFEST)) {
            if (stream == null) throw new IllegalStateException("TEST_MANIFEST_MISSING: " + MANIFEST);
            JsonElement parsed = JsonParser.parseReader(new InputStreamReader(stream, StandardCharsets.UTF_8));
            if (!parsed.isJsonObject()) throw new IllegalStateException("TEST_MANIFEST_INVALID: top-level JSON must be an object");
            JsonObject root = parsed.getAsJsonObject();
            exactKeys(root, Set.of("schemaVersion", "entries"), "manifest");
            if (integer(root, "schemaVersion") != 1) throw new IllegalStateException("TEST_MANIFEST_VERSION_UNSUPPORTED: schemaVersion must be 1");
            JsonArray entries = root.getAsJsonArray("entries"); if (entries == null) throw new IllegalStateException("TEST_MANIFEST_INVALID: entries missing");
            List<ManifestEntry> all = new ArrayList<>(); Set<String> ids = new HashSet<>();
            for (JsonElement element : entries) {
                if (!element.isJsonObject()) throw new IllegalStateException("TEST_MANIFEST_INVALID: each entry must be an object");
                JsonObject object = element.getAsJsonObject();
                exactKeys(object, Set.of("id", "class", "tags", "fixtureId", "backends", "requires"), "manifest entry");
                ManifestEntry entry = new ManifestEntry(text(object,"id"), text(object,"class"), strings(object,"tags"), text(object,"fixtureId"), strings(object,"backends"), strings(object,"requires"));
                if (!ids.add(entry.id)) throw new IllegalStateException("TEST_MANIFEST_DUPLICATE_ID: " + entry.id);
                all.add(entry);
            }
            List<ManifestEntry> matching = all.stream().filter(e -> e.id.equals(config.id()) || e.className.equals(config.id())).toList();
            if (matching.size() != 1) throw new IllegalStateException("TEST_NOT_FOUND_OR_AMBIGUOUS: requested=" + config.id() + " matches=" + matching.size());
            ManifestEntry entry = matching.get(0);
            Class<?> raw = Class.forName(entry.className, false, loader);
            if (!LatticeTestCase.class.isAssignableFrom(raw)) throw new IllegalStateException("TEST_CLASS_INVALID: " + entry.className + " does not extend LatticeTestCase");
            @SuppressWarnings("unchecked") Class<? extends LatticeTestCase> type = (Class<? extends LatticeTestCase>) raw;
            LatticeTest declaration = type.getAnnotation(LatticeTest.class);
            if (declaration == null) throw new IllegalStateException("TEST_ANNOTATION_MISSING: " + entry.className);
            List<String> declaredBackends = java.util.Arrays.stream(declaration.backends()).map(Enum::name).toList();
            List<String> declaredCapabilities = java.util.Arrays.stream(declaration.requires()).map(Enum::name).toList();
            if (!declaration.id().equals(entry.id) || !java.util.Arrays.asList(declaration.tags()).equals(entry.tags) || !declaration.fixtureId().equals(entry.fixtureId)
                    || !declaredBackends.equals(normalizeEnums(entry.backends)) || !declaredCapabilities.equals(normalizeEnums(entry.requires)))
                throw new IllegalStateException("TEST_MANIFEST_ANNOTATION_MISMATCH: " + entry.className);
            if (declaration.backends().length == 0) throw new IllegalStateException("TEST_BACKENDS_EMPTY: " + entry.id);
            if (!entry.id.equals(config.id()) && !entry.className.equals(config.id())) throw new IllegalStateException("TEST_IDENTITY_MISMATCH: " + config.id());
            if (!declaration.id().equals(config.requestedTestId()) && !entry.className.equals(config.requestedTestId())) throw new IllegalStateException("REQUESTED_TEST_IDENTITY_MISMATCH: " + config.requestedTestId());
            if (!entry.fixtureId.equals(value(config.fixtureId()))) throw new IllegalStateException("FIXTURE_IDENTITY_MISMATCH: expected=" + entry.fixtureId + " actual=" + config.fixtureId());
            if (java.util.Arrays.stream(declaration.backends()).noneMatch(value -> value == config.backend())) throw new IllegalStateException("BACKEND_NOT_DECLARED: " + config.backend());
            if (config.requestedBackend() != null && config.requestedBackend() != ReportModels.BackendRequest.ALL && !config.requestedBackend().name().equals(config.backend().name())) throw new IllegalStateException("REQUESTED_BACKEND_MISMATCH: " + config.requestedBackend());
            return new Discovery(type, declaration, entry);
        }
    }

    /** Writes a launch/world-ready failure even when no test body could be started. */
    public int failStartup(ReportModels.FailurePhase phase, Throwable thrown) {
        ReportModels.Failure failure = failure(phase, thrown);
        List<ExecutionEnvironment> declared = discovery == null ? List.of() : List.of(discovery.declaration.backends());
        List<TestCapability> requires = discovery == null ? List.of() : List.of(discovery.declaration.requires());
        String className = discovery == null ? null : discovery.type.getName();
        List<String> tags = discovery == null ? List.of() : List.of(discovery.declaration.tags());
        String testId = discovery == null ? config.id() : discovery.declaration.id();
        String started = phase == ReportModels.FailurePhase.PREFLIGHT || phase == ReportModels.FailurePhase.FIXTURE_PREFLIGHT ? null : Instant.now().toString();
        ReportModels.TerminalState terminal = phase == ReportModels.FailurePhase.PREFLIGHT
                || phase == ReportModels.FailurePhase.FIXTURE_PREFLIGHT
                || phase == ReportModels.FailurePhase.BACKEND_SELECTION
                ? ReportModels.TerminalState.PREFLIGHT_REJECTED : ReportModels.TerminalState.LAUNCH_FAILED;
        ReportModels.Execution execution = buildExecution(testId, className, tags, declared, requires, List.of(), failure, 0,
                ReportModels.CleanupStatus.NOT_STARTED, terminal, started, 1, startupFixtureStatus(phase));
        try { write(execution); } catch (Exception writeFailure) { thrown.addSuppressed(writeFailure); System.err.println("TEST_REPORT_WRITE_FAILED " + writeFailure); }
        System.err.println("TEST_FAIL test=" + testId + " phase=" + phase + " error=" + thrown);
        return 1;
    }

    int execute(ClientServerBackend backend, ExecutionSinkForwarder forwarder) {
        if (discoveryFailure != null) return failStartup(ReportModels.FailurePhase.PREFLIGHT, discoveryFailure);
        return execute(backend, forwarder, TestLifecycleWatchdog.start(Thread.currentThread()));
    }

    /** Executes under a lifecycle watchdog installed by the event host before discovery. */
    int execute(ClientServerBackend backend, ExecutionSinkForwarder forwarder, TestLifecycleWatchdog watchdog) {
        Objects.requireNonNull(watchdog, "watchdog");
        if (discoveryFailure != null) {
            try { return failStartup(ReportModels.FailurePhase.PREFLIGHT, discoveryFailure); }
            finally { watchdog.complete(); }
        }
        long begin = System.nanoTime(); Instant started = Instant.now();
        TestCaseExecutor executor = new TestCaseExecutor(discovery.declaration.id(), config.backend(), capabilities(discovery.declaration.requires()),
                backendCapabilities(config.backend()), backend, stableSeed(discovery.declaration.id(), discovery.declaration.fixtureId()));
        forwarder.attach(executor);
        int exit = 1;
        ReportModels.Execution execution;
        try {
            var constructor = discovery.type.getDeclaredConstructor(); constructor.setAccessible(true);
            LatticeTestCase test = constructor.newInstance();
            Optional<SaveRef> fixture = config.fixtureId() == null ? Optional.empty() : Optional.of(new SaveRef(config.fixtureWorldId()));
            executor.execute(test, fixture);
            ReportModels.Status status = executor.failure() == null && !executor.steps().isEmpty() && executor.steps().stream().allMatch(s -> s.status() == ReportModels.StepStatus.PASS) ? ReportModels.Status.PASS : ReportModels.Status.FAIL;
            execution = buildExecution(discovery.declaration.id(), discovery.type.getName(), List.of(discovery.declaration.tags()),
                    List.of(discovery.declaration.backends()), List.of(discovery.declaration.requires()), executor.steps(), executor.failure(),
                    TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - begin), executor.cleanupStatus(), ReportModels.TerminalState.COMPLETED,
                    started.toString(), exitCode(status), fixtureStatus(), executor.screenshots(), executor.notes(), status);
        } catch (Throwable failure) {
            ReportModels.Failure reportFailure = failure(ReportModels.FailurePhase.EXECUTE, failure);
            execution = buildExecution(discovery.declaration.id(), discovery.type.getName(), List.of(discovery.declaration.tags()),
                    List.of(discovery.declaration.backends()), List.of(discovery.declaration.requires()), executor.steps(), reportFailure,
                    TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - begin), executor.cleanupStatus(), ReportModels.TerminalState.COMPLETED,
                    started.toString(), 1, fixtureStatus(), executor.screenshots(), executor.notes(), ReportModels.Status.FAIL);
            System.err.println("TEST_FAIL test=" + discovery.declaration.id() + " error=" + failure);
        }
        if (watchdog.expired()) execution = withWatchdogFailure(execution);
        try {
            write(execution);
            exit = execution.exitCode();
            System.out.println((exit == 0 ? "TEST_PASS" : "TEST_FAIL") + " test=" + execution.testId() + " steps=" + execution.summary().stepCount() + " report=" + config.reportDir().resolve("report.json"));
        } catch (Throwable writeFailure) {
            System.err.println("TEST_REPORT_WRITE_FAILED " + writeFailure);
        } finally { watchdog.complete(); watchdog.close(); }
        return exit;
    }

    private static ReportModels.Execution withWatchdogFailure(ReportModels.Execution value) {
        ReportModels.Failure failure = value.result().failure();
        if (failure == null) failure = new ReportModels.Failure(ReportModels.FailurePhase.EXECUTE,
                "TEST_LIFECYCLE_TIMEOUT", "The 600 second lifecycle watchdog expired", null, null, null);
        return new ReportModels.Execution(value.schemaVersion(), value.reportType(), value.runId(), value.requestedTestId(),
                value.testId(), value.className(), value.tags(), value.backend(), value.selectedBackend(), value.declaredBackends(),
                value.declaredCapabilities(), value.backendCapabilities(), value.requestedBackend(), value.selectionReason(),
                value.unrunBackends(), value.startedAt(), value.durationMs(), ReportModels.Status.FAIL,
                ReportModels.TerminalState.WATCHDOG_TERMINATED, 1, null, ReportModels.ProcessTermination.UNKNOWN,
                value.environment(), value.fixture(), value.cleanupStatus(), value.summary(),
                new ReportModels.Result(value.result().steps(), failure), value.screenshots(), value.notes());
    }

    private ReportModels.Execution buildExecution(String testId, String className, List<String> tags, List<ExecutionEnvironment> declared,
            List<TestCapability> requires, List<ReportModels.Step> steps, ReportModels.Failure failure, long duration,
            ReportModels.CleanupStatus cleanup, ReportModels.TerminalState terminal, String started, int ignoredExit,
            ReportModels.FixtureStatus fixtureStatus) {
        ReportModels.Status status = failure == null && !steps.isEmpty() && steps.stream().allMatch(s -> s.status() == ReportModels.StepStatus.PASS) ? ReportModels.Status.PASS : ReportModels.Status.FAIL;
        return buildExecution(testId, className, tags, declared, requires, steps, failure, duration, cleanup, terminal, started, exitCode(status), fixtureStatus, List.of(), List.of(), status);
    }
    ReportModels.Execution buildExecution(String testId, String className, List<String> tags, List<ExecutionEnvironment> declared,
            List<TestCapability> requires, List<ReportModels.Step> steps, ReportModels.Failure failure, long duration,
            ReportModels.CleanupStatus cleanup, ReportModels.TerminalState terminal, String started, int exit,
            ReportModels.FixtureStatus fixtureStatus, List<ReportModels.Screenshot> screenshots, List<ReportModels.Note> notes, ReportModels.Status status) {
        int passed = (int) steps.stream().filter(s -> s.status() == ReportModels.StepStatus.PASS).count();
        int failed = (int) steps.stream().filter(s -> s.status() == ReportModels.StepStatus.FAIL).count();
        int timeout = (int) steps.stream().filter(s -> s.status() == ReportModels.StepStatus.TIMEOUT).count();
        int cancelled = (int) steps.stream().filter(s -> s.status() == ReportModels.StepStatus.CANCELLED).count();
        String firstFailed = steps.stream().filter(s -> s.status() != ReportModels.StepStatus.PASS).map(ReportModels.Step::id).findFirst().orElse(null);
        List<ReportModels.Note> executionNotes = new ArrayList<>(notes);
        executionNotes.add(rendererModsNote());
        List<ReportModels.Backend> declaredBackendNames = declared.stream().map(TestRunner::reportBackend).toList();
        List<String> requiredNames = requires.stream().map(Enum::name).toList();
        List<String> backendCaps = backendCapabilities(config.backend()).stream().map(Enum::name).toList();
        return new ReportModels.Execution(1, "execution", config.runId(), config.requestedTestId(), testId, className, tags,
                reportBackend(config.backend()), reportBackend(config.backend()), declaredBackendNames, requiredNames, backendCaps,
                config.requestedBackend(), config.selectionReason(), config.unrunBackends().stream().map(TestRunner::reportBackend).toList(),
                started, Math.max(0, duration), status, terminal, exit, null, ReportModels.ProcessTermination.UNKNOWN,
                environment, new ReportModels.Fixture(config.fixtureId(), config.fixtureSha256(), config.fixturePath() == null ? null : config.fixturePath().toString(), fixtureStatus), cleanup, new ReportModels.StepSummary(steps.size(), passed, failed, timeout, cancelled, firstFailed, null, null),
                new ReportModels.Result(steps, failure), screenshots, executionNotes);
    }

    private ReportModels.Note rendererModsNote() {
        ReportModels.ModInfo iris = environment.mods().stream().filter(mod -> mod.id().equalsIgnoreCase("iris")).findFirst().orElse(null);
        ReportModels.ModInfo sodium = environment.mods().stream().filter(mod -> mod.id().equalsIgnoreCase("sodium")).findFirst().orElse(null);
        boolean enabled = iris != null || sodium != null;
        String message = rendererStatus("Iris", "iris", iris) + "; "
                + rendererStatus("Sodium", "sodium", sodium)
                + "; this MVP has not validated the production Sodium/Iris rendering chain.";
        return new ReportModels.Note(null, enabled ? "RENDERER_MODS_ENABLED" : "RENDERER_MODS_DISABLED",
                message, List.of("Sodium/Iris 渲染链路未覆盖"));
    }

    private static String rendererStatus(String label, String expectedId, ReportModels.ModInfo mod) {
        if (mod == null) return label + ": not loaded (id=" + expectedId + ", version=unavailable)";
        return label + ": loaded (id=" + mod.id() + ", version=" + mod.version() + ")";
    }

    private void write(ReportModels.Execution execution) throws Exception { Files.createDirectories(config.reportDir()); new ReportCodec().writeExecution(config.reportDir().resolve("report.json"), execution); }
    private ReportModels.Fixture fixture() { return new ReportModels.Fixture(config.fixtureId(), config.fixtureSha256(), config.fixturePath() == null ? null : config.fixturePath().toString(), fixtureStatus()); }
    private ReportModels.FixtureStatus fixtureStatus() { return config.fixtureId() == null ? ReportModels.FixtureStatus.NOT_USED : ReportModels.FixtureStatus.LOADED; }
    private ReportModels.FixtureStatus startupFixtureStatus(ReportModels.FailurePhase phase) {
        if (config.fixtureId() == null) return ReportModels.FixtureStatus.NOT_USED;
        if (phase == ReportModels.FailurePhase.WORLD_READY || phase == ReportModels.FailurePhase.FIXTURE_PREFLIGHT) return ReportModels.FixtureStatus.FAILED;
        if (phase == ReportModels.FailurePhase.BACKEND_SELECTION) return ReportModels.FixtureStatus.PREPARED;
        return ReportModels.FixtureStatus.LOADED;
    }
    private static Set<TestCapability> backendCapabilities(ExecutionEnvironment environment) { return environment == ExecutionEnvironment.GAMETEST ? Set.of() : EnumSet.allOf(TestCapability.class); }
    private static Set<TestCapability> capabilities(TestCapability[] capabilities) { return capabilities.length == 0 ? Set.of() : EnumSet.copyOf(List.of(capabilities)); }
    private static long stableSeed(String testId, String fixtureId) { return 0x9E3779B97F4A7C15L ^ Objects.hash(testId, fixtureId == null ? "" : fixtureId); }
    private static int exitCode(ReportModels.Status status) { return status == ReportModels.Status.PASS ? 0 : 1; }
    private static ReportModels.Backend reportBackend(ExecutionEnvironment environment) { return ReportModels.Backend.valueOf(environment.name()); }
    private static String value(String value) { return value == null ? "" : value; }
    private static int integer(JsonObject object, String key) { return object.get(key).getAsInt(); }
    private static String text(JsonObject object, String key) { JsonElement value = object.get(key); if (value == null || value.isJsonNull()) throw new IllegalStateException("TEST_MANIFEST_INVALID: " + key + " missing"); return value.getAsString(); }
    private static void exactKeys(JsonObject object, Set<String> expected, String where) {
        Set<String> actual = new HashSet<>(object.keySet());
        if (!actual.equals(expected)) throw new IllegalStateException("TEST_MANIFEST_INVALID: " + where + " keys expected=" + expected + " actual=" + actual);
    }
    private static List<String> strings(JsonObject object, String key) { JsonArray array = object.getAsJsonArray(key); if (array == null) throw new IllegalStateException("TEST_MANIFEST_INVALID: " + key + " missing"); List<String> result = new ArrayList<>(); array.forEach(v -> result.add(v.getAsString())); return List.copyOf(result); }
    private static List<String> normalizeEnums(List<String> values) { return values.stream().map(v -> v.toUpperCase().replace('-', '_')).toList(); }
    private static ReportModels.Failure failure(ReportModels.FailurePhase phase, Throwable thrown) { String message = thrown.getMessage() == null ? thrown.toString() : thrown.getMessage(); String code = message.contains(":") ? message.substring(0, message.indexOf(':')).trim() : "LAUNCH_FAILED"; StringWriter stack = new StringWriter(); thrown.printStackTrace(new PrintWriter(stack)); return new ReportModels.Failure(phase, code, message, null, null, stack.toString()); }

    public static final class Discovery {
        private final Class<? extends LatticeTestCase> type; private final LatticeTest declaration; private final ManifestEntry entry;
        private Discovery(Class<? extends LatticeTestCase> type, LatticeTest declaration, ManifestEntry entry) { this.type=type; this.declaration=declaration; this.entry=entry; }
    }
    private record ManifestEntry(String id, String className, List<String> tags, String fixtureId, List<String> backends, List<String> requires) {}
}
