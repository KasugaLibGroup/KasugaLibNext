package cn.kycraft.lattice.testkit;

/** Represents a structured failure associated with a test and optional step. */
public class TestFailure extends RuntimeException {
    private final String testId;
    private final String stepId;
    private final TestValue expected;
    private final TestValue actual;
    private final Long tick;

    /** Creates a failure with only a diagnostic message. */
    public TestFailure(String message) {
        this(null, null, null, null, null, message);
    }

    /** Creates a failure with its test, step, values, tick, and message. */
    public TestFailure(String testId, String stepId, TestValue expected, TestValue actual, Long tick, String message) {
        super(message);
        this.testId = testId;
        this.stepId = stepId;
        this.expected = expected;
        this.actual = actual;
        this.tick = tick;
    }

    /** Returns the associated test identifier or null when unavailable. */
    public String testId() {
        return testId;
    }

    /** Returns the associated step identifier or null when unavailable. */
    public String stepId() {
        return stepId;
    }

    /** Returns the expected strict test value or null when unavailable. */
    public TestValue expected() {
        return expected;
    }

    /** Returns the actual strict test value or null when unavailable. */
    public TestValue actual() {
        return actual;
    }

    /** Returns the associated game tick or null when unavailable. */
    public Long tick() {
        return tick;
    }
}
