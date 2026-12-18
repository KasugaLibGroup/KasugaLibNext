package cn.kycraft.lattice.rendering.models.uml.loaders.assembly;

import cn.kycraft.lattice.rendering.models.uml.structure.Model;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.function.Predicate;

/** Bounded CPU geometry/rig cache. Synchronization ensures one assembly per concurrent cache miss. */
public final class ModelAssemblyCache {
    private final int maximumEntries;
    private final long maximumVertices;
    private final ModelAssembler assembler;
    private final Map<ModelAssembly.Request, ModelAssembly> entries = new LinkedHashMap<>(16, 0.75f, true);
    private long vertices, hits, misses, builds;

    /** Creates a 32-entry, one-million-vertex cache using the standard assembler. */
    public ModelAssemblyCache() { this(32, 1_000_000, ModelAssembler.standard()); }
    /** Creates a bounded cache using the standard assembler. */
    public ModelAssemblyCache(int maximumEntries, long maximumVertices) {
        this(maximumEntries, maximumVertices, ModelAssembler.standard());
    }
    /** Creates a bounded cache with an explicit assembler implementation. */
    public ModelAssemblyCache(int maximumEntries, long maximumVertices, ModelAssembler assembler) {
        if (maximumEntries < 1 || maximumVertices < 1) throw new IllegalArgumentException("positive cache limits required");
        this.maximumEntries = maximumEntries; this.maximumVertices = maximumVertices;
        this.assembler = Objects.requireNonNull(assembler, "assembler");
    }

    /**
     * Returns the cached assembly for {@code request}, building and retaining it on a miss.
     *
     * <p>Assemblies larger than the vertex budget are returned to the caller without entering
     * the cache. Concurrent misses for the same request are serialized.</p>
     */
    public synchronized ModelAssembly getOrAssemble(ModelAssembly.Request request) {
        Objects.requireNonNull(request, "request");
        ModelAssembly current = entries.get(request);
        if (current != null) { hits++; return current; }
        misses++;
        ModelAssembly result = Objects.requireNonNull(assembler.assemble(request), "assembler returned null");
        if (!request.equals(result.request())) throw new IllegalArgumentException("assembler returned a different request");
        builds++;
        int count = result.model().getVertices().length;
        if (count > maximumVertices) return result; // Usable result, but too large to retain.
        entries.put(request, result); vertices += count;
        var iterator = entries.entrySet().iterator();
        while (entries.size() > maximumEntries || vertices > maximumVertices) {
            var eldest = iterator.next();
            vertices -= eldest.getValue().model().getVertices().length;
            iterator.remove();
        }
        return result;
    }

    /** Invalidates every cached assembly that directly references {@code source}. */
    public synchronized int invalidate(Model source) {
        return invalidate(request -> request.parts().stream().anyMatch(part -> part.source().model() == source));
    }
    /** Invalidates every cached assembly containing the named part. */
    public synchronized int invalidate(String partId) {
        return invalidate(request -> request.parts().stream().anyMatch(part -> part.id().equals(partId)));
    }
    private int invalidate(Predicate<ModelAssembly.Request> match) {
        int removed = 0;
        var iterator = entries.entrySet().iterator();
        while (iterator.hasNext()) {
            var entry = iterator.next();
            if (match.test(entry.getKey())) {
                vertices -= entry.getValue().model().getVertices().length;
                iterator.remove(); removed++;
            }
        }
        return removed;
    }
    /** Removes all cached assemblies. */
    public synchronized void clear() { entries.clear(); vertices = 0; }
    /** Returns a point-in-time snapshot of cache counters and occupancy. */
    public synchronized Stats stats() { return new Stats(hits, misses, builds, entries.size(), vertices); }
    /**
     * Cache counters and current occupancy.
     *
     * @param hits successful cache lookups
     * @param misses lookups that required assembly
     * @param builds completed assemblies
     * @param entries retained cache entries
     * @param vertices total vertices retained in the cache
     */
    public record Stats(long hits, long misses, long builds, int entries, long vertices) {}
}
