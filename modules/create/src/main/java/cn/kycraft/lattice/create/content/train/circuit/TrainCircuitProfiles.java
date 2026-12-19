package cn.kycraft.lattice.create.content.train.circuit;

import net.minecraft.resources.ResourceLocation;

import java.util.*;

/**
 * Registry of code-defined profiles that add restrictions to the train circuit. The circuit
 * combines the profile output with the constraints supplied by its monitors.
 */
public final class TrainCircuitProfiles {
    /** Computes additional restrictions during server-side circuit resolution. */
    @FunctionalInterface
    public interface Profile {
        /**
         * Evaluates the current cab request and the active monitor outputs.
         *
         * @param cab cab input used by this resolution
         * @param monitors read-only snapshot of contributing monitor outputs
         * @return additional constraints, or {@link TrainCircuitSystem.MonitorOutput#clear()} to add none
         */
        TrainCircuitSystem.MonitorOutput additionalConstraints(
                TrainCircuitSystem.CabInput cab, List<TrainCircuitSystem.MonitorOutput> monitors);
    }

    /** Built-in profile ID that preserves the circuit's default constraints. */
    public static final ResourceLocation BASIC =
            ResourceLocation.fromNamespaceAndPath("lattice", "basic");
    private static final Map<ResourceLocation, Profile> REGISTRY = new LinkedHashMap<>();

    static {
        REGISTRY.put(BASIC, (cab, monitors) -> TrainCircuitSystem.MonitorOutput.clear());
    }

    private TrainCircuitProfiles() {}

    /**
     * Registers a profile under a new ID. Register during mod setup before selecting the profile.
     *
     * @param id unique profile identifier
     * @param profile implementation to invoke when this profile is selected
     * @throws IllegalArgumentException if the ID is already registered
     * @throws NullPointerException if either argument is {@code null}
     */
    public static synchronized void register(ResourceLocation id, Profile profile) {
        if (REGISTRY.putIfAbsent(Objects.requireNonNull(id), Objects.requireNonNull(profile))
                != null) throw new IllegalArgumentException("Duplicate circuit profile: " + id);
    }

    /**
     * Looks up a registered profile.
     *
     * @param id profile identifier
     * @return the registered implementation
     * @throws IllegalArgumentException if the ID is unknown
     */
    public static synchronized Profile get(ResourceLocation id) {
        Profile profile = REGISTRY.get(id);
        if (profile == null) throw new IllegalArgumentException("Unknown circuit profile: " + id);
        return profile;
    }

    /** @return an immutable snapshot of registered profile IDs */
    public static synchronized Set<ResourceLocation> ids() {
        return Set.copyOf(REGISTRY.keySet());
    }
}
