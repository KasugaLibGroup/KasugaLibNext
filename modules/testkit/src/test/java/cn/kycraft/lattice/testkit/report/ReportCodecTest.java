package cn.kycraft.lattice.testkit.report;

import static cn.kycraft.lattice.testkit.report.ReportModels.*;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ReportCodecTest {
  @TempDir Path temporary;
  private final ReportCodec codec = new ReportCodec();

  @Test void writesAndReadsStrictExecutionWithLowerCaseSchemaEnums() throws Exception {
    Path report = temporary.resolve("report.json");
    Execution value = passingExecution();
    codec.writeExecution(report, value);
    String json = Files.readString(report);
    assertTrue(json.contains("\"status\":\"PASS\""));
    assertTrue(json.contains("\"backend\":\"headless_client\""));
    assertEquals(value, codec.readExecution(report));
    codec.validateExecution(codec.readExecution(report), expectation());
  }

  @Test void rejectsMissingUnknownDuplicateKeysAndTrailingGarbage() throws Exception {
    Path report = temporary.resolve("report.json");
    codec.writeExecution(report, passingExecution());
    String valid = Files.readString(report);
    Files.writeString(report, valid.replace("\"className\":\"sample.Case\",", ""));
    assertThrows(IOException.class, () -> codec.readExecution(report), "nullable keys are still required");
    Files.writeString(report, valid.replace("{\"schemaVersion\":", "{\"unexpected\":true,\"schemaVersion\":"));
    assertThrows(IOException.class, () -> codec.readExecution(report));
    Files.writeString(report, valid.replace("\"runId\":\"run-1\",", "\"runId\":\"run-1\",\"runId\":\"run-1\","));
    assertThrows(IOException.class, () -> codec.readExecution(report));
    Files.writeString(report, valid + " garbage");
    assertThrows(IOException.class, () -> codec.readExecution(report));
    Files.writeString(report, "{]");
    assertThrows(IOException.class, () -> codec.readExecution(report));
  }

  @Test void rejectsEmptyPassAndStepCountMismatch() throws Exception {
    Execution emptyPass = passingExecution(List.of());
    Path report = temporary.resolve("report.json");
    codec.writeExecution(report, emptyPass);
    assertThrows(IOException.class, () -> codec.validateExecution(codec.readExecution(report), expectation()));

    codec.writeExecution(report, passingExecution());
    Files.writeString(report, Files.readString(report).replace("\"passedSteps\":1", "\"passedSteps\":0"));
    assertThrows(IOException.class, () -> codec.readExecution(report));
  }

  @Test void candidatePassWithUnknownExitIsReadableButCannotValidateAsFinal() throws Exception {
    Execution candidate = passingExecution();
    candidate = withProcessObservation(candidate, null, ProcessTermination.UNKNOWN);
    Path report = temporary.resolve("candidate.json");
    codec.writeExecution(report, candidate);
    assertNotNull(codec.readExecution(report));
    Execution finalCandidate = candidate;
    assertThrows(IOException.class, () -> codec.validateExecution(finalCandidate, expectation()));
  }

  @Test void acceptsUnknownExitFailWithNullableProcessObservationAndRequiresIncompleteWatchdogCleanup() throws Exception {
    Failure failure = new Failure(FailurePhase.LAUNCH, "PROCESS_UNOBSERVED", "process exit was not observed", null, null, null);
    ExecutionExpectation expected = new ExecutionExpectation("run-1", "case-1", "case-1", "sample.Case", List.of("smoke"),
        null, null, List.of(Backend.HEADLESS_CLIENT), List.of("WORLD_TICK"), List.of(), null,
        SelectionReason.LAUNCH_NOT_STARTED, List.of());
    Execution execution = new Execution(1, "execution", "run-1", "case-1", "case-1", "sample.Case", List.of("smoke"),
        null, null, List.of(Backend.HEADLESS_CLIENT), List.of("WORLD_TICK"), List.of(), null, SelectionReason.LAUNCH_NOT_STARTED, List.of(),
        null, 0, Status.FAIL, TerminalState.LAUNCH_FAILED, 1, null, ProcessTermination.UNKNOWN,
        new Environment("linux", "x86_64", "21", "1.21.1", null, List.of(), List.of()),
        new Fixture(null, null, null, FixtureStatus.NOT_USED), CleanupStatus.INCOMPLETE,
        new StepSummary(0, 0, 0, 0, 0, null, null, null), new Result(List.of(), failure), List.of(), List.of());
    Path report = temporary.resolve("unknown-fail.json");
    codec.writeExecution(report, execution);
    codec.validateExecution(codec.readExecution(report), expected);

    Execution watchdog = withTerminalAndCleanup(execution, TerminalState.WATCHDOG_TERMINATED, CleanupStatus.INCOMPLETE);
    codec.validateExecution(watchdog, expected);
    Execution badWatchdog = withTerminalAndCleanup(execution, TerminalState.WATCHDOG_TERMINATED, CleanupStatus.FAILED);
    assertThrows(IOException.class, () -> codec.validateExecution(badWatchdog, expected));
  }

  @Test void dynamicValuesAreJsonOnlyDeeplyImmutableAndSorted() {
    List<Object> nested = new ArrayList<>(List.of("before"));
    Map<String, Object> dynamic = new LinkedHashMap<>();
    dynamic.put("z", nested);
    dynamic.put("a", 1);
    Step step = passingStep(dynamic);
    nested.set(0, "after");
    assertEquals(List.of("before"), ((Map<?, ?>) step.expected()).get("z"));
    assertEquals(List.of("a", "z"), new ArrayList<>(((Map<?, ?>) step.expected()).keySet()));
    assertThrows(UnsupportedOperationException.class, () -> addMapEntry((Map<?, ?>) step.expected()));
    assertThrows(UnsupportedOperationException.class, () -> addListEntry(((Map<?, ?>) step.expected()).get("z")));
    assertThrows(IllegalArgumentException.class, () -> passingStep(new Object()));
    assertThrows(IllegalArgumentException.class, () -> passingStep(Double.POSITIVE_INFINITY));
  }

  @Test void aggregateRereadsEachExecutionAndRecomputesReferenceIdentityAndCounts() throws Exception {
    Path report = temporary.resolve("reports/test/report.json");
    codec.writeExecution(report, passingExecution());
    String relative = temporary.relativize(report).toString();
    ExecutionRef ref = new ExecutionRef("case-1", Backend.HEADLESS_CLIENT, relative, Status.PASS, 0, 0, TerminalState.COMPLETED);
    Aggregate aggregate = new Aggregate(1, "aggregate", "run-1", null, "2026-12-14T00:00:00Z", 4,
        Status.PASS, 0, List.of(ref), 1, 1, 0, 0, null);
    ReportCodec rooted = new ReportCodec(temporary);
    rooted.validateAggregate(aggregate, List.of(new PlannedExecution(expectation(), relative)));
    Aggregate badCount = new Aggregate(1, "aggregate", "run-1", null, "2026-12-14T00:00:00Z", 4,
        Status.PASS, 0, List.of(ref), 1, 0, 1, 0, null);
    assertThrows(IOException.class, () -> rooted.validateAggregate(badCount, List.of(new PlannedExecution(expectation(), relative))));
  }

  @Test void aggregateNotRunCountCountsOnlyValidatedNotStartedFailures() throws Exception {
    Path report = temporary.resolve("reports/not-run/report.json");
    Failure failure = new Failure(FailurePhase.PREFLIGHT, "FIXTURE_INVALID", "fixture rejected", null, null, null);
    Execution execution = new Execution(1, "execution", "run-1", "case-1", "case-1", null, List.of(),
        null, Backend.HEADLESS_CLIENT, List.of(Backend.HEADLESS_CLIENT), List.of("WORLD_TICK"), List.of(), null,
        SelectionReason.PREFLIGHT_REJECTED, List.of(Backend.HEADLESS_CLIENT), null, 0, Status.FAIL,
        TerminalState.PREFLIGHT_REJECTED, 1, null, ProcessTermination.NOT_STARTED,
        new Environment("linux", "x86_64", "21", "1.21.1", null, List.of(), List.of()),
        new Fixture(null, null, null, FixtureStatus.NOT_USED), CleanupStatus.NOT_STARTED,
        new StepSummary(0, 0, 0, 0, 0, null, null, null), new Result(List.of(), failure), List.of(), List.of());
    ExecutionExpectation expected = new ExecutionExpectation("run-1", "case-1", "case-1", null, List.of(), null,
        Backend.HEADLESS_CLIENT, List.of(Backend.HEADLESS_CLIENT), List.of("WORLD_TICK"), List.of(), null,
        SelectionReason.PREFLIGHT_REJECTED, List.of(Backend.HEADLESS_CLIENT));
    codec.writeExecution(report, execution);
    String relative = temporary.relativize(report).toString();
    ExecutionRef ref = new ExecutionRef("case-1", null, relative, Status.FAIL, 1, null, TerminalState.PREFLIGHT_REJECTED);
    Aggregate aggregate = new Aggregate(1, "aggregate", "run-1", null, "2026-12-14T00:00:00Z", 5,
        Status.FAIL, 1, List.of(ref), 1, 0, 1, 1, null);
    ReportCodec rooted = new ReportCodec(temporary);
    List<PlannedExecution> plan = List.of(new PlannedExecution(expected, relative));
    rooted.validateAggregate(aggregate, plan);
    Aggregate wrongNotRun = new Aggregate(1, "aggregate", "run-1", null, "2026-12-14T00:00:00Z", 5,
        Status.FAIL, 1, List.of(ref), 1, 0, 1, 0, null);
    assertThrows(IOException.class, () -> rooted.validateAggregate(wrongNotRun, plan));
  }

  @Test void validatesAndRoundTripsPreflightFailureForAnEmptyPlan() throws Exception {
    Failure failure = new Failure(FailurePhase.PREFLIGHT, "MANIFEST_UNREADABLE", "cannot enumerate test plan", null, null, null);
    Aggregate aggregate = new Aggregate(1, "aggregate", "run-empty", null, "2026-12-14T00:00:00Z", 0,
        Status.FAIL, 1, List.of(), 0, 0, 0, 0, failure);
    Path path = temporary.resolve("empty-plan-summary.json");
    ReportCodec rooted = new ReportCodec(temporary);
    rooted.writeAggregate(path, aggregate);
    Aggregate parsed = rooted.readAggregate(path);
    assertEquals(aggregate, parsed);
    rooted.validateAggregate(parsed, List.of());

    Aggregate emptyPass = new Aggregate(1, "aggregate", "run-empty", null, "2026-12-14T00:00:00Z", 0,
        Status.PASS, 0, List.of(), 0, 0, 0, 0, null);
    assertThrows(IOException.class, () -> rooted.writeAggregate(temporary.resolve("empty-pass.json"), emptyPass));
  }

  private static ExecutionExpectation expectation() {
    return new ExecutionExpectation("run-1", "case-1", "case-1", "sample.Case", List.of("smoke"),
        Backend.HEADLESS_CLIENT, Backend.HEADLESS_CLIENT, List.of(Backend.HEADLESS_CLIENT),
        List.of("WORLD_TICK"), List.of("WORLD_TICK"), null, SelectionReason.DECLARED_PREFERENCE, List.of());
  }

  private static Execution passingExecution() { return passingExecution(List.of(passingStep(Map.of("answer", List.of(42))))); }
  private static Execution passingExecution(List<Step> steps) {
    int passed = (int) steps.stream().filter(s -> s.status() == StepStatus.PASS).count();
    String firstFailed = steps.stream().filter(s -> s.status() != StepStatus.PASS).map(Step::id).findFirst().orElse(null);
    return new Execution(1, "execution", "run-1", "case-1", "case-1", "sample.Case", List.of("smoke"),
        Backend.HEADLESS_CLIENT, Backend.HEADLESS_CLIENT, List.of(Backend.HEADLESS_CLIENT), List.of("WORLD_TICK"),
        List.of("WORLD_TICK"), null, SelectionReason.DECLARED_PREFERENCE, List.of(), "2026-12-14T00:00:00Z", 3,
        Status.PASS, TerminalState.COMPLETED, 0, 0, ProcessTermination.NORMAL_EXIT,
        new Environment("linux", "x86_64", "21", "1.21.1", null, List.of(), List.of()),
        new Fixture(null, null, null, FixtureStatus.NOT_USED), CleanupStatus.COMPLETED,
        new StepSummary(steps.size(), passed, 0, 0, 0, firstFailed, null, null),
        new Result(steps, null), List.of(), List.of());
  }

  private static Step passingStep(Object expected) {
    return new Step("assert-ready", "assert", StepStatus.PASS, MovementMode.NONE, "2026-12-14T00:00:00Z", 1,
        0L, 1L, expected, null, null, null, null, null);
  }

  private static Execution withProcessObservation(Execution e, Integer processExit, ProcessTermination termination) {
    return new Execution(e.schemaVersion(), e.reportType(), e.runId(), e.requestedTestId(), e.testId(), e.className(), e.tags(),
        e.backend(), e.selectedBackend(), e.declaredBackends(), e.declaredCapabilities(), e.backendCapabilities(), e.requestedBackend(),
        e.selectionReason(), e.unrunBackends(), e.startedAt(), e.durationMs(), e.status(), e.terminalState(), e.exitCode(),
        processExit, termination, e.environment(), e.fixture(), e.cleanupStatus(), e.summary(), e.result(), e.screenshots(), e.notes());
  }

  private static Execution withTerminalAndCleanup(Execution e, TerminalState terminal, CleanupStatus cleanup) {
    return new Execution(e.schemaVersion(), e.reportType(), e.runId(), e.requestedTestId(), e.testId(), e.className(), e.tags(),
        e.backend(), e.selectedBackend(), e.declaredBackends(), e.declaredCapabilities(), e.backendCapabilities(), e.requestedBackend(),
        e.selectionReason(), e.unrunBackends(), e.startedAt(), e.durationMs(), e.status(), terminal, e.exitCode(),
        e.processExitCode(), e.processTermination(), e.environment(), e.fixture(), cleanup, e.summary(), e.result(), e.screenshots(), e.notes());
  }

  @SuppressWarnings("unchecked")
  private static void addMapEntry(Map<?, ?> value) { ((Map<Object, Object>) value).put("new", true); }

  @SuppressWarnings("unchecked")
  private static void addListEntry(Object value) { ((List<Object>) value).add("new"); }
}
