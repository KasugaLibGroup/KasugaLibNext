package cn.kycraft.lattice.testkit;

import java.util.Collections;
import java.util.EnumSet;
import java.util.Objects;
import java.util.Optional;
import java.util.Random;
import java.util.Set;
import java.util.function.Consumer;

/** Exposes the narrow per-execution values and handles available to a test. */
public final class TestContext {
    private final String testId;
    private final ExecutionEnvironment backend;
    private final Set<TestCapability> declaredCapabilities;
    private final Set<TestCapability> backendCapabilities;
    private final CapabilityGuard capabilityGuard;
    private String currentStepId;
    private int currentStepTimeoutTicks;
    private long currentStepStartedTick;
    private boolean currentStepTickEntered;
    private final Consumer<String> logSink;
    private final TestReportHandle reportHandle;
    private final EvidenceCollector evidenceCollector;
    private final Optional<SaveRef> fixtureRef;
    private final long randomSeed;
    private final Random random;
    private volatile boolean closed;

    /** Creates a context whose lifetime is controlled by the test executor. */
    TestContext(String testId, ExecutionEnvironment backend, Set<TestCapability> declaredCapabilities,
                Set<TestCapability> backendCapabilities, Consumer<String> logSink,
                TestReportHandle reportHandle, EvidenceCollector evidenceCollector,
                Optional<SaveRef> fixtureRef, long randomSeed) {
        this.testId = requireText(testId, "testId");
        this.backend = Objects.requireNonNull(backend, "backend");
        this.declaredCapabilities = immutableCapabilities(declaredCapabilities);
        this.backendCapabilities = immutableCapabilities(backendCapabilities);
        this.capabilityGuard = new CapabilityGuard(this);
        Consumer<String> sink = Objects.requireNonNull(logSink, "logSink");
        this.logSink = line -> { ensureOpen(); sink.accept(line); };
        TestReportHandle report = Objects.requireNonNull(reportHandle, "reportHandle");
        this.reportHandle = (key, value) -> { ensureOpen(); report.note(key, value); };
        EvidenceCollector collector = Objects.requireNonNull(evidenceCollector, "evidenceCollector");
        this.evidenceCollector = evidence -> { ensureOpen(); collector.add(evidence); };
        this.fixtureRef = Objects.requireNonNull(fixtureRef, "fixtureRef");
        this.randomSeed = randomSeed;
        this.random = new ExecutionRandom(randomSeed, this);
    }

    private static Set<TestCapability> immutableCapabilities(Set<TestCapability> values) {
        Objects.requireNonNull(values, "capabilities");
        return Collections.unmodifiableSet(values.isEmpty() ? EnumSet.noneOf(TestCapability.class) : EnumSet.copyOf(values));
    }
    private static String requireText(String value, String name) {
        if (value == null || value.isBlank()) throw new IllegalArgumentException(name + " must not be blank");
        return value;
    }

    /** Returns the stable identifier of the running test. */
    public String testId() {
        ensureOpen(); return testId;
    }

    /** Returns the selected backend for this execution. */
    public ExecutionEnvironment backend() {
        ensureOpen(); return backend;
    }

    /** Returns the immutable capabilities declared by the test annotation. */
    public Set<TestCapability> declaredCapabilities() {
        ensureOpen(); return declaredCapabilities;
    }

    /** Returns the immutable capabilities supplied by the selected backend. */
    public Set<TestCapability> backendCapabilities() {
        ensureOpen(); return backendCapabilities;
    }

    /** Returns the guard used to check declared and backend capabilities. */
    public CapabilityGuard capabilityGuard() {
        ensureOpen(); return capabilityGuard;
    }

    /** Returns the current step identifier or null when no step is active. */
    public String currentStepId() {
        ensureOpen(); return currentStepId;
    }

    /** Returns the current step tick budget or zero when no step is active. */
    public int currentStepTimeoutTicks() {
        ensureOpen(); return currentStepTimeoutTicks;
    }

    /** Returns the tick when the active step first entered its target thread or zero when inactive. */
    public long currentStepStartedTick() {
        ensureOpen(); return currentStepStartedTick;
    }

    /** Returns the append-only test log sink. */
    public Consumer<String> logSink() {
        ensureOpen(); return logSink;
    }

    /** Returns the handle for adding report notes without changing test status. */
    public TestReportHandle reportHandle() {
        ensureOpen(); return reportHandle;
    }

    /** Returns the collector that records screenshot evidence references. */
    public EvidenceCollector evidenceCollector() {
        ensureOpen(); return evidenceCollector;
    }

    /** Returns the optional isolated fixture reference for this execution. */
    public Optional<SaveRef> fixtureRef() {
        ensureOpen(); return fixtureRef;
    }

    /** Returns the reproducible seed assigned to this test execution. */
    public long randomSeed() {
        ensureOpen(); return randomSeed;
    }

    /** Returns the deterministic random source assigned to this execution. */
    public Random random() {
        ensureOpen(); return random;
    }

    synchronized void enterStep(String id, int ticks, long startedTick) {
        ensureOpen();
        if (currentStepId != null) throw new IllegalStateException("Nested steps are not supported");
        currentStepId = requireText(id, "step id");
        currentStepTimeoutTicks = ticks;
        currentStepStartedTick = startedTick;
        currentStepTickEntered = false;
    }
    synchronized void markCurrentStepStartedTick(long tick) {
        ensureOpen();
        if (currentStepId != null && !currentStepTickEntered) { currentStepStartedTick = tick; currentStepTickEntered = true; }
    }
    synchronized void clearStep() { currentStepId = null; currentStepTimeoutTicks = 0; currentStepStartedTick = 0; currentStepTickEntered = false; }
    synchronized void closeContext() { closed = true; clearStep(); }
    void ensureOpen() { if (closed) throw new IllegalStateException("TestContext is closed"); }

    private static final class ExecutionRandom extends Random {
        private TestContext owner;
        ExecutionRandom(long seed, TestContext owner) { super(seed); this.owner = owner; }
        @Override protected int next(int bits) { if (owner != null) owner.ensureOpen(); return super.next(bits); }
        @Override public synchronized void setSeed(long seed) { if (owner != null) owner.ensureOpen(); super.setSeed(seed); }
    }

    /** Checks that required capabilities were both declared and supplied. */
    public static final class CapabilityGuard {
        private final TestContext owner;
        /** Creates a guard owned by the test executor. */
        CapabilityGuard(TestContext owner) { this.owner = owner; }

        /** Rejects an operation unless every requested capability is available. */
        public void require(TestCapability... required) {
            owner.ensureOpen();
            Objects.requireNonNull(required, "required");
            EnumSet<TestCapability> missingDeclared = EnumSet.noneOf(TestCapability.class);
            EnumSet<TestCapability> missingBackend = EnumSet.noneOf(TestCapability.class);
            for (TestCapability capability : required) {
                Objects.requireNonNull(capability, "required capability");
                if (!owner.declaredCapabilities.contains(capability)) missingDeclared.add(capability);
                if (!owner.backendCapabilities.contains(capability)) missingBackend.add(capability);
            }
            if (!missingDeclared.isEmpty() || !missingBackend.isEmpty()) {
                throw new TestFailure(owner.testId, owner.currentStepId,
                        TestValue.of(missingDeclared.toString()),
                        TestValue.of("missingDeclared=" + missingDeclared + ", missingBackend=" + missingBackend),
                        null, "CAPABILITY_NOT_AVAILABLE: missingDeclared=" + missingDeclared + ", missingBackend=" + missingBackend);
            }
        }
    }
}
