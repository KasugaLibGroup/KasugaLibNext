package cn.kycraft.lattice.testkit;

/** Provides the narrow append-only report note operation exposed to consumers. */
public interface TestReportHandle {
    /** Appends a diagnostic key and value without changing pass or fail status. */
    void note(String key, String value);
}
