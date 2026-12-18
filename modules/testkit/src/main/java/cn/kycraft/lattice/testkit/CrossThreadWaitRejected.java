package cn.kycraft.lattice.testkit;

/** Indicates that synchronous cross-thread waiting would risk a deadlock. */
public final class CrossThreadWaitRejected extends TestFailure {
    /** Creates a rejected cross-thread wait failure with diagnostic text. */
    public CrossThreadWaitRejected(String message) {
        super(message);
    }
}
