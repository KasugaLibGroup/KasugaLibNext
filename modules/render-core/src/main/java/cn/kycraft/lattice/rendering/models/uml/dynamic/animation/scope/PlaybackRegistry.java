package cn.kycraft.lattice.rendering.models.uml.dynamic.animation.scope;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * Owns active playback identities and lifecycle state for one authority scope.
 *
 * <p>It allocates instance IDs and manages parent/child relationships. It does not calculate local
 * time, scan events or sample content.
 */
public final class PlaybackRegistry {

    private static final PlaybackRegistrySnapshot EMPTY = new PlaybackRegistrySnapshot(List.of());

    private final UUID authorityScopeId;
    private final Map<PlaybackInstanceId, PlaybackInstanceState> instances;
    private long nextSequence = 1;

    /**
     * Creates an empty registry with its first sequence set to one.
     *
     * @param authorityScopeId scope that will own all new instances
     * @throws NullPointerException if the scope ID is null
     */
    public PlaybackRegistry(UUID authorityScopeId) {
        this.authorityScopeId = Objects.requireNonNull(authorityScopeId, "authorityScopeId");
        this.instances = new LinkedHashMap<>();
    }

    /**
     * Registers a new unpaused playback with no parent.
     *
     * @param definitionId non-blank ID of the playback definition
     * @param binding root timeline to source time binding
     * @return allocated instance ID
     */
    public PlaybackInstanceId addRoot(String definitionId, PlaybackBinding binding) {
        return add(definitionId, binding, Optional.empty());
    }

    /**
     * Registers a new unpaused playback under an existing parent.
     *
     * @param parentId known parent instance in this scope
     * @param definitionId non-blank ID of the playback definition
     * @param binding parent-local to source-local time binding
     * @return allocated instance ID
     * @throws IllegalArgumentException if the parent is unknown or the definition ID is blank
     */
    public PlaybackInstanceId addChild(
            PlaybackInstanceId parentId,
            String definitionId,
            PlaybackBinding binding
    ) {
        Objects.requireNonNull(parentId, "parentId");
        requireKnown(parentId);
        requireScope(parentId);
        return add(definitionId, binding, Optional.of(parentId));
    }

    /**
     * Removes the selected playback and all of its descendants.
     *
     * @param rootId existing root of the subtree to remove
     * @throws IllegalArgumentException if the instance is unknown
     */
    public void stopSubtree(PlaybackInstanceId rootId) {
        requireKnown(rootId);
        for (PlaybackInstanceId id : subtreeIds(rootId)) {
            instances.remove(id);
        }
    }

    /**
     * Pauses the selected playback and all descendants using root time zero.
     *
     * @param rootId existing root of the subtree to pause
     * @see #pauseSubtree(PlaybackInstanceId, double)
     */
    public void pauseSubtree(PlaybackInstanceId rootId) {
        pauseSubtree(rootId, 0.0);
    }

    /**
     * Resumes the selected playback and all descendants using root time zero.
     *
     * @param rootId existing root of the subtree to resume
     * @see #resumeSubtree(PlaybackInstanceId, double)
     */
    public void resumeSubtree(PlaybackInstanceId rootId) {
        resumeSubtree(rootId, 0.0);
    }

    /**
     * Pauses the selected playback and descendants. Already-paused instances retain their pause timestamp.
     *
     * @param rootId existing root of the subtree to pause
     * @param rootTime finite non-negative root time in seconds
     * @throws IllegalArgumentException if the instance is unknown or the time is invalid
     */
    public void pauseSubtree(PlaybackInstanceId rootId, double rootTime) {
        updateSubtree(rootId, state -> state.withPaused(true, rootTime));
    }

    /**
     * Resumes the selected playback and descendants, recording elapsed pauses.
     *
     * @param rootId existing root of the subtree to resume
     * @param rootTime finite non-negative root time in seconds
     * @throws IllegalArgumentException if the instance is unknown or pause accounting rejects the time
     */
    public void resumeSubtree(PlaybackInstanceId rootId, double rootTime) {
        updateSubtree(rootId, state -> state.withPaused(false, rootTime));
    }

