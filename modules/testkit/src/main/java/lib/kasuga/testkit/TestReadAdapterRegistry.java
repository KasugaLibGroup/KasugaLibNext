package lib.kasuga.testkit;

/** Registers globally unique versioned consumer read adapters before test execution. */
public final class TestReadAdapterRegistry {
    /** Creates no independent registries because registration is process-wide. */
    private TestReadAdapterRegistry() {
        throw new UnsupportedOperationException();
    }

    /** Returns the process-wide adapter registry. */
    public static TestReadAdapterRegistry global() {
        throw new UnsupportedOperationException();
    }

    /** Registers an adapter or rejects a duplicate identifier or conflicting schema. */
    public static void register(TestReadAdapter adapter) {
        throw new UnsupportedOperationException();
    }
}
