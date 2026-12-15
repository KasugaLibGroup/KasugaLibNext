package cn.kycraft.lattice.testkit.report;

import java.io.IOException;
import java.nio.file.Path;

/** Writes report schema-v1 records through same-directory atomic replacement. */
public interface AtomicReportWriter {
  /** Writes an execution through a flushed temporary file and ATOMIC_MOVE with replacement. */
  void writeExecution(Path reportJson, ReportModels.Execution value) throws IOException;

  /** Writes an aggregate through a flushed temporary file and ATOMIC_MOVE with replacement. */
  void writeAggregate(Path summaryJson, ReportModels.Aggregate value) throws IOException;
}
