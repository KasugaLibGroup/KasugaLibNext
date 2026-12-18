package cn.kycraft.lattice.create.content.train.drive;

import cn.kycraft.lattice.create.content.train.circuit.TrainCircuitSystem;

import java.util.*;

/**
 * Legacy handle submission facade over the same constrained circuit; no independent execution
 * route.
 */
public final class TrainDrivingControl {
    private final TrainCircuitSystem circuit;
    private final cn.kycraft.lattice.create.content.train.device.TrainDeviceLocation location;
    private final Map<UUID, TrainDrivingControl> scoped = new HashMap<>();
    private final Map<UUID, TrainCircuitSystem.CabConnection> cabs = new HashMap<>();
    private long sampledTick = Long.MIN_VALUE;
    private Optional<CabCommand> sampled = Optional.empty();

    public TrainDrivingControl() {
        this(new TrainCircuitSystem(null));
    }

    public TrainDrivingControl(TrainCircuitSystem circuit) {
        this(circuit, null);
    }

    private TrainDrivingControl(
            TrainCircuitSystem circuit,
            cn.kycraft.lattice.create.content.train.device.TrainDeviceLocation location) {
        this.circuit = Objects.requireNonNull(circuit);
        this.location = location;
    }

    public synchronized TrainDrivingControl at(
            cn.kycraft.lattice.create.content.train.device.TrainDeviceLocation location) {
        var existing = scoped.get(location.carriageId());
        if (existing == null || !existing.location.sameRouting(location)) {
            existing = new TrainDrivingControl(circuit, location);
            scoped.put(location.carriageId(), existing);
        }
        return existing;
    }

    public TrainCircuitSystem circuit() {
        return circuit;
    }

    public synchronized void submit(UUID cab, CabCommand command) {
        cabs.computeIfAbsent(
                        cab,
                        id ->
                                location == null
                                        ? circuit.registerCab(id, "Cab " + id)
                                        : circuit.registerCab(location, id, "Cab " + id))
                .submit(
                        new TrainCircuitSystem.CabInput(
                                command.reverser(),
                                command.traction(),
                                command.brakeI(),
                                command.brakeD(),
                                false));
    }

    public synchronized void select(UUID cab) {
        if (location == null) circuit.selectCab(cab);
        else circuit.selectCab(location, cab);
    }

    public synchronized void release() {
        if (location == null) circuit.releaseCab();
        else circuit.releaseCab(location);
    }

    public synchronized void remove(UUID cab) {
        var connection = cabs.remove(cab);
        if (connection != null) connection.close();
    }

    public synchronized Optional<CabCommand> command(long tick) {
        if (sampledTick != tick) {
            sampledTick = tick;
            var resolved = circuit.resolve();
            sampled =
                    resolved.controlled()
                                    && (resolved.mode() == TrainCircuitSystem.TractionMode.LATTICE
                                            || resolved.tractionBlocked()
                                            || resolved.command().brake() > 0)
                            ? Optional.of(resolved.command())
                            : Optional.empty();
        }
        return sampled;
    }
}
