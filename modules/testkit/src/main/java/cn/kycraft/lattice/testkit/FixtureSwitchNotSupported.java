package cn.kycraft.lattice.testkit;

/** Indicates that an execution requested a fixture different from its preloaded save. */
public final class FixtureSwitchNotSupported extends TestFailure {
    /** Creates a fixture switch failure with diagnostic text. */
    public FixtureSwitchNotSupported(String message) {
        super(message);
    }
}
