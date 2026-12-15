package cn.kycraft.lattice.testkit.report;

import static cn.kycraft.lattice.testkit.report.ReportModels.*;

import java.io.IOException;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/** Strict schema-v1 JSON reader and atomic writer for execution and aggregate reports. */
public final class ReportCodec implements StrictReportReader, AtomicReportWriter {
  private static final Set<String> EXEC_KEYS = Set.of("schemaVersion", "reportType", "runId", "requestedTestId", "testId", "className", "tags", "backend", "selectedBackend", "declaredBackends", "declaredCapabilities", "backendCapabilities", "requestedBackend", "selectionReason", "unrunBackends", "startedAt", "durationMs", "status", "terminalState", "exitCode", "processExitCode", "processTermination", "environment", "fixture", "cleanupStatus", "summary", "result", "screenshots", "notes");
  private static final Set<String> AGG_KEYS = Set.of("schemaVersion", "reportType", "runId", "requestedBackend", "startedAt", "durationMs", "status", "exitCode", "executionReports", "totalCount", "passedCount", "failedCount", "notRunCount", "failure");
  private final Path reportRoot;

  /** Uses the current directory to resolve relative aggregate report paths. */
  public ReportCodec() { this(Path.of(".")); }

  /** Uses {@code reportRoot} to resolve relative aggregate report paths. */
  public ReportCodec(Path reportRoot) {
    this.reportRoot = Objects.requireNonNull(reportRoot, "reportRoot").toAbsolutePath().normalize();
  }

  @Override public Execution readExecution(Path path) throws IOException {
    try {
      Execution e = execution(readJson(path));
      executionShape(e);
      return e;
    } catch (RuntimeException ex) { throw malformed(path, ex); }
  }

  @Override public Aggregate readAggregate(Path path) throws IOException {
    try {
      Aggregate a = aggregate(readJson(path));
      aggregateShape(a);
      return a;
    } catch (RuntimeException ex) { throw malformed(path, ex); }
  }

  @Override public void writeExecution(Path reportJson, Execution value) throws IOException {
    try {
      executionShape(Objects.requireNonNull(value, "value"));
      atomicWrite(reportJson, StrictJson.write(executionJson(value)));
    } catch (RuntimeException ex) { throw new IOException("invalid execution report: " + ex.getMessage(), ex); }
  }

  @Override public void writeAggregate(Path summaryJson, Aggregate value) throws IOException {
    try {
      aggregateShape(Objects.requireNonNull(value, "value"));
      atomicWrite(summaryJson, StrictJson.write(aggregateJson(value)));
    } catch (RuntimeException ex) { throw new IOException("invalid aggregate report: " + ex.getMessage(), ex); }
  }

  @Override public void validateExecution(Execution value, ExecutionExpectation expected) throws IOException {
    try {
      Objects.requireNonNull(expected, "expected");
      executionShape(Objects.requireNonNull(value, "value"));
      eq("runId", expected.runId(), value.runId());
      eq("requestedTestId", expected.requestedTestId(), value.requestedTestId());
      eq("testId", expected.testId(), value.testId());
      eq("className", expected.className(), value.className());
      eq("tags", expected.tags(), value.tags());
      eq("backend", expected.backend(), value.backend());
      eq("selectedBackend", expected.selectedBackend(), value.selectedBackend());
      eq("declaredBackends", expected.declaredBackends(), value.declaredBackends());
      eq("declaredCapabilities", expected.declaredCapabilities(), value.declaredCapabilities());
      eq("backendCapabilities", expected.backendCapabilities(), value.backendCapabilities());
      eq("requestedBackend", expected.requestedBackend(), value.requestedBackend());
      eq("selectionReason", expected.selectionReason(), value.selectionReason());
      eq("unrunBackends", expected.unrunBackends(), value.unrunBackends());
      finalExecution(value);
    } catch (IllegalArgumentException | NullPointerException ex) {
      throw new IOException("invalid execution report: " + ex.getMessage(), ex);
    }
  }

