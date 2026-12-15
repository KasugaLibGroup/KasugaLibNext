package lib.kasuga.testkit.internal;

import lib.kasuga.testkit.Vec3;
import lib.kasuga.testkit.report.ReportModels;

public interface ExecutionSink {
    void movement(String mode, Vec3 requested, Vec3 serverReceived, Vec3 actual);
    void note(String stepId, String code, String message, java.util.List<String> omittedCoverage);
    void screenshot(ReportModels.Screenshot screenshot);
}
