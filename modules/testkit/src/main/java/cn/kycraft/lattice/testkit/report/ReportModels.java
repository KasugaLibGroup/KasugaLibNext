package cn.kycraft.lattice.testkit.report;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import java.lang.reflect.Array;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;

/** JDK-only immutable record shapes for the strict schema-v1 execution and aggregate reports. */
public final class ReportModels {
  /** Contains the complete closed set of schema-v1 test capability names. */
  public static final Set<String> TEST_CAPABILITIES = Set.of(
      "WORLD_TICK", "SERVER_INTERACTION", "PLAYER_STATE", "PLAYER_MOVEMENT",
      "SAVE_LOADING", "SERVER_READ", "CLIENT_RENDERING", "CLIENT_INPUT",
      "CLIENT_SETTINGS", "RESOURCE_RELOAD", "SHADERS");

  private ReportModels() {
    throw new AssertionError("no instances");
  }

  /** Marks a required JSON member whose value may explicitly be null. */
  @Retention(RetentionPolicy.CLASS)
  @Target({ElementType.RECORD_COMPONENT, ElementType.TYPE_USE})
  public @interface Nullable {}

  /** Returns an immutable capability list after checking every value against the closed enum set. */
  public static List<String> capabilityNames(List<String> values) {
    List<String> copy = immutableList(values);
    for (String value : copy) {
      if (!TEST_CAPABILITIES.contains(value)) {
        throw new IllegalArgumentException("unknown TestCapability: " + value);
      }
    }
    return copy;
  }

  /** Names one concrete execution backend. */
  public enum Backend { HEADLESS_CLIENT, WINDOWED_CLIENT, GAMETEST }

  /** Names a requested backend including the all-declared selector. */
  public enum BackendRequest { HEADLESS_CLIENT, WINDOWED_CLIENT, GAMETEST, ALL }

  /** Names a logical report result. */
  public enum Status { PASS, FAIL }

  /** Names the backend-selection path recorded in an execution report. */
  public enum SelectionReason {
    CAPABILITY_MATCH, DECLARED_PREFERENCE, RUNTIME_OVERRIDE, ALL_DECLARED,
    REJECTED_EMPTY_INTERSECTION, PREFLIGHT_REJECTED, LAUNCH_NOT_STARTED
  }

  /** Names a terminal execution state. */
  public enum TerminalState {
    COMPLETED, PREFLIGHT_REJECTED, LAUNCH_FAILED, PROCESS_CRASHED,
    WATCHDOG_TERMINATED, REPORT_VALIDATION_FAILED
  }

  /** Names the observed process termination class. */
  public enum ProcessTermination { NOT_STARTED, NORMAL_EXIT, NONZERO_EXIT, ABNORMAL, UNKNOWN }

  /** Names the execution cleanup outcome. */
  public enum CleanupStatus { NOT_STARTED, COMPLETED, FAILED, INCOMPLETE }

  /** Names the fixture state recorded by an execution. */
  public enum FixtureStatus { NOT_USED, PREPARED, LOADED, FAILED }

  /** Names a step result. */
  public enum StepStatus { PASS, FAIL, TIMEOUT, CANCELLED }

  /** Names how a step moved the player. */
  public enum MovementMode { INPUT, TELEPORT, NONE }

  /** Names a failure lifecycle phase. */
  public enum FailurePhase {
    PREFLIGHT, BACKEND_SELECTION, FIXTURE_PREFLIGHT, LAUNCH, WORLD_READY,
    PREPARE, EXECUTE, STEP, CLEANUP, SHUTDOWN, PROCESS_EXIT, REPORT_VALIDATION
  }

  /** Names a screenshot capture outcome. */
  public enum CaptureStatus { SUCCESS, FAILED, NOT_ATTEMPTED }