  @Override public void validateAggregate(Aggregate value, List<PlannedExecution> plan) throws IOException {
    try {
      aggregateShape(Objects.requireNonNull(value, "value"));
      Objects.requireNonNull(plan, "plan");
      if (plan.isEmpty()) {
        emptyPlanAggregate(value);
        return;
      }
      Map<String, PlannedExecution> byPath = new LinkedHashMap<>();
      Set<String> plannedPairs = new HashSet<>();
      for (PlannedExecution p : plan) {
        Objects.requireNonNull(p, "planned execution");
        String path = normalized(p.reportPath());
        if (byPath.putIfAbsent(path, p) != null) throw bad("duplicate planned report path: " + p.reportPath());
        ExecutionExpectation e = p.expectation();
        eq("aggregate runId", value.runId(), e.runId());
        eq("aggregate requestedBackend", value.requestedBackend(), e.requestedBackend());
        if (!plannedPairs.add(pair(e.testId(), plannedBackend(e)))) throw bad("duplicate planned testId/backend");
      }
      if (value.executionReports().size() != plan.size()) throw bad("execution reference count does not match plan");
      Set<String> paths = new HashSet<>(), pairs = new HashSet<>();
      int pass = 0, fail = 0, notRun = 0;
      for (ExecutionRef ref : value.executionReports()) {
        String path = normalized(ref.reportPath());
        if (!paths.add(path)) throw bad("duplicate execution report reference: " + ref.reportPath());
        PlannedExecution p = byPath.get(path);
        if (p == null) throw bad("execution reference is not in plan: " + ref.reportPath());
        eq("reference.reportPath", p.reportPath(), ref.reportPath());
        Execution e = readExecution(resolve(ref.reportPath()));
        validateExecution(e, p.expectation());
        eq("reference.testId", e.testId(), ref.testId());
        eq("reference.backend", e.backend(), ref.backend());
        eq("reference.status", e.status(), ref.status());
        eq("reference.exitCode", e.exitCode(), ref.exitCode());
        eq("reference.processExitCode", e.processExitCode(), ref.processExitCode());
        eq("reference.terminalState", e.terminalState(), ref.terminalState());
        if (!pairs.add(pair(e.testId(), plannedBackend(p.expectation())))) throw bad("duplicate execution testId/backend");
        if (e.status() == Status.PASS) pass++; else fail++;
        if (e.processTermination() == ProcessTermination.NOT_STARTED) notRun++;
      }
      if (paths.size() != plan.size() || pairs.size() != plannedPairs.size()) throw bad("aggregate omits a planned testId/backend");
      eq("totalCount", plan.size(), value.totalCount());
      eq("passedCount", pass, value.passedCount());
      eq("failedCount", fail, value.failedCount());
      eq("notRunCount", notRun, value.notRunCount());
      Status expectedStatus = pass == plan.size() && notRun == 0 ? Status.PASS : Status.FAIL;
      eq("status", expectedStatus, value.status());
      eq("exitCode", expectedStatus == Status.PASS ? 0 : 1, value.exitCode());
      if (expectedStatus == Status.PASS && value.failure() != null) throw bad("passing aggregate must not have failure");
    } catch (IllegalArgumentException | NullPointerException ex) {
      throw new IOException("invalid aggregate report: " + ex.getMessage(), ex);
    }
  }

  private static Backend plannedBackend(ExecutionExpectation e) { return e.selectedBackend() != null ? e.selectedBackend() : e.backend(); }
  private static String pair(String testId, Backend backend) { return testId + "\u0000" + backend; }

  private static void emptyPlanAggregate(Aggregate value) {
    if (!value.executionReports().isEmpty() || value.totalCount() != 0 || value.passedCount() != 0
        || value.failedCount() != 0 || value.notRunCount() != 0 || value.status() != Status.FAIL
        || value.exitCode() != 1 || value.failure() == null
        || value.failure().phase() != FailurePhase.PREFLIGHT) {
      throw bad("an empty plan requires a preflight FAIL aggregate with no executions and zero counts");
    }
  }

  private static void finalExecution(Execution e) {
    if (e.processTermination() == ProcessTermination.NOT_STARTED) {
      if (e.processExitCode() != null || e.backend() != null || e.startedAt() != null || e.cleanupStatus() != CleanupStatus.NOT_STARTED) throw bad("not_started requires null processExitCode/backend/startedAt and not_started cleanup");
    }
    if (e.terminalState() == TerminalState.WATCHDOG_TERMINATED && e.cleanupStatus() != CleanupStatus.INCOMPLETE) throw bad("watchdog_terminated requires incomplete cleanup");
    if (e.status() == Status.PASS) {
      if (e.exitCode() != 0 || !Integer.valueOf(0).equals(e.processExitCode()) || e.processTermination() != ProcessTermination.NORMAL_EXIT || e.cleanupStatus() != CleanupStatus.COMPLETED || e.result().failure() != null || e.result().steps().isEmpty()) throw bad("PASS requires exit 0, observed process exit 0, completed cleanup, no failure, and at least one step");
      for (Step s : e.result().steps()) if (s.status() != StepStatus.PASS || s.failure() != null) throw bad("PASS requires every step to pass without failure");
      return;
    }
    if (e.exitCode() != 1) throw bad("FAIL requires exitCode 1");
    boolean nonPass = e.result().steps().stream().anyMatch(s -> s.status() != StepStatus.PASS);
    if (e.result().failure() == null && !nonPass) throw bad("FAIL requires a failure or non-PASS step");
    if (e.result().steps().isEmpty() && e.result().failure() == null) throw bad("FAIL without steps requires failure");
    for (Step s : e.result().steps()) {
      if (s.status() == StepStatus.PASS && s.failure() != null) throw bad("PASS step cannot have failure");
    }
    if (e.processTermination() == ProcessTermination.NORMAL_EXIT && !Integer.valueOf(0).equals(e.processExitCode())) throw bad("normal_exit requires processExitCode 0");
    if (e.processTermination() == ProcessTermination.NONZERO_EXIT && (e.processExitCode() == null || e.processExitCode() == 0)) throw bad("nonzero_exit requires a nonzero processExitCode");
    if ((e.processTermination() == ProcessTermination.NOT_STARTED || e.processTermination() == ProcessTermination.UNKNOWN) && e.processExitCode() != null) throw bad(e.processTermination() + " requires null processExitCode");
  }

