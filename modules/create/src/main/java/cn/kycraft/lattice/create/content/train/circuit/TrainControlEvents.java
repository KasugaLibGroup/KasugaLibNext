package cn.kycraft.lattice.create.content.train.circuit;

import cn.kycraft.lattice.create.content.train.security.CarriageEventBus;

import net.minecraft.resources.ResourceLocation;

/** Carriage-local requests and retained protection/decision snapshots. */
public final class TrainControlEvents {
    private TrainControlEvents() {}

    public static final CarriageEventBus.Type<TrainCircuitSystem.CabInput> CAB =
            type("cab_input", TrainCircuitSystem.CabInput.class, false);
    public static final CarriageEventBus.Type<TrainCircuitSystem.MonitorOutput> CONSTRAINT =
            type("monitor_constraint", TrainCircuitSystem.MonitorOutput.class, true);
    public static final CarriageEventBus.Type<TrainCircuitSystem.Resolution> RESOLUTION =
            type("circuit_resolution", TrainCircuitSystem.Resolution.class, true);

    private static <T> CarriageEventBus.Type<T> type(String name, Class<T> type, boolean retained) {
        return new CarriageEventBus.Type<>(
                ResourceLocation.fromNamespaceAndPath("lattice", name), type, retained);
    }
}