    /**
     * Replaces one instance's speed multiplier, without re-anchoring placement or source time.
     *
     * @param id existing playback instance
     * @param speed finite non-negative source time multiplier
     */
    public void setSpeed(PlaybackInstanceId id, double speed) {
        update(id, state -> state.withBinding(state.binding().withSpeed(speed)));
    }

    /**
     * Changes how one instance treats the end of its source range.
     *
     * @param id existing playback instance
     * @param boundaryPolicy replacement source boundary policy
     */
    public void setBoundaryPolicy(
            PlaybackInstanceId id,
            PlaybackBoundaryPolicy boundaryPolicy
    ) {
        update(id, state ->
                state.withBinding(state.binding().withBoundaryPolicy(boundaryPolicy)));
    }

    /**
     * Replaces the placement start and source start without changing either duration.
     * For a child, the placement start is interpreted in its parent's local time.
     *
     * @param id existing playback instance
     * @param rootTime finite placement start, in the instance's parent time domain
     * @param sourceTime finite non-negative source start in seconds
     * @throws IllegalArgumentException if the instance is unknown or the binding rejects the times
     */
    public void seek(PlaybackInstanceId id, double rootTime, double sourceTime) {
        if (!Double.isFinite(rootTime)) {
            throw new IllegalArgumentException("rootTime must be finite");
        }
        if (!Double.isFinite(sourceTime) || sourceTime < 0.0) {
            throw new IllegalArgumentException("sourceTime must be finite and non-negative");
        }
        update(id, state -> state.withBinding(
                state.binding()
                        .withPlacementStart(rootTime)
                        .withSourceStart(sourceTime)));
    }

    /**
     * Replaces the definition and binding while preserving the instance ID, parent, and pause accounting.
     *
     * @param id existing playback instance
     * @param definitionId non-blank ID of the replacement definition
     * @param binding replacement time binding
     */
    public void replace(
            PlaybackInstanceId id,
            String definitionId,
            PlaybackBinding binding
    ) {
        Objects.requireNonNull(definitionId, "definitionId");
        Objects.requireNonNull(binding, "binding");
        update(id, state -> state.withDefinitionId(definitionId).withBinding(binding));
    }

    /**
     * Replaces the definition while retaining the existing binding.
     *
     * @param id existing playback instance
     * @param definitionId non-blank ID of the replacement definition
     */
    public void replace(PlaybackInstanceId id, String definitionId) {
        PlaybackInstanceState current = state(id);
        replace(id, definitionId, current.binding());
    }

    /**
     * Replaces the registry contents in snapshot order and sets the next sequence to one
     * more than the highest restored sequence, or one for an empty snapshot. This does
     * not check whether the restored parent links are complete or acyclic.
     *
     * @param snapshot new registry state
     * @throws NullPointerException if the snapshot is null
     * @throws IllegalArgumentException if any instance belongs to another scope
     * @throws IllegalStateException if the snapshot contains the maximum sequence value
     */
    public void restore(PlaybackRegistrySnapshot snapshot) {
        Objects.requireNonNull(snapshot, "snapshot");
        Map<PlaybackInstanceId, PlaybackInstanceState> restored = new LinkedHashMap<>();
        long maximum = 0L;
        for (PlaybackInstanceState state : snapshot.instances()) {
            requireScope(state.id());
            restored.put(state.id(), state);
            maximum = Math.max(maximum, state.id().sequence());
        }
        if (maximum == Long.MAX_VALUE) {
            throw new IllegalStateException("playback instance sequence exhausted");
        }
        instances.clear();
        instances.putAll(restored);
        nextSequence = maximum + 1L;
    }