  private static void executionShape(Execution e) {
    if (e.schemaVersion() != 1 || !"execution".equals(e.reportType())) throw bad("wrong execution schema");
    need(e.selectionReason(), "selectionReason"); need(e.status(), "status"); need(e.terminalState(), "terminalState");
    need(e.processTermination(), "processTermination"); need(e.cleanupStatus(), "cleanupStatus");
    need(e.environment(), "environment"); need(e.fixture(), "fixture"); need(e.summary(), "summary"); need(e.result(), "result");
    nonempty(e.runId(), "runId"); nonempty(e.requestedTestId(), "requestedTestId"); nonempty(e.testId(), "testId"); maybeNonempty(e.className(), "className");
    strings(e.tags(), "tags", false); enums(e.declaredBackends(), "declaredBackends"); enums(e.unrunBackends(), "unrunBackends");
    capabilities(e.declaredCapabilities(), "declaredCapabilities"); capabilities(e.backendCapabilities(), "backendCapabilities");
    maybeUtc(e.startedAt(), "startedAt"); nonnegative(e.durationMs(), "durationMs"); code(e.exitCode());
    Environment env = e.environment(); nonempty(env.os(), "environment.os"); nonempty(env.arch(), "environment.arch"); nonempty(env.javaVersion(), "environment.javaVersion"); nonempty(env.minecraftVersion(), "environment.minecraftVersion"); maybeNonempty(env.neoforgeVersion(), "environment.neoforgeVersion");
    for (ModInfo m : env.mods()) { need(m, "mod"); nonempty(m.id(), "mod.id"); nonempty(m.version(), "mod.version"); }
    for (PackInfo p : env.packs()) { need(p, "pack"); nonempty(p.id(), "pack.id"); nonempty(p.version(), "pack.version"); }
    Fixture f=e.fixture(); maybeNonempty(f.id(),"fixture.id"); maybeNonempty(f.sha256(),"fixture.sha256"); maybeNonempty(f.copyRelativePath(),"fixture.copyRelativePath");
    need(f.status(), "fixture.status");
    validateSummary(e.summary(), e.result().steps());
    for (Step s : e.result().steps()) validateStep(s);
    if (e.result().failure()!=null) validateFailure(e.result().failure());
    for (Screenshot s : e.screenshots()) validateScreenshot(s);
    for (Note n : e.notes()) { maybeNonempty(n.stepId(),"note.stepId"); nonempty(n.code(),"note.code"); nonempty(n.message(),"note.message"); strings(n.omittedCoverage(),"note.omittedCoverage",true); }
  }

  private static void aggregateShape(Aggregate a) {
    if(a.schemaVersion()!=1||!"aggregate".equals(a.reportType()))throw bad("wrong aggregate schema");
    need(a.status(), "status");
    nonempty(a.runId(),"runId");utc(a.startedAt(),"startedAt");nonnegative(a.durationMs(),"durationMs");code(a.exitCode());
    nonnegative(a.totalCount(),"totalCount");nonnegative(a.passedCount(),"passedCount");nonnegative(a.failedCount(),"failedCount");nonnegative(a.notRunCount(),"notRunCount");
    if((long)a.passedCount()+a.failedCount()!=a.totalCount())throw bad("aggregate totalCount mismatch");
    if(a.notRunCount()>a.failedCount())throw bad("notRunCount exceeds failedCount");
    if(a.executionReports().size()!=a.totalCount())throw bad("executionReports count mismatch");
    int referencedPasses=(int)a.executionReports().stream().filter(r->r.status()==Status.PASS).count();
    int referencedFailures=a.executionReports().size()-referencedPasses;
    if(referencedPasses!=a.passedCount()||referencedFailures!=a.failedCount())throw bad("aggregate result counts do not match execution references");
    if(a.status()==Status.PASS&&(a.totalCount()==0||a.exitCode()!=0||a.failedCount()!=0||a.notRunCount()!=0||a.failure()!=null))throw bad("aggregate PASS fields are inconsistent");
    if(a.status()==Status.FAIL&&a.exitCode()!=1)throw bad("aggregate FAIL requires exitCode 1");
    if(a.status()==Status.FAIL&&a.failedCount()==0&&a.failure()==null)throw bad("aggregate FAIL requires execution failure or aggregate failure");
    if(a.failure()!=null)validateFailure(a.failure());
    for(ExecutionRef r:a.executionReports()){need(r,"executionRef");need(r.status(),"executionRef.status");need(r.terminalState(),"executionRef.terminalState");nonempty(r.testId(),"executionRef.testId");nonempty(r.reportPath(),"executionRef.reportPath");code(r.exitCode());}
  }

