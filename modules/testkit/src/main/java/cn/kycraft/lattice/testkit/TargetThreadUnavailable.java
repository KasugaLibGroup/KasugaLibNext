package cn.kycraft.lattice.testkit;

/** Indicates that a target game thread stopped responding before a bridge call. */
public final class TargetThreadUnavailable extends TestFailure {
    /** Creates a target-thread availability failure with diagnostic text. */
    public TargetThreadUnavailable(String message) {
        super(message);
    }
}
