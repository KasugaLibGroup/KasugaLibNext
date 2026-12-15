package cn.kycraft.lattice.testkit;

/** Indicates that a tick or wall-clock test budget expired. */
public final class TestTimeout extends TestFailure {
    /** Creates a timeout failure with diagnostic text. */
    public TestTimeout(String message) {
        super(message);
    }
}