  private static void validateSummary(StepSummary s,List<Step> steps){
    int pass=0,fail=0,time=0,cancel=0;String first=null;
    for(Step v:steps){switch(v.status()){case PASS->pass++;case FAIL->fail++;case TIMEOUT->time++;case CANCELLED->cancel++;}if(v.status()!=StepStatus.PASS&&first==null)first=v.id();}
    eq("summary.stepCount",steps.size(),s.stepCount());eq("summary.passedSteps",pass,s.passedSteps());eq("summary.failedSteps",fail,s.failedSteps());eq("summary.timedOutSteps",time,s.timedOutSteps());eq("summary.cancelledSteps",cancel,s.cancelledSteps());eq("summary.firstFailedStepId",first,s.firstFailedStepId());
    maybeNonempty(s.firstFailedStepId(),"summary.firstFailedStepId");maybeNonempty(s.consoleLogPath(),"summary.consoleLogPath");maybeNonempty(s.clientLogPath(),"summary.clientLogPath");
  }
  private static void validateStep(Step s){need(s.status(),"step.status");need(s.movementMode(),"step.movementMode");nonempty(s.id(),"step.id");nonempty(s.action(),"step.action");maybeUtc(s.startedAt(),"step.startedAt");nonnegative(s.durationMs(),"step.durationMs");if(s.startTick()!=null)nonnegative(s.startTick(),"step.startTick");if(s.endTick()!=null)nonnegative(s.endTick(),"step.endTick");vec(s.requestedPos());vec(s.serverReceivedPos());vec(s.actualPos());jsonOnly(s.expected());jsonOnly(s.actual());if(s.failure()!=null)validateFailure(s.failure());}
  private static void validateFailure(Failure f){need(f.phase(),"failure.phase");nonempty(f.code(),"failure.code");nonempty(f.message(),"failure.message");jsonOnly(f.expected());jsonOnly(f.actual());}
  private static void validateScreenshot(Screenshot s){need(s.captureStatus(),"screenshot.captureStatus");nonempty(s.stepId(),"screenshot.stepId");maybeNonempty(s.relativePath(),"screenshot.relativePath");maybeUtc(s.capturedAt(),"screenshot.capturedAt");if(s.tick()!=null)nonnegative(s.tick(),"screenshot.tick");if(s.width()!=null&&s.width()<=0)throw bad("screenshot.width must be positive");if(s.height()!=null&&s.height()<=0)throw bad("screenshot.height must be positive");vec(s.playerPosition());if(s.playerRotation()!=null){finite(s.playerRotation().yaw(),"playerRotation.yaw");finite(s.playerRotation().pitch(),"playerRotation.pitch");}maybeNonempty(s.error(),"screenshot.error");}
  private static void vec(Vec3 v){if(v!=null){finite(v.x(),"vec3.x");finite(v.y(),"vec3.y");finite(v.z(),"vec3.z");}}
  private static void capabilities(List<String> v,String name){strings(v,name,true);unique(v,name);for(String s:v)if(!TEST_CAPABILITIES.contains(s))throw bad("unknown capability: "+s);}
  private static void enums(List<?> v,String name){Objects.requireNonNull(v,name);for(Object x:v)Objects.requireNonNull(x,name+" item");unique(v,name);}
  private static void unique(List<?> v,String name){if(new HashSet<>(v).size()!=v.size())throw bad(name+" contains duplicates");}
  private static void strings(List<String> v,String name,boolean nonempty){Objects.requireNonNull(v,name);for(String x:v){Objects.requireNonNull(x,name+" item");if(nonempty)nonempty(x,name+" item");}}
  private static void code(int n){if(n!=0&&n!=1)throw bad("exitCode must be 0 or 1");}
  private static void need(Object value,String name){Objects.requireNonNull(value,name);}
  private static void nonnegative(long n,String name){if(n<0)throw bad(name+" must be non-negative");}
  private static void finite(double n,String name){if(!Double.isFinite(n))throw bad(name+" must be finite");}
  private static void nonempty(String s,String name){Objects.requireNonNull(s,name);if(s.isBlank())throw bad(name+" must be non-empty");}
  private static void maybeNonempty(String s,String name){if(s!=null)nonempty(s,name);}
  private static void maybeUtc(String s,String name){if(s!=null)utc(s,name);}
  private static void utc(String s,String name){nonempty(s,name);if(!s.endsWith("Z"))throw bad(name+" must be UTC ISO-8601");try{Instant.parse(s);}catch(DateTimeParseException ex){throw bad(name+" must be UTC ISO-8601");}}
  private static void eq(String name,Object expected,Object actual){if(!Objects.equals(expected,actual))throw bad(name+" mismatch: expected "+expected+", got "+actual);}
  private static IllegalArgumentException bad(String text){return new IllegalArgumentException(text);}

