package cn.kycraft.lattice.rendering.models.uml.dynamic.proxy;

import cn.kycraft.lattice.rendering.models.uml.dynamic.animation.scope.PlaybackBinding;
import cn.kycraft.lattice.rendering.models.uml.dynamic.animation.scope.TimelineEventDefinition;

import java.util.List;
import java.util.Objects;

/**
 * One playback root installed when a proxy session constructs its logical scope.
 * @param definitionId nonblank playback definition ID
 * @param binding playback binding installed for this root
 * @param events ordered timeline event definitions, copied on construction
 */
public record ProxyPlaybackRoot(
        String definitionId,
        PlaybackBinding binding,
        List<TimelineEventDefinition> events
) {

    /**
     * Creates a root and snapshots its timeline event list.
     * @throws IllegalArgumentException if the ID is blank
     * @throws NullPointerException if a component or event is null
     */
    public ProxyPlaybackRoot {
        Objects.requireNonNull(definitionId, "definitionId");
        if (definitionId.isBlank()) {
            throw new IllegalArgumentException("definitionId must not be blank");
        }
        Objects.requireNonNull(binding, "binding");
        events = List.copyOf(Objects.requireNonNull(events, "events"));
    }

    /**
     * Creates a playback root with no timeline events.
     * @param definitionId nonblank playback definition ID
     * @param binding playback binding installed for this root
     */
    public ProxyPlaybackRoot(String definitionId, PlaybackBinding binding) {
        this(definitionId, binding, List.of());
    }
}
