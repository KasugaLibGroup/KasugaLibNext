package cn.kycraft.lattice.testkit.internal;

import cn.kycraft.lattice.testkit.Vec3;
import cn.kycraft.lattice.testkit.report.ReportModels;

import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

public final class ExecutionSinkForwarder implements ExecutionSink {
    private final AtomicReference<ExecutionSink> delegate = new AtomicReference<>();
    public void attach(ExecutionSink sink) { if (!delegate.compareAndSet(null, sink)) throw new IllegalStateException("execution sink already attached"); }
    private ExecutionSink target() { ExecutionSink sink = delegate.get(); if (sink == null) throw new IllegalStateException("execution sink is not ready"); return sink; }
    @Override public void movement(String mode, Vec3 requested, Vec3 serverReceived, Vec3 actual) { target().movement(mode, requested, serverReceived, actual); }
    @Override public void note(String stepId, String code, String message, List<String> omittedCoverage) { target().note(stepId, code, message, omittedCoverage); }
    @Override public void screenshot(ReportModels.Screenshot screenshot) { target().screenshot(screenshot); }
}