    /**
     * Looks up the current immutable state of an instance.
     *
     * @param id instance ID to look up
     * @return current instance state
     * @throws NullPointerException if the ID is null
     * @throws IllegalArgumentException if the instance is unknown
     */
    public PlaybackInstanceState state(PlaybackInstanceId id) {
        Objects.requireNonNull(id, "id");
        PlaybackInstanceState state = instances.get(id);
        if (state == null) {
            throw new IllegalArgumentException("unknown playback instance: " + id);
        }
        return state;
    }

    /**
     * Captures all registered states in their current registry order.
     *
     * @return immutable registry snapshot
     */
    public PlaybackRegistrySnapshot snapshot() {
        if (instances.isEmpty()) return EMPTY;
        return new PlaybackRegistrySnapshot(List.copyOf(instances.values()));
    }

    /**
     * Builds metadata-only playback views. Local time is zero, active is the inverse
     * of paused, and completed is false; use {@link PlaybackTimeGraph} for resolved status.
     *
     * @return unmodifiable list in registry order
     */
    public List<PlaybackView> playbacks() {
        return instances.values().stream()
                .map(state -> new PlaybackView(
                        state.id(),
                        state.definitionId(),
                        state.parentId().orElse(null),
                        0.0,
                        state.binding().speed(),
                        state.paused()))
                .toList();
    }

    /**
     * Returns the metadata-only views from {@link #playbacks()}.
     *
     * @return unmodifiable list in registry order
     */
    public List<PlaybackView> views() {
        return playbacks();
    }

    private PlaybackInstanceId add(
            String definitionId,
            PlaybackBinding binding,
            Optional<PlaybackInstanceId> parentId
    ) {
        Objects.requireNonNull(definitionId, "definitionId");
        Objects.requireNonNull(binding, "binding");
        if (nextSequence == Long.MAX_VALUE) {
            throw new IllegalStateException("playback instance sequence exhausted");
        }
        PlaybackInstanceId id = new PlaybackInstanceId(authorityScopeId, nextSequence++);
        PlaybackInstanceState state =
                new PlaybackInstanceState(
                        id, definitionId, parentId, binding,
                        false, Optional.empty(), 0.0);
        PlaybackInstanceState previous = instances.putIfAbsent(id, state);
        if (previous != null) {
            throw new IllegalStateException("duplicate playback instance id: " + id);
        }
        return id;
    }

    private void updateSubtree(
            PlaybackInstanceId rootId,
            StateUpdate update
    ) {
        requireKnown(rootId);
        for (PlaybackInstanceId id : subtreeIds(rootId)) {
            update(id, update);
        }
    }

    private void update(PlaybackInstanceId id, StateUpdate update) {
        PlaybackInstanceState current = state(id);
        instances.put(id, update.apply(current));
    }

    private List<PlaybackInstanceId> subtreeIds(PlaybackInstanceId rootId) {
        requireKnown(rootId);
        List<PlaybackInstanceId> result = new ArrayList<>();
        Deque<PlaybackInstanceId> pending = new ArrayDeque<>();
        pending.add(rootId);
        while (!pending.isEmpty()) {
            PlaybackInstanceId id = pending.removeFirst();
            result.add(id);
            for (PlaybackInstanceState state : instances.values()) {
                if (state.parentId().filter(id::equals).isPresent()) {
                    pending.addLast(state.id());
                }
            }
        }
        return List.copyOf(result);
    }

    private void requireKnown(PlaybackInstanceId id) {
        Objects.requireNonNull(id, "id");
        if (!instances.containsKey(id)) {
            throw new IllegalArgumentException("unknown playback instance: " + id);
        }
    }

    private void requireScope(PlaybackInstanceId id) {
        if (!authorityScopeId.equals(id.authorityScopeId())) {
            throw new IllegalArgumentException(
                    "playback instance belongs to another authority scope: " + id);
        }
    }

    @FunctionalInterface
    private interface StateUpdate {
        PlaybackInstanceState apply(PlaybackInstanceState state);
    }
}
