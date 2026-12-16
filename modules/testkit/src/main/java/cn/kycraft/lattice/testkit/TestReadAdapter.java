package cn.kycraft.lattice.testkit;

/** Defines a versioned, read-only consumer domain snapshot adapter. */
public interface TestReadAdapter {
    /** Returns the globally unique identifier for this adapter. */
    String adapterId();

    /** Returns the adapter contract version. */
    int version();

    /** Returns the schema identifier accepted for query values. */
    String querySchema();

    /** Returns the schema identifier produced for result values. */
    String resultSchema();

    /** Reads one immutable result using only the supplied read-only server view. */
    TestValue read(ServerReadView view, TestValue query) throws Exception;
}