  /** Holds the complete schema-v1 execution report for one test and backend request. */
  public record Execution(
      int schemaVersion,
      String reportType,
      String runId,
      String requestedTestId,
      String testId,
      @Nullable String className,
      List<String> tags,
      @Nullable Backend backend,
      @Nullable Backend selectedBackend,
      List<Backend> declaredBackends,
      List<String> declaredCapabilities,
      List<String> backendCapabilities,
      @Nullable BackendRequest requestedBackend,
      SelectionReason selectionReason,
      List<Backend> unrunBackends,
      @Nullable String startedAt,
      long durationMs,
      Status status,
      TerminalState terminalState,
      int exitCode,
      @Nullable Integer processExitCode,
      ProcessTermination processTermination,
      Environment environment,
      Fixture fixture,
      CleanupStatus cleanupStatus,
      StepSummary summary,
      Result result,
      List<Screenshot> screenshots,
      List<Note> notes) {
    /** Defensively copies every list component so report metadata cannot be mutated after construction. */
    public Execution {
      tags = immutableList(tags);
      declaredBackends = immutableList(declaredBackends);
      declaredCapabilities = capabilityNames(declaredCapabilities);
      backendCapabilities = capabilityNames(backendCapabilities);
      unrunBackends = immutableList(unrunBackends);
      screenshots = immutableList(screenshots);
      notes = immutableList(notes);
    }
  }

  /** Holds operating-system, runtime, mod, and pack metadata required by schema v1. */
  public record Environment(
      String os,
      String arch,
      String javaVersion,
      String minecraftVersion,
      @Nullable String neoforgeVersion,
      List<ModInfo> mods,
      List<PackInfo> packs) {
    /** Defensively copies both metadata lists. */
    public Environment {
      mods = immutableList(mods);
      packs = immutableList(packs);
    }
  }

  /** Holds a mod identifier, version, and optional content hash. */
  public record ModInfo(String id, String version, @Nullable String sha256) {}

  /** Holds a pack identifier, version, and optional content hash. */
  public record PackInfo(String id, String version, @Nullable String sha256) {}

  /** Holds the selected fixture identity, copied path, and preparation state. */
  public record Fixture(
      @Nullable String id,
      @Nullable String sha256,
      @Nullable String copyRelativePath,
      FixtureStatus status) {}

  /** Holds step counters and optional diagnostic log paths. */
  public record StepSummary(
      int stepCount,
      int passedSteps,
      int failedSteps,
      int timedOutSteps,
      int cancelledSteps,
      @Nullable String firstFailedStepId,
      @Nullable String consoleLogPath,
      @Nullable String clientLogPath) {}

  /** Holds ordered execution steps and the optional execution-level failure. */
  public record Result(List<Step> steps, @Nullable Failure failure) {
    /** Defensively copies the ordered step list. */
    public Result {
      steps = immutableList(steps);
    }
  }

  /** Holds one step result, its timing, JSON values, movement evidence, and optional failure. */
  public record Step(
      String id,
      String action,
      StepStatus status,
      MovementMode movementMode,
      @Nullable String startedAt,
      long durationMs,
      @Nullable Long startTick,
      @Nullable Long endTick,
      @Nullable Object expected,
      @Nullable Object actual,
      @Nullable Vec3 requestedPos,
      @Nullable Vec3 serverReceivedPos,
      @Nullable Vec3 actualPos,
      @Nullable Failure failure) {
    /** Validates and recursively freezes the optional JSON values. */
    public Step {
      expected = immutableJson(expected);
      actual = immutableJson(actual);
    }
  }

  /** Holds a structured failure with JSON-only expected and actual values. */
  public record Failure(
      FailurePhase phase,
      String code,
      String message,
      @Nullable Object expected,
      @Nullable Object actual,
      @Nullable String stackTrace) {
    /** Validates and recursively freezes the optional JSON values. */
    public Failure {
      expected = immutableJson(expected);
      actual = immutableJson(actual);
    }
  }

  /** Holds screenshot metadata without embedding image bytes in the report. */
  public record Screenshot(
      String stepId,
      @Nullable String relativePath,
      CaptureStatus captureStatus,
      @Nullable String capturedAt,
      @Nullable Long tick,
      @Nullable Integer width,
      @Nullable Integer height,
      @Nullable Vec3 playerPosition,
      @Nullable PlayerRotation playerRotation,
      @Nullable String error) {}

  /** Holds non-assertion diagnostics and the coverage omitted by a direct server action. */
  public record Note(
      @Nullable String stepId, String code, String message, List<String> omittedCoverage) {
    /** Defensively copies the omitted-coverage list. */
    public Note {
      omittedCoverage = immutableList(omittedCoverage);
    }
  }

