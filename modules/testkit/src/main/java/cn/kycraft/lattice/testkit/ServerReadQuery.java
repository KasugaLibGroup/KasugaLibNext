package cn.kycraft.lattice.testkit;

import java.util.Objects;

/** Carries a consumer adapter identifier and JSON-compatible query value. */
public record ServerReadQuery<T extends TestValue>(String adapterId, TestValue query) {
    /** Creates a query addressed to a registered server read adapter. */
    public ServerReadQuery {
        Objects.requireNonNull(adapterId, "adapterId");
        Objects.requireNonNull(query, "query");
        query = TestValue.of(query);
    }

    /** Returns the registered adapter identifier addressed by this query. */
    @Override
    public String adapterId() {
        return adapterId;
    }

    /** Returns the immutable query value supplied to the adapter. */
    @Override
    public TestValue query() {
        return query;
    }

    /** Converts a JSON-compatible query object into a typed domain query. */
    public static <T extends TestValue> ServerReadQuery<T> domain(String adapterId, Object query) {
        return new ServerReadQuery<>(adapterId, TestValue.of(query));
    }
}