  private static Execution execution(Object raw){
    Map<String,Object>m=obj(raw,EXEC_KEYS,"execution");
    return new Execution(intv(m,"schemaVersion"),str(m,"reportType"),str(m,"runId"),str(m,"requestedTestId"),str(m,"testId"),nstr(m,"className"),strs(m,"tags"),enull(m,"backend",Backend.class),enull(m,"selectedBackend",Backend.class),elist(m,"declaredBackends",Backend.class),strs(m,"declaredCapabilities"),strs(m,"backendCapabilities"),enull(m,"requestedBackend",BackendRequest.class),enumv(m,"selectionReason",SelectionReason.class),elist(m,"unrunBackends",Backend.class),nstr(m,"startedAt"),longv(m,"durationMs"),enumv(m,"status",Status.class),enumv(m,"terminalState",TerminalState.class),intv(m,"exitCode"),nint(m,"processExitCode"),enumv(m,"processTermination",ProcessTermination.class),environment(req(m,"environment")),fixture(req(m,"fixture")),enumv(m,"cleanupStatus",CleanupStatus.class),summary(req(m,"summary")),result(req(m,"result")),list(m,"screenshots").stream().map(ReportCodec::screenshot).toList(),list(m,"notes").stream().map(ReportCodec::note).toList());
  }
  private static Aggregate aggregate(Object raw){Map<String,Object>m=obj(raw,AGG_KEYS,"aggregate");return new Aggregate(intv(m,"schemaVersion"),str(m,"reportType"),str(m,"runId"),enull(m,"requestedBackend",BackendRequest.class),str(m,"startedAt"),longv(m,"durationMs"),enumv(m,"status",Status.class),intv(m,"exitCode"),list(m,"executionReports").stream().map(ReportCodec::ref).toList(),intv(m,"totalCount"),intv(m,"passedCount"),intv(m,"failedCount"),intv(m,"notRunCount"),nullable(m,"failure",ReportCodec::failure));}
  private static Environment environment(Object raw){Map<String,Object>m=obj(raw,Set.of("os","arch","javaVersion","minecraftVersion","neoforgeVersion","mods","packs"),"environment");return new Environment(str(m,"os"),str(m,"arch"),str(m,"javaVersion"),str(m,"minecraftVersion"),nstr(m,"neoforgeVersion"),list(m,"mods").stream().map(ReportCodec::mod).toList(),list(m,"packs").stream().map(ReportCodec::pack).toList());}
  private static ModInfo mod(Object raw){Map<String,Object>m=obj(raw,Set.of("id","version","sha256"),"mod");return new ModInfo(str(m,"id"),str(m,"version"),nstr(m,"sha256"));}
  private static PackInfo pack(Object raw){Map<String,Object>m=obj(raw,Set.of("id","version","sha256"),"pack");return new PackInfo(str(m,"id"),str(m,"version"),nstr(m,"sha256"));}
  private static Fixture fixture(Object raw){Map<String,Object>m=obj(raw,Set.of("id","sha256","copyRelativePath","status"),"fixture");return new Fixture(nstr(m,"id"),nstr(m,"sha256"),nstr(m,"copyRelativePath"),enumv(m,"status",FixtureStatus.class));}
  private static StepSummary summary(Object raw){Map<String,Object>m=obj(raw,Set.of("stepCount","passedSteps","failedSteps","timedOutSteps","cancelledSteps","firstFailedStepId","consoleLogPath","clientLogPath"),"summary");return new StepSummary(intv(m,"stepCount"),intv(m,"passedSteps"),intv(m,"failedSteps"),intv(m,"timedOutSteps"),intv(m,"cancelledSteps"),nstr(m,"firstFailedStepId"),nstr(m,"consoleLogPath"),nstr(m,"clientLogPath"));}
  private static Result result(Object raw){Map<String,Object>m=obj(raw,Set.of("steps","failure"),"result");return new Result(list(m,"steps").stream().map(ReportCodec::step).toList(),nullable(m,"failure",ReportCodec::failure));}
  private static Step step(Object raw){Map<String,Object>m=obj(raw,Set.of("id","action","status","movementMode","startedAt","durationMs","startTick","endTick","expected","actual","requestedPos","serverReceivedPos","actualPos","failure"),"step");return new Step(str(m,"id"),str(m,"action"),enumv(m,"status",StepStatus.class),enumv(m,"movementMode",MovementMode.class),nstr(m,"startedAt"),longv(m,"durationMs"),nlong(m,"startTick"),nlong(m,"endTick"),req(m,"expected"),req(m,"actual"),nullable(m,"requestedPos",ReportCodec::vec),nullable(m,"serverReceivedPos",ReportCodec::vec),nullable(m,"actualPos",ReportCodec::vec),nullable(m,"failure",ReportCodec::failure));}
  private static Failure failure(Object raw){Map<String,Object>m=obj(raw,Set.of("phase","code","message","expected","actual","stackTrace"),"failure");return new Failure(enumv(m,"phase",FailurePhase.class),str(m,"code"),str(m,"message"),req(m,"expected"),req(m,"actual"),nstr(m,"stackTrace"));}
  private static Screenshot screenshot(Object raw){Map<String,Object>m=obj(raw,Set.of("stepId","relativePath","captureStatus","capturedAt","tick","width","height","playerPosition","playerRotation","error"),"screenshot");return new Screenshot(str(m,"stepId"),nstr(m,"relativePath"),enumv(m,"captureStatus",CaptureStatus.class),nstr(m,"capturedAt"),nlong(m,"tick"),nint(m,"width"),nint(m,"height"),nullable(m,"playerPosition",ReportCodec::vec),nullable(m,"playerRotation",ReportCodec::rotation),nstr(m,"error"));}
  private static Note note(Object raw){Map<String,Object>m=obj(raw,Set.of("stepId","code","message","omittedCoverage"),"note");return new Note(nstr(m,"stepId"),str(m,"code"),str(m,"message"),strs(m,"omittedCoverage"));}
  private static ExecutionRef ref(Object raw){Map<String,Object>m=obj(raw,Set.of("testId","backend","reportPath","status","exitCode","processExitCode","terminalState"),"executionRef");return new ExecutionRef(str(m,"testId"),enull(m,"backend",Backend.class),str(m,"reportPath"),enumv(m,"status",Status.class),intv(m,"exitCode"),nint(m,"processExitCode"),enumv(m,"terminalState",TerminalState.class));}
  private static Vec3 vec(Object raw){Map<String,Object>m=obj(raw,Set.of("x","y","z"),"vec3");return new Vec3(num(m,"x"),num(m,"y"),num(m,"z"));}
  private static PlayerRotation rotation(Object raw){Map<String,Object>m=obj(raw,Set.of("yaw","pitch"),"playerRotation");return new PlayerRotation(num(m,"yaw"),num(m,"pitch"));}

