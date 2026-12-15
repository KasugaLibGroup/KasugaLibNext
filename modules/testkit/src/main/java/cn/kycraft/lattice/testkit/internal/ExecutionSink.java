package cn.kycraft.lattice.testkit.internal;

import cn.kycraft.lattice.testkit.Vec3;
import cn.kycraft.lattice.testkit.report.ReportModels;

public interface ExecutionSink {
    void movement(String mode, Vec3 requested, Vec3 serverReceived, Vec3 actual);
    void note(String stepId, String code, String message, java.util.List<String> omittedCoverage);
    void screenshot(ReportModels.Screenshot screenshot);
}
