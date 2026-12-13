package lib.kasuga.testkit;

/** Provides lifecycle hooks, assertions, and facade access for one automated test. */
public abstract class KasugaTestCase {
    /** Prepares test state before the test body runs. */
    protected void prepare(TestContext context) throws Exception {}

    /** Executes the required body of this test. */
    protected abstract void execute(TestContext context) throws Exception;

    /** Cleans up test state after the test body finishes. */
    protected void cleanup(TestContext context) throws Exception {}

    /** Returns the lazy world facade for the current execution. */
    protected final TestWorld world() {
        throw new UnsupportedOperationException();
    }

    /** Returns the lazy player facade for the current execution. */
    protected final TestPlayer player() {
        throw new UnsupportedOperationException();
    }

    /** Returns the client input facade for the current execution. */
    protected final TestInput input() {
        throw new UnsupportedOperationException();
    }

    /** Fails the current test when the condition is false. */
    protected final void assertTrue(String step, boolean condition) {
        throw new UnsupportedOperationException();
    }

    /** Fails the current test when the expected and actual values differ. */
    protected final void assertEquals(String step, Object expected, Object actual) {
        throw new UnsupportedOperationException();
    }

    /** Runs and records one bounded test action. */
    protected final <T> T step(String id, int timeoutTicks, TestAction<T> action) throws Exception {
        throw new UnsupportedOperationException();
    }

    /** Captures screenshot evidence for the named step. */
    @RequiresCapability(TestCapability.CLIENT_RENDERING)
    protected final EvidenceRef capture(String stepName) {
        throw new UnsupportedOperationException();
    }
}
