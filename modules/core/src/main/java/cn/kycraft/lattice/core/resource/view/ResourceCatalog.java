package cn.kycraft.lattice.core.resource.view;

import cn.kycraft.lattice.core.resource.identity.ResourcePaths;
import cn.kycraft.lattice.core.resource.identity.ResourceUri;
import cn.kycraft.lattice.core.resource.source.ResourceSnapshot;
import cn.kycraft.lattice.core.resource.source.ResourceSnapshot.LocatedResourceFile;
import java.util.*;
import java.util.function.Predicate;

/** One scope/generation's directory, retaining every root provider. No decoding during queries. */
public final class ResourceCatalog {
    /**
     * Orders providers by ascending rank, breaking ties by concrete resource URI.
     */
    public static final Comparator<LocatedResourceFile> ORDER = Comparator
            .comparingInt((LocatedResourceFile f) -> f.descriptor().source().rank())
            .thenComparing(f -> f.descriptor().uri());
    private final String scopeId;
    private final long generation;
    private final Map<ResourceUri, LocatedResourceFile> concrete = new TreeMap<>();
    private final Map<String, List<LocatedResourceFile>> layers = new TreeMap<>();

    /**
     * Builds an indexed view without opening or decoding resource contents.
     *
     * @param scopeId identity of the resource scope
     * @param generation generation of that scope represented by the snapshots
     * @param snapshots scanned provider roots
     * @throws IllegalArgumentException if snapshots repeat a concrete entry or root, or providers of one path share a rank
     */
    public ResourceCatalog(String scopeId, long generation, Collection<ResourceSnapshot> snapshots) {
        this.scopeId = Objects.requireNonNull(scopeId); this.generation = generation;
        Set<String> roots = new HashSet<>();
        for (ResourceSnapshot snapshot : snapshots) {
            Set<String> snapshotRoots = new HashSet<>();
            for (LocatedResourceFile file : snapshot.files()) {
                var d = file.descriptor();
                String root = d.uri().sourceId() + "/" + d.uri().rootId();
                if (roots.contains(root)) throw new IllegalArgumentException("DUPLICATE_ENTRY: source/root: " + root);
                snapshotRoots.add(root);
                if (concrete.putIfAbsent(d.uri(), file) != null) throw new IllegalArgumentException("DUPLICATE_ENTRY: " + d.uri());
                layers.computeIfAbsent(d.logicalPath(), ignored -> new ArrayList<>()).add(file);
            }
            roots.addAll(snapshotRoots);
        }
        layers.values().forEach(stack -> {
            stack.sort(ORDER);
            for (int i = 1; i < stack.size(); i++) {
                if (stack.get(i - 1).descriptor().source().rank() == stack.get(i).descriptor().source().rank())
                    throw new IllegalArgumentException("ROUTING_CONFLICT: equal rank providers for " + stack.get(i).descriptor().logicalPath());
            }
        });
    }

    /**
     * @return the scope represented by this catalog
     */
    public String scopeId() { return scopeId; }
    /**
     * @return the generation represented by this catalog
     */
    public long generation() { return generation; }
    /**
     * @return an immutable list of all concrete entries, ordered by URI
     */
    public List<LocatedResourceFile> files() { return List.copyOf(concrete.values()); }
    /**
     * Looks up an exact provider URI without applying logical path precedence.
     *
     * @param uri concrete resource URI
     * @return the matching entry, or empty if it is absent
     */
    public Optional<LocatedResourceFile> concrete(ResourceUri uri) { return Optional.ofNullable(concrete.get(uri)); }
    /**
     * Resolves a logical key with no visibility restriction.
     *
     * @param key logical path and optional expected resource kind
     * @return the highest-ranked entry, or empty if it is absent
     * @throws IllegalArgumentException if the winning entry does not match the key
     */
    public Optional<LocatedResourceFile> find(ResourceKey key) { return find(key, ignored -> true); }
    /**
     * Resolves the highest-ranked visible provider and then checks the key against it.
     * A kind mismatch does not fall back to a lower-priority provider.
     *
     * @param key logical path and optional expected resource kind
     * @param visible selects accessible providers before precedence is applied
     * @return the winning visible entry, or empty when there is none
     * @throws IllegalArgumentException if the winning entry does not match the key
     */
    public Optional<LocatedResourceFile> find(ResourceKey key, Predicate<ResourceDescriptor> visible) {
        var stack = stack(key.logicalPath(), visible);
        if (stack.isEmpty()) return Optional.empty();
        var winner = stack.getLast(); key.check(winner.descriptor()); return Optional.of(winner);
    }
    /**
     * @param path exact logical path
     * @return its providers in ascending rank, including shadowed ones
     */
    public List<LocatedResourceFile> stack(String path) { return stack(path, ignored -> true); }
    /**
     * @param path exact logical path
     * @param visible selects accessible providers
     * @return visible providers in ascending rank, including shadowed ones
     */
    public List<LocatedResourceFile> stack(String path, Predicate<ResourceDescriptor> visible) {
        return layers.getOrDefault(path, List.of()).stream().filter(file -> visible.test(file.descriptor())).toList();
    }

    /**
     * Filters and paginates catalog descriptors without decoding their contents. Unless
     * all providers are requested, visibility and precedence select one winner per path
     * before the other query filters are applied. A filtered winner does not reveal the
     * lower-ranked providers it shadows.
     *
     * @param query filters, provider mode and pagination
     * @param visible selects accessible providers before precedence is applied
     * @return the immutable page of matching descriptors
     */
    public List<ResourceDescriptor> query(ResourceQuery query, Predicate<ResourceDescriptor> visible) {
        List<ResourceDescriptor> results = new ArrayList<>();
        for (var entry : layers.entrySet()) {
            List<LocatedResourceFile> allowed = entry.getValue().stream().filter(f -> visible.test(f.descriptor())).toList();
            if (!query.allProviders() && !allowed.isEmpty()) allowed = List.of(allowed.getLast());
            for (LocatedResourceFile file : allowed) {
                ResourceDescriptor d = file.descriptor();
                if (ResourcePaths.contains(query.prefix(), d.logicalPath())
                        && (query.type().isEmpty() || query.type().equals(d.type()))
                        && (query.subtype().isEmpty() || query.subtype().equals(d.subtype()))
                        && d.tags().containsAll(query.tags())
                        && (query.sources().isEmpty() || query.sources().contains(d.source().sourceId()))
                        && (query.owners().isEmpty() || query.owners().contains(d.source().ownerId()))) results.add(d);
            }
        }
        return results.stream().skip(query.offset()).limit(query.limit()).toList();
    }
}
