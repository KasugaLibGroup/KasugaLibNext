package cn.kycraft.lattice.registration.data_driven.context;

import cn.kycraft.lattice.registration.data_driven.pipeline.LocatedDefinition;
import cn.kycraft.lattice.registration.data_driven.pipeline.PreparedArtifacts;

import javax.annotation.Nullable;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;

/**
 * Mutable build-time context shared by {@link cn.kycraft.lattice.registration.data_driven.TypeHandler}s
 * during one registration or reload pass.
 *
 * <p>The context exposes the host mod id, the root registration group, strict-mode state and
 * immutable precompiled artifacts. While a handler applies a definition,
 * {@link #getCurrentDefinition()}, source provenance and JSON pointer are available for
 * diagnostics; {@link #withCurrentDefinition} scopes and restores that state safely.</p>
 */
public class BuildContext {

    private final String modId;
    private final JsonRegistryGroup rootGroup;
    private final boolean strict;
    private final PreparedArtifacts artifacts;
    private final Map<String, Map<String, Object>> metaStore = new LinkedHashMap<>();
    private LocatedDefinition<?> currentDefinition;

    public BuildContext(String modId, JsonRegistryGroup rootGroup) {
        this(modId, rootGroup, false, PreparedArtifacts.empty());
    }

    public BuildContext(String modId, JsonRegistryGroup rootGroup, boolean strict) {
        this(modId, rootGroup, strict, PreparedArtifacts.empty());
    }

    public BuildContext(
            String modId,
            JsonRegistryGroup rootGroup,
            boolean strict,
            PreparedArtifacts artifacts
    ) {
        this.modId = modId;
        this.rootGroup = rootGroup;
        this.strict = strict;
        this.artifacts = java.util.Objects.requireNonNull(artifacts, "artifacts");
    }

    /**
     * Historical name for the host mod id. Use {@link #getHostModId()} when the distinction from a
     * content source owner matters.
     */
    public String getModId() { return modId; }

    /** Returns the mod id hosting this build, which may differ from a content source owner. */
    public String getHostModId() { return modId; }

    /** Returns the root group receiving registrations created by handlers. */
    public JsonRegistryGroup getRootGroup() { return rootGroup; }

    /** Returns whether strict preflight and validation are enabled. */
    public boolean isStrict() { return strict; }

    /** Returns the immutable artifacts compiled for this pass. */
    public PreparedArtifacts artifacts() {
        return artifacts;
    }

    /**
     * Returns one compiled artifact by type.
     *
     * @param type the artifact class
     * @param <T> the artifact type
     * @throws IllegalArgumentException if the artifact is absent
     */
    public <T> T artifact(Class<T> type) {
        return artifacts.get(type);
    }

    /** Returns the definition currently being applied, if any. */
    public Optional<LocatedDefinition<?>> getCurrentDefinition() {
        return Optional.ofNullable(currentDefinition);
    }

    @Nullable
    public String getSourceId() {
        return currentDefinition == null ? null : currentDefinition.source().sourceId();
    }

    @Nullable
    public String getOwnerId() {
        return currentDefinition == null ? null : currentDefinition.source().ownerId();
    }

    public Set<String> getNamespaces() {
        return currentDefinition == null ? Set.of() : currentDefinition.source().namespaces();
    }

    @Nullable
    public String getCurrentHandlerType() {
        return currentDefinition == null ? null : currentDefinition.typeName();
    }

    @Nullable
    public String getCurrentLogicalPath() {
        return currentDefinition == null ? null : currentDefinition.logicalPath().value();
    }

    @Nullable
    public String getCurrentJsonPointer() {
        return currentDefinition == null ? null : currentDefinition.jsonPointer();
    }

    /**
     * Runs apply while exposing immutable source and definition provenance to the handler.
     */
    public <R> R withCurrentDefinition(LocatedDefinition<?> definition, Supplier<R> action) {
        LocatedDefinition<?> previous = currentDefinition;
        currentDefinition = definition;
        try {
            return action.get();
        } finally {
            currentDefinition = previous;
        }
    }

    @SuppressWarnings("unchecked")
    public <T> void putMeta(String typeName, String id, T value) {
        metaStore.computeIfAbsent(typeName, k -> new LinkedHashMap<>()).put(id, value);
    }

    @SuppressWarnings("unchecked")
    public <T> T getMeta(String typeName, String id) {
        Map<String, Object> map = metaStore.get(typeName);
        return map != null ? (T) map.get(id) : null;
    }
}
