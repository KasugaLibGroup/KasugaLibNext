package cn.kycraft.lattice.testkit.report;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;

/** Reads only exact schema-v1 JSON and validates execution and aggregate identities and counts. */
public interface StrictReportReader {
  /** Reads an execution report while rejecting missing required keys and unknown or malformed fields. */
  ReportModels.Execution readExecution(Path path) throws IOException;

  /** Reads an aggregate report while rejecting missing required keys and unknown or malformed fields. */
  ReportModels.Aggregate readAggregate(Path path) throws IOException;

  /** Checks execution identity, manifest declarations, backend capabilities, and result invariants. */
  void validateExecution(ReportModels.Execution value, ExecutionExpectation request) throws IOException;

  /** Re-reads planned execution reports and checks aggregate references, uniqueness, and counts. */
  void validateAggregate(ReportModels.Aggregate value, List<PlannedExecution> plan) throws IOException;
}
