package cn.kycraft.lattice.testkit;

import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;

/** Registers globally unique versioned consumer read adapters before test execution. */
public final class TestReadAdapterRegistry {
    private static final TestReadAdapterRegistry GLOBAL = new TestReadAdapterRegistry();
    private final Map<String, TestReadAdapter> adapters = new ConcurrentHashMap<>();
    /** Creates no independent registries because registration is process-wide. */
    private TestReadAdapterRegistry() {
    }

    /** Returns the process-wide adapter registry. */
    public static TestReadAdapterRegistry global() {
        return GLOBAL;
    }

    /** Registers an adapter or rejects a duplicate identifier or conflicting schema. */
    public static void register(TestReadAdapter adapter) {
        GLOBAL.registerAdapter(adapter);
    }

    private void registerAdapter(TestReadAdapter adapter) {
        Objects.requireNonNull(adapter, "adapter");
        String id = Objects.requireNonNull(adapter.adapterId(), "adapterId");
        String query = Objects.requireNonNull(adapter.querySchema(), "querySchema");
        String result = Objects.requireNonNull(adapter.resultSchema(), "resultSchema");
        if (!id.matches("[a-z0-9_.-]+(?::[a-z0-9_./-]+)?")) throw new IllegalArgumentException("Invalid adapter id: " + id);
        if (adapter.version() < 1 || query.isBlank() || result.isBlank()) throw new IllegalArgumentException("Adapter version and schemas must be valid: " + id);
        TestReadAdapter existing = adapters.putIfAbsent(id, adapter);
        if (existing != null) throw new IllegalStateException("Duplicate read adapter id: " + id
                + " (existing v" + existing.version() + " query=" + existing.querySchema() + " result=" + existing.resultSchema()
                + ", requested v" + adapter.version() + " query=" + query + " result=" + result + ")");
    }

    TestReadAdapter requireAdapter(String id) {
        TestReadAdapter adapter = adapters.get(id);
        if (adapter == null) throw new TestFailure("Unknown server read adapter: " + id);
        return adapter;
    }
}
