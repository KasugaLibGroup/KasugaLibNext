package lib.kasuga.testkit;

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
    private final Consumer<String> logSink;
    private final TestReportHandle reportHandle;
    private final EvidenceCollector evidenceCollector;
    private final Optional<SaveRef> fixtureRef;
    private final long randomSeed;
    private final Random random;

    /** Creates a context whose lifetime is controlled by the test executor. */
    TestContext() {
        throw new UnsupportedOperationException();
    }

    /** Returns the stable identifier of the running test. */
    public String testId() {
        throw new UnsupportedOperationException();
    }

    /** Returns the selected backend for this execution. */
    public ExecutionEnvironment backend() {
        throw new UnsupportedOperationException();
    }

    /** Returns the immutable capabilities declared by the test annotation. */
    public Set<TestCapability> declaredCapabilities() {
        throw new UnsupportedOperationException();
    }

    /** Returns the immutable capabilities supplied by the selected backend. */
    public Set<TestCapability> backendCapabilities() {
        throw new UnsupportedOperationException();
    }

    /** Returns the guard used to check declared and backend capabilities. */
    public CapabilityGuard capabilityGuard() {
        throw new UnsupportedOperationException();
    }

    /** Returns the current step identifier or null when no step is active. */
    public String currentStepId() {
        throw new UnsupportedOperationException();
    }

    /** Returns the current step tick budget or zero when no step is active. */
    public int currentStepTimeoutTicks() {
        throw new UnsupportedOperationException();
    }

    /** Returns the tick when the active step first entered its target thread or zero when inactive. */
    public long currentStepStartedTick() {
        throw new UnsupportedOperationException();
    }

    /** Returns the append-only test log sink. */
    public Consumer<String> logSink() {
        throw new UnsupportedOperationException();
    }

    /** Returns the handle for adding report notes without changing test status. */
    public TestReportHandle reportHandle() {
        throw new UnsupportedOperationException();
    }

    /** Returns the collector that records screenshot evidence references. */
    public EvidenceCollector evidenceCollector() {
        throw new UnsupportedOperationException();
    }

    /** Returns the optional isolated fixture reference for this execution. */
    public Optional<SaveRef> fixtureRef() {
        throw new UnsupportedOperationException();
    }

    /** Returns the reproducible seed assigned to this test execution. */
    public long randomSeed() {
        throw new UnsupportedOperationException();
    }

    /** Returns the deterministic random source assigned to this execution. */
    public Random random() {
        throw new UnsupportedOperationException();
    }

    /** Checks that required capabilities were both declared and supplied. */
    public static final class CapabilityGuard {
        /** Creates a guard owned by the test executor. */
        CapabilityGuard() {
            throw new UnsupportedOperationException();
        }

        /** Rejects an operation unless every requested capability is available. */
        public void require(TestCapability... required) {
            throw new UnsupportedOperationException();
        }
    }
}
