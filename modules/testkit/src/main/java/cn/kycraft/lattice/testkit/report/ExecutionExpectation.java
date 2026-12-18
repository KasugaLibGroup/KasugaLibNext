package cn.kycraft.lattice.testkit.report;

import static cn.kycraft.lattice.testkit.report.ReportModels.Backend;
import static cn.kycraft.lattice.testkit.report.ReportModels.BackendRequest;
import static cn.kycraft.lattice.testkit.report.ReportModels.SelectionReason;
import static cn.kycraft.lattice.testkit.report.ReportModels.capabilityNames;

import java.util.List;
import java.util.Objects;
import cn.kycraft.lattice.testkit.report.ReportModels.Nullable;

/** Carries the manifest, selector, backend, and capability facts expected in one execution report. */
public record ExecutionExpectation(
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
    List<Backend> unrunBackends) {
  /** Defensively copies expected lists and checks capability names against the closed schema set. */
  public ExecutionExpectation {
    Objects.requireNonNull(runId, "runId");
    Objects.requireNonNull(requestedTestId, "requestedTestId");
    Objects.requireNonNull(testId, "testId");
    Objects.requireNonNull(selectionReason, "selectionReason");
    tags = List.copyOf(Objects.requireNonNull(tags, "tags"));
    declaredBackends = List.copyOf(Objects.requireNonNull(declaredBackends, "declaredBackends"));
    declaredCapabilities = capabilityNames(declaredCapabilities);
    backendCapabilities = capabilityNames(backendCapabilities);
    unrunBackends = List.copyOf(Objects.requireNonNull(unrunBackends, "unrunBackends"));
  }
}
