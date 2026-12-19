package cn.kycraft.lattice.create.content.train.circuit;

import net.minecraft.resources.ResourceLocation;

import java.util.*;

/**
 * Code-defined, constrained profiles. A profile can only ADD restrictions to the fixed circuit; it
 * cannot remove another monitor's brake, change traction mode, choose a cab or drive a vehicle.
 */
public final class TrainCircuitProfiles {
    @FunctionalInterface
    public interface Profile {
        TrainCircuitSystem.MonitorOutput additionalConstraints(
                TrainCircuitSystem.CabInput cab, List<TrainCircuitSystem.MonitorOutput> monitors);
    }

    public static final ResourceLocation BASIC =
            ResourceLocation.fromNamespaceAndPath("lattice", "basic");
    private static final Map<ResourceLocation, Profile> REGISTRY = new LinkedHashMap<>();

    static {
        REGISTRY.put(BASIC, (cab, monitors) -> TrainCircuitSystem.MonitorOutput.clear());
    }

    private TrainCircuitProfiles() {}

    public static synchronized void register(ResourceLocation id, Profile profile) {
        if (REGISTRY.putIfAbsent(Objects.requireNonNull(id), Objects.requireNonNull(profile))
                != null) throw new IllegalArgumentException("Duplicate circuit profile: " + id);
    }

    public static synchronized Profile get(ResourceLocation id) {
        Profile profile = REGISTRY.get(id);
        if (profile == null) throw new IllegalArgumentException("Unknown circuit profile: " + id);
        return profile;
    }

    public static synchronized Set<ResourceLocation> ids() {
        return Set.copyOf(REGISTRY.keySet());
    }
}
