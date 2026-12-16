package cn.kycraft.lattice.testkit.report;

import java.util.Objects;

/** Associates one execution expectation with its unique planned report path. */
public record PlannedExecution(ExecutionExpectation expectation, String reportPath) {
  /** Requires both the expected execution and its aggregate reference path. */
  public PlannedExecution {
    Objects.requireNonNull(expectation, "expectation");
    Objects.requireNonNull(reportPath, "reportPath");
  }
}