  private static Map<String,Object> executionJson(Execution e){Map<String,Object>m=map();put(m,"schemaVersion",e.schemaVersion());put(m,"reportType",e.reportType());put(m,"runId",e.runId());put(m,"requestedTestId",e.requestedTestId());put(m,"testId",e.testId());put(m,"className",e.className());put(m,"tags",e.tags());put(m,"backend",lower(e.backend()));put(m,"selectedBackend",lower(e.selectedBackend()));put(m,"declaredBackends",lowers(e.declaredBackends()));put(m,"declaredCapabilities",e.declaredCapabilities());put(m,"backendCapabilities",e.backendCapabilities());put(m,"requestedBackend",requestName(e.requestedBackend()));put(m,"selectionReason",lower(e.selectionReason()));put(m,"unrunBackends",lowers(e.unrunBackends()));put(m,"startedAt",e.startedAt());put(m,"durationMs",e.durationMs());put(m,"status",e.status().name());put(m,"terminalState",lower(e.terminalState()));put(m,"exitCode",e.exitCode());put(m,"processExitCode",e.processExitCode());put(m,"processTermination",lower(e.processTermination()));put(m,"environment",environmentJson(e.environment()));put(m,"fixture",fixtureJson(e.fixture()));put(m,"cleanupStatus",lower(e.cleanupStatus()));put(m,"summary",summaryJson(e.summary()));put(m,"result",resultJson(e.result()));put(m,"screenshots",e.screenshots().stream().map(ReportCodec::screenshotJson).toList());put(m,"notes",e.notes().stream().map(ReportCodec::noteJson).toList());return m;}
  private static Map<String,Object> aggregateJson(Aggregate a){Map<String,Object>m=map();put(m,"schemaVersion",a.schemaVersion());put(m,"reportType",a.reportType());put(m,"runId",a.runId());put(m,"requestedBackend",requestName(a.requestedBackend()));put(m,"startedAt",a.startedAt());put(m,"durationMs",a.durationMs());put(m,"status",a.status().name());put(m,"exitCode",a.exitCode());put(m,"executionReports",a.executionReports().stream().map(ReportCodec::refJson).toList());put(m,"totalCount",a.totalCount());put(m,"passedCount",a.passedCount());put(m,"failedCount",a.failedCount());put(m,"notRunCount",a.notRunCount());put(m,"failure",a.failure()==null?null:failureJson(a.failure()));return m;}
  private static Map<String,Object> environmentJson(Environment e){Map<String,Object>m=map();put(m,"os",e.os());put(m,"arch",e.arch());put(m,"javaVersion",e.javaVersion());put(m,"minecraftVersion",e.minecraftVersion());put(m,"neoforgeVersion",e.neoforgeVersion());put(m,"mods",e.mods().stream().map(v->objmap("id",v.id(),"version",v.version(),"sha256",v.sha256())).toList());put(m,"packs",e.packs().stream().map(v->objmap("id",v.id(),"version",v.version(),"sha256",v.sha256())).toList());return m;}
  private static Map<String,Object> fixtureJson(Fixture f){return objmap("id",f.id(),"sha256",f.sha256(),"copyRelativePath",f.copyRelativePath(),"status",lower(f.status()));}
  private static Map<String,Object> summaryJson(StepSummary s){return objmap("stepCount",s.stepCount(),"passedSteps",s.passedSteps(),"failedSteps",s.failedSteps(),"timedOutSteps",s.timedOutSteps(),"cancelledSteps",s.cancelledSteps(),"firstFailedStepId",s.firstFailedStepId(),"consoleLogPath",s.consoleLogPath(),"clientLogPath",s.clientLogPath());}
  private static Map<String,Object> resultJson(Result r){return objmap("steps",r.steps().stream().map(ReportCodec::stepJson).toList(),"failure",r.failure()==null?null:failureJson(r.failure()));}
  private static Map<String,Object> stepJson(Step s){return objmap("id",s.id(),"action",s.action(),"status",s.status().name(),"movementMode",lower(s.movementMode()),"startedAt",s.startedAt(),"durationMs",s.durationMs(),"startTick",s.startTick(),"endTick",s.endTick(),"expected",s.expected(),"actual",s.actual(),"requestedPos",s.requestedPos()==null?null:objmap("x",s.requestedPos().x(),"y",s.requestedPos().y(),"z",s.requestedPos().z()),"serverReceivedPos",s.serverReceivedPos()==null?null:objmap("x",s.serverReceivedPos().x(),"y",s.serverReceivedPos().y(),"z",s.serverReceivedPos().z()),"actualPos",s.actualPos()==null?null:objmap("x",s.actualPos().x(),"y",s.actualPos().y(),"z",s.actualPos().z()),"failure",s.failure()==null?null:failureJson(s.failure()));}
  private static Map<String,Object> failureJson(Failure f){return objmap("phase",lower(f.phase()),"code",f.code(),"message",f.message(),"expected",f.expected(),"actual",f.actual(),"stackTrace",f.stackTrace());}
  private static Map<String,Object> screenshotJson(Screenshot s){return objmap("stepId",s.stepId(),"relativePath",s.relativePath(),"captureStatus",lower(s.captureStatus()),"capturedAt",s.capturedAt(),"tick",s.tick(),"width",s.width(),"height",s.height(),"playerPosition",s.playerPosition()==null?null:objmap("x",s.playerPosition().x(),"y",s.playerPosition().y(),"z",s.playerPosition().z()),"playerRotation",s.playerRotation()==null?null:objmap("yaw",s.playerRotation().yaw(),"pitch",s.playerRotation().pitch()),"error",s.error());}
  private static Map<String,Object> noteJson(Note n){return objmap("stepId",n.stepId(),"code",n.code(),"message",n.message(),"omittedCoverage",n.omittedCoverage());}
  private static Map<String,Object> refJson(ExecutionRef r){return objmap("testId",r.testId(),"backend",lower(r.backend()),"reportPath",r.reportPath(),"status",r.status().name(),"exitCode",r.exitCode(),"processExitCode",r.processExitCode(),"terminalState",lower(r.terminalState()));}
  private static Map<String,Object> map(){return new LinkedHashMap<>();}
  private static Map<String,Object> objmap(Object... pairs){Map<String,Object>m=map();for(int i=0;i<pairs.length;i+=2)m.put((String)pairs[i],pairs[i+1]);return m;}
  private static void put(Map<String,Object>m,String k,Object v){m.put(k,v);}
  private static String lower(Enum<?>e){return e==null?null:e.name().toLowerCase(Locale.ROOT);}
  private static List<String> lowers(List<? extends Enum<?>>e){return e.stream().map(ReportCodec::lower).toList();}
  private static String requestName(BackendRequest b){return b==null?null:b==BackendRequest.ALL?"all":lower(b);}

