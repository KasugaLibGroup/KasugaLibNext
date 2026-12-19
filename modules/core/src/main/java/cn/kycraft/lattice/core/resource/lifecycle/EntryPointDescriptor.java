package cn.kycraft.lattice.core.resource.lifecycle;

import java.util.Objects;
import java.util.Set;

/**
 * Declares when and where a resource consumer participates in a generation.
 *
 * @param id identifier used to route resources to this consumer
 * @param inputTypes accepted resource types, or an empty set to accept any type
 * @param events lifecycle events supported by the consumer
 * @param sides concrete supported sides; declare client, server or none individually instead of
 * {@link LogicalSide#BOTH}
 * @param dependencies consumer IDs that must be active and prepared first in the same invocation
 * @param reloadable whether the consumer can participate in {@link ResourceEvent#RESOURCE_RELOAD}
 */
public record EntryPointDescriptor(String id, Set<String> inputTypes, Set<ResourceEvent> events,
                                   Set<LogicalSide> sides, Set<String> dependencies, boolean reloadable) {
    public EntryPointDescriptor {
        Objects.requireNonNull(id); inputTypes = Set.copyOf(inputTypes); events = Set.copyOf(events);
        sides = Set.copyOf(sides); dependencies = Set.copyOf(dependencies);
        if (sides.contains(LogicalSide.BOTH)) throw new IllegalArgumentException("Declare concrete supported sides");
    }
}
