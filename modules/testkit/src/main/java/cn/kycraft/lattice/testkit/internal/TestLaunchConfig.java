package cn.kycraft.lattice.testkit.internal;

import cn.kycraft.lattice.testkit.ExecutionEnvironment;
import cn.kycraft.lattice.testkit.report.ReportModels;

import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Set;

/** Immutable snapshot of the Gradle supplied process contract. */
public record TestLaunchConfig(
        String runId, String id, String requestedTestId, ExecutionEnvironment backend, Path reportDir,
        ReportModels.BackendRequest requestedBackend, ReportModels.SelectionReason selectionReason,
        List<ExecutionEnvironment> unrunBackends, String fixtureId, String fixtureWorldId, Path fixturePath,
        String fixtureSha256, Integer fixtureDataVersion, Set<String> fixtureDimensions) {
    public TestLaunchConfig {
        unrunBackends = List.copyOf(unrunBackends);
        fixtureDimensions = Set.copyOf(fixtureDimensions);
    }

    /** Returns null when this is an ordinary game launch with no test id. */
    public static TestLaunchConfig fromSystemProperties() {
        String id = System.getProperty("lattice.test.id");
        if (id == null || id.isBlank()) return null;
        String runId = required("lattice.test.runId");
        String backendValue = required("lattice.test.backend");
        ExecutionEnvironment backend = environment(backendValue);
        Path reportDir = Path.of(required("lattice.test.reportDir"));
        String requestedValue = optional("lattice.test.requestedBackend");
        ReportModels.BackendRequest requested = requestedValue == null ? null : request(requestedValue);
        String reasonValue = optional("lattice.test.selectionReason");
        ReportModels.SelectionReason reason = reasonValue == null ? ReportModels.SelectionReason.LAUNCH_NOT_STARTED : selection(reasonValue);
        List<ExecutionEnvironment> unrun = split("lattice.test.unrunBackends").stream().map(TestLaunchConfig::environment).toList();
        String fixtureData = optional("lattice.test.fixtureDataVersion");
        return new TestLaunchConfig(runId, id, defaultTo(optional("lattice.test.requestedTestId"), id), backend, reportDir, requested, reason, unrun,
                optional("lattice.test.fixtureId"), optional("lattice.test.fixtureWorldId"), optionalPath("lattice.test.fixturePath"),
                optional("lattice.test.fixtureSha256"), fixtureData == null ? null : Integer.valueOf(fixtureData), Set.copyOf(split("lattice.test.fixtureDimensions")));
    }

    private static String required(String key) { String value = optional(key); if (value == null) throw new IllegalArgumentException("Missing required process property: " + key); return value; }
    private static String optional(String key) { String value = System.getProperty(key); return value == null || value.isBlank() ? null : value.trim(); }
    private static Path optionalPath(String key) { String value = optional(key); return value == null ? null : Path.of(value); }
    private static String defaultTo(String value, String fallback) { return value == null ? fallback : value; }
    private static List<String> split(String key) { String value = optional(key); return value == null ? List.of() : Arrays.stream(value.split(",")).map(String::trim).filter(s -> !s.isEmpty()).toList(); }
    private static ExecutionEnvironment environment(String value) {
        return switch (value.toLowerCase()) {
            case "headless_client" -> ExecutionEnvironment.HEADLESS_CLIENT;
            case "windowed_client" -> ExecutionEnvironment.WINDOWED_CLIENT;
            case "gametest" -> ExecutionEnvironment.GAMETEST;
            default -> throw new IllegalArgumentException("Unknown lattice.test.backend: " + value);
        };
    }
    private static ReportModels.BackendRequest request(String value) {
        return switch (value.toLowerCase()) {
            case "headless_client" -> ReportModels.BackendRequest.HEADLESS_CLIENT;
            case "windowed_client" -> ReportModels.BackendRequest.WINDOWED_CLIENT;
            case "gametest" -> ReportModels.BackendRequest.GAMETEST;
            case "all" -> ReportModels.BackendRequest.ALL;
            default -> throw new IllegalArgumentException("Unknown lattice.test.requestedBackend: " + value);
        };
    }
    private static ReportModels.SelectionReason selection(String value) {
        return switch (value.toLowerCase()) {
            case "capability_match" -> ReportModels.SelectionReason.CAPABILITY_MATCH;
            case "declared_preference" -> ReportModels.SelectionReason.DECLARED_PREFERENCE;
            case "runtime_override" -> ReportModels.SelectionReason.RUNTIME_OVERRIDE;
            case "all_declared" -> ReportModels.SelectionReason.ALL_DECLARED;
            case "rejected_empty_intersection" -> ReportModels.SelectionReason.REJECTED_EMPTY_INTERSECTION;
            case "preflight_rejected" -> ReportModels.SelectionReason.PREFLIGHT_REJECTED;
            case "launch_not_started" -> ReportModels.SelectionReason.LAUNCH_NOT_STARTED;
            default -> throw new IllegalArgumentException("Unknown lattice.test.selectionReason: " + value);
        };
    }
}