  private static Map<String,Object> obj(Object raw,Set<String>keys,String where){
    if(!(raw instanceof Map<?,?> source))throw bad(where+" must be object");Map<String,Object>m=new LinkedHashMap<>();
    for(Map.Entry<?,?>e:source.entrySet()){if(!(e.getKey() instanceof String k))throw bad(where+" keys must be strings");m.put(k,e.getValue());}
    for(String k:keys)if(!m.containsKey(k))throw bad(where+" missing required key "+k);
    for(String k:m.keySet())if(!keys.contains(k))throw bad(where+" unknown key "+k);return m;
  }
  private static Object req(Map<String,Object>m,String k){if(!m.containsKey(k))throw bad("missing key "+k);return m.get(k);}
  private static String str(Map<String,Object>m,String k){Object v=req(m,k);if(!(v instanceof String s))throw bad(k+" must be string");return s;}
  private static String nstr(Map<String,Object>m,String k){Object v=req(m,k);if(v==null)return null;if(!(v instanceof String s))throw bad(k+" must be string or null");return s;}
  private static int intv(Map<String,Object>m,String k){long n=integer(req(m,k),k);if(n<Integer.MIN_VALUE||n>Integer.MAX_VALUE)throw bad(k+" is out of integer range");return(int)n;}
  private static Integer nint(Map<String,Object>m,String k){Object v=req(m,k);if(v==null)return null;long n=integer(v,k);if(n<Integer.MIN_VALUE||n>Integer.MAX_VALUE)throw bad(k+" is out of integer range");return(int)n;}
  private static long longv(Map<String,Object>m,String k){return integer(req(m,k),k);}
  private static Long nlong(Map<String,Object>m,String k){Object v=req(m,k);return v==null?null:integer(v,k);}
  private static long integer(Object v,String k){if(!(v instanceof BigDecimal n))throw bad(k+" must be integer");try{return n.longValueExact();}catch(ArithmeticException ex){throw bad(k+" must be an in-range integer");}}
  private static double num(Map<String,Object>m,String k){Object v=req(m,k);if(!(v instanceof BigDecimal n))throw bad(k+" must be number");double d=n.doubleValue();if(!Double.isFinite(d))throw bad(k+" must be finite");return d;}
  private static List<?> list(Map<String,Object>m,String k){Object v=req(m,k);if(!(v instanceof List<?>l))throw bad(k+" must be array");return l;}
  private static List<String> strs(Map<String,Object>m,String k){List<String>out=new ArrayList<>();for(Object v:list(m,k)){if(!(v instanceof String s))throw bad(k+" items must be strings");out.add(s);}return List.copyOf(out);}
  private static <E extends Enum<E>> E enumv(Map<String,Object>m,String k,Class<E>type){String v=str(m,k);if(type==Status.class||type==StepStatus.class){try{return Enum.valueOf(type,v);}catch(IllegalArgumentException ex){throw bad("unknown "+type.getSimpleName()+" value: "+v);}}return enumName(v,type);}
  private static <E extends Enum<E>> E enull(Map<String,Object>m,String k,Class<E>type){String v=nstr(m,k);if(v==null)return null;if(type==BackendRequest.class&&v.equals("all"))return Enum.valueOf(type,"ALL");return enumName(v,type);}
  private static <E extends Enum<E>> List<E> elist(Map<String,Object>m,String k,Class<E>type){List<E>out=new ArrayList<>();for(String s:strs(m,k))out.add(enumName(s,type));return List.copyOf(out);}
  private static <E extends Enum<E>> E enumName(String value,Class<E>type){if(!value.equals(value.toLowerCase(Locale.ROOT)))throw bad(type.getSimpleName()+" must use lower-case value: "+value);try{return Enum.valueOf(type,value.toUpperCase(Locale.ROOT));}catch(IllegalArgumentException ex){throw bad("unknown "+type.getSimpleName()+" value: "+value);}}
  private static <T>T nullable(Map<String,Object>m,String k,java.util.function.Function<Object,T>f){Object v=req(m,k);return v==null?null:f.apply(v);}