  /** Holds one execution reference and its exit and terminal state in an aggregate report. */
  public record ExecutionRef(
      String testId,
      @Nullable Backend backend,
      String reportPath,
      Status status,
      int exitCode,
      @Nullable Integer processExitCode,
      TerminalState terminalState) {}

  /** Holds the complete schema-v1 run-level aggregate report. */
  public record Aggregate(
      int schemaVersion,
      String reportType,
      String runId,
      @Nullable BackendRequest requestedBackend,
      String startedAt,
      long durationMs,
      Status status,
      int exitCode,
      List<ExecutionRef> executionReports,
      int totalCount,
      int passedCount,
      int failedCount,
      int notRunCount,
      @Nullable Failure failure) {
    /** Defensively copies the execution-reference list. */
    public Aggregate {
      executionReports = immutableList(executionReports);
    }
  }

  /** Holds a neutral JSON-coordinate vector without a Minecraft dependency. */
  public record Vec3(double x, double y, double z) {}

  /** Holds a neutral yaw and pitch pair without a Minecraft dependency. */
  public record PlayerRotation(double yaw, double pitch) {}

  private static <T> List<T> immutableList(List<T> values) {
    return List.copyOf(Objects.requireNonNull(values, "list"));
  }

  private static Object immutableJson(Object value) {
    return immutableJson(value, new IdentityHashMap<>(), 0);
  }

  private static Object immutableJson(Object value, IdentityHashMap<Object, Boolean> ancestors, int depth) {
    if (depth > 256) {
      throw new IllegalArgumentException("JSON value nesting exceeds 256");
    }
    if (value == null || value instanceof String || value instanceof Boolean) {
      return value;
    }
    if (value instanceof Byte || value instanceof Short || value instanceof Integer || value instanceof Long) {
      return BigDecimal.valueOf(((Number) value).longValue());
    }
    if (value instanceof BigInteger number) {
      return new BigDecimal(number);
    }
    if (value instanceof BigDecimal number) {
      return number;
    }
    if (value instanceof Float number) {
      if (!Float.isFinite(number)) {
        throw new IllegalArgumentException("JSON numbers must be finite");
      }
      return new BigDecimal(Float.toString(number));
    }
    if (value instanceof Double number) {
      if (!Double.isFinite(number)) {
        throw new IllegalArgumentException("JSON numbers must be finite");
      }
      return BigDecimal.valueOf(number);
    }
    if (value instanceof List<?> values) {
      enterContainer(value, ancestors);
      List<Object> copy = new ArrayList<>(values.size());
      try {
        for (Object element : values) {
          copy.add(immutableJson(element, ancestors, depth + 1));
        }
      } finally {
        ancestors.remove(value);
      }
      return Collections.unmodifiableList(copy);
    }
    if (value instanceof Map<?, ?> values) {
      enterContainer(value, ancestors);
      Map<String, Object> copy = new TreeMap<>();
      try {
        for (Map.Entry<?, ?> entry : values.entrySet()) {
          if (!(entry.getKey() instanceof String key)) {
            throw new IllegalArgumentException("JSON object keys must be strings");
          }
          copy.put(key, immutableJson(entry.getValue(), ancestors, depth + 1));
        }
      } finally {
        ancestors.remove(value);
      }
      return Collections.unmodifiableMap(copy);
    }
    if (value.getClass().isArray()) {
      enterContainer(value, ancestors);
      int length = Array.getLength(value);
      List<Object> copy = new ArrayList<>(length);
      try {
        for (int index = 0; index < length; index++) {
        copy.add(immutableJson(Array.get(value, index), ancestors, depth + 1));
        }
      } finally {
        ancestors.remove(value);
      }
      return Collections.unmodifiableList(copy);
    }
    throw new IllegalArgumentException("value is not a JSON value: " + value.getClass().getName());
  }

  private static void enterContainer(Object value, IdentityHashMap<Object, Boolean> ancestors) {
    if (ancestors.put(value, Boolean.TRUE) != null) {
      throw new IllegalArgumentException("cyclic containers are not JSON values");
    }
  }
}