  private static void jsonOnly(Object v){
    if(v==null||v instanceof String||v instanceof Boolean)return;
    if(v instanceof BigDecimal||v instanceof BigInteger)return;
    if(v instanceof Byte||v instanceof Short||v instanceof Integer||v instanceof Long)return;
    if(v instanceof Float n){if(!Float.isFinite(n))throw bad("JSON number must be finite");return;}
    if(v instanceof Double n){if(!Double.isFinite(n))throw bad("JSON number must be finite");return;}
    if(v instanceof List<?>l){for(Object x:l)jsonOnly(x);return;}
    if(v instanceof Map<?,?>m){for(Map.Entry<?,?>e:m.entrySet()){if(!(e.getKey() instanceof String))throw bad("JSON object keys must be strings");jsonOnly(e.getValue());}return;}
    throw bad("unsupported JSON value type: "+v.getClass().getName());
  }

  private Object readJson(Path path)throws IOException{
    Objects.requireNonNull(path,"path");byte[]bytes=Files.readAllBytes(path);
    String text=StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString();
    try{return StrictJson.parse(text);}catch(IllegalArgumentException ex){throw malformed(path,ex);}
  }
  private static IOException malformed(Path path,RuntimeException ex){return new IOException("invalid schema-v1 JSON at "+path+": "+ex.getMessage(),ex);}
  private static void atomicWrite(Path target,String json)throws IOException{
    Objects.requireNonNull(target,"target");Path absolute=target.toAbsolutePath().normalize();Path parent=absolute.getParent();if(parent==null)throw new IOException("report path has no parent: "+target);Files.createDirectories(parent);
    Path temp=Files.createTempFile(parent,"."+absolute.getFileName()+".",".tmp");boolean moved=false;
    try{byte[]data=(json+"\n").getBytes(StandardCharsets.UTF_8);try(FileChannel channel=FileChannel.open(temp,StandardOpenOption.WRITE,StandardOpenOption.TRUNCATE_EXISTING)){ByteBuffer b=ByteBuffer.wrap(data);while(b.hasRemaining())channel.write(b);channel.force(true);}Files.move(temp,absolute,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);moved=true;}
    catch(AtomicMoveNotSupportedException ex){throw new IOException("atomic replacement is not supported for "+target,ex);}
    finally{if(!moved)Files.deleteIfExists(temp);}
  }
  private Path resolve(String path){Path p=Path.of(path);return(p.isAbsolute()?p:reportRoot.resolve(p)).normalize();}
  private String normalized(String path){return resolve(path).toAbsolutePath().normalize().toString();}
}
