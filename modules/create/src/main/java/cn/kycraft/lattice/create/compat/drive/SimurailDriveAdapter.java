package cn.kycraft.lattice.create.compat.drive;

import com.crystaelix.simurail.content.bogey.PhysicsBogeyGroup;

import cn.kycraft.lattice.create.content.train.drive.CabCommand;
import cn.kycraft.lattice.create.content.train.drive.TrainDrivingControl;

import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.WeakHashMap;

/** Re-resolve the bogey group after uncoupling. Rebuilt groups start with native control. */
public final class SimurailDriveAdapter {
    private static final Map<PhysicsBogeyGroup, TrainDrivingControl> GROUPS = new WeakHashMap<>();

    private static final Map<
                    PhysicsBogeyGroup, cn.kycraft.lattice.create.content.train.device.TrainDeviceManager>
            MANAGERS = new WeakHashMap<>();

    private record Carrier(
            cn.kycraft.lattice.create.content.train.device.TrainDeviceLocation location,
            java.lang.ref.WeakReference<PhysicsBogeyGroup> group) {}

    private static final Map<java.util.UUID, Carrier> CARRIERS = new java.util.HashMap<>();
    private static final Map<
                    PhysicsBogeyGroup,
                    Map<
                            java.util.UUID,
                            java.lang.ref.WeakReference<
                                    cn.kycraft.lattice.create.content.train.device.TrainDeviceManager>>>
            LOCAL_MANAGERS = new WeakHashMap<>();

    public static synchronized void bind(
            PhysicsBogeyGroup group,
            cn.kycraft.lattice.create.content.train.device.TrainDeviceManager manager,
            cn.kycraft.lattice.create.content.train.device.TrainDeviceLocation location) {
        if (manager.getTrain() == null || !manager.getTrain().id.equals(location.trainId()))
            throw new IllegalArgumentException("Carrier manager");
        LOCAL_MANAGERS
                .computeIfAbsent(group, g -> new java.util.HashMap<>())
                .put(location.carriageId(), new java.lang.ref.WeakReference<>(manager));
        CARRIERS.put(
                location.carriageId(),
                new Carrier(location, new java.lang.ref.WeakReference<>(group)));
    }

    public static synchronized void unbind(java.util.UUID carriageId) {
        CARRIERS.remove(carriageId);
        for (var local : LOCAL_MANAGERS.values()) local.remove(carriageId);
        LOCAL_MANAGERS.entrySet().removeIf(e -> e.getValue().isEmpty());
    }

    public static synchronized java.util.OptionalDouble speed(
            cn.kycraft.lattice.create.content.train.device.TrainDeviceLocation location) {
        CARRIERS.values().removeIf(c -> c.group().get() == null);
        Carrier carrier = CARRIERS.get(location.carriageId());
        if (carrier == null || !carrier.location().trainId().equals(location.trainId()))
            return java.util.OptionalDouble.empty();
        var group = carrier.group().get();
        if (group == null || group.bogeys.isEmpty()) return java.util.OptionalDouble.empty();
        var bogey = group.getFirst();
        if (bogey.getGroup() != group || bogey.isRemoved()) return java.util.OptionalDouble.empty();
        // This is the bogey's measured longitudinal body velocity in metres/second, not kinetic
        // RPM.
        double speed = bogey.getMovementSpeed() * (group.isFirstReversed() ? -1 : 1);
        return Double.isFinite(speed)
                ? java.util.OptionalDouble.of(speed)
                : java.util.OptionalDouble.empty();
    }

    private SimurailDriveAdapter() {}

    /** Explicit carrier binding. The adapter does not discover acquisition inputs or LKJ data. */
    public static synchronized void bind(
            PhysicsBogeyGroup group,
            cn.kycraft.lattice.create.content.train.device.TrainDeviceManager manager) {
        MANAGERS.put(Objects.requireNonNull(group), Objects.requireNonNull(manager));
        GROUPS.put(group, manager.drivingControl());
    }

    public static synchronized cn.kycraft.lattice.create.content.train.circuit.TrainCircuitSystem circuit(
            PhysicsBogeyGroup group) {
        return controls(group).circuit();
    }

    public static synchronized boolean nativeMode(PhysicsBogeyGroup group) {
        var local = localResolution(group, Long.MIN_VALUE);
        if (LOCAL_MANAGERS.containsKey(group))
            return local.isEmpty()
                    || local.get().mode()
                            == cn.kycraft.lattice.create.content.train.circuit.TrainCircuitSystem
                                    .TractionMode.NATIVE;
        var control = GROUPS.get(group);
        return control == null
                || control.circuit().resolution().mode()
                        == cn.kycraft.lattice.create.content.train.circuit.TrainCircuitSystem.TractionMode
                                .NATIVE;
    }

    public static synchronized TrainDrivingControl controls(PhysicsBogeyGroup group) {
        return GROUPS.computeIfAbsent(
                Objects.requireNonNull(group), ignored -> new TrainDrivingControl());
    }

    private static Optional<cn.kycraft.lattice.create.content.train.circuit.TrainCircuitSystem.Resolution>
            localResolution(PhysicsBogeyGroup group, long tick) {
        var local = LOCAL_MANAGERS.get(group);
        if (local == null) return Optional.empty();
        local.entrySet()
                .removeIf(
                        e ->
                                e.getValue().get() == null
                                        || !CARRIERS.containsKey(e.getKey())
                                        || CARRIERS.get(e.getKey()).group().get() != group);
        var inputs =
                new java.util.ArrayList<
                        cn.kycraft.lattice.create.content.train.circuit.TrainCircuitSystem
                                .ArbitratedInput>();
        for (var entry : local.entrySet()) {
            var manager = entry.getValue().get();
            if (tick != Long.MIN_VALUE) manager.prepareControl(controlLevel(group), tick);
            var carrier = CARRIERS.get(entry.getKey());
            var circuit = manager.circuit();
            var resolved = circuit.effectiveResolution(carrier.location());
            if (resolved.controlled())
                inputs.add(
                        new cn.kycraft.lattice.create.content.train.circuit.TrainCircuitSystem
                                .ArbitratedInput(
                                circuit.hasCabAuthority(carrier.location()), resolved));
        }
        // A connected bogey group is one shared actuator: suppress ambiguous traction authority,
        // while preserving safety restrictions across every coupled carriage.
        var combined =
                cn.kycraft.lattice.create.content.train.circuit.TrainCircuitSystem
                        .combineResolutions(inputs);
        return combined.controlled() ? Optional.of(combined) : Optional.empty();
    }

    /** Bogey callbacks can precede the server carrier tick, so they must also sample inputs. */
    private static net.minecraft.world.level.Level controlLevel(PhysicsBogeyGroup group) {
        return group.bogeys.isEmpty() ? null : group.getFirst().getLevel();
    }

    public static synchronized Optional<CabCommand> command(PhysicsBogeyGroup group, long tick) {
        if (LOCAL_MANAGERS.containsKey(group)) {
            var resolved = localResolution(group, tick);
            if (resolved.isEmpty()) return Optional.empty();
            var r = resolved.get();
            return Optional.of(
                    r.mode()
                                    == cn.kycraft.lattice.create.content.train.circuit.TrainCircuitSystem
                                            .TractionMode.NATIVE
                            ? new CabCommand(
                                    CabCommand.Reverser.FORWARD,
                                    r.tractionBlocked() ? 0d : 1d,
                                    r.command().brakeI(),
                                    r.command().brakeD())
                            : r.command());
        }
        var manager = MANAGERS.get(group);
        if (manager != null) manager.prepareControl(controlLevel(group), tick);
        var controls = GROUPS.get(group);
        if (controls == null) return Optional.empty();
        var command =
                manager == null
                        ? controls.command(tick)
                        : (manager.circuit().resolution().controlled()
                                ? Optional.of(manager.circuit().resolution().command())
                                : Optional.<CabCommand>empty());
        var resolved = controls.circuit().resolution();
        if (command.isPresent()
                && resolved.mode()
                        == cn.kycraft.lattice.create.content.train.circuit.TrainCircuitSystem.TractionMode
                                .NATIVE)
            return Optional.of(
                    new CabCommand(
                            CabCommand.Reverser.FORWARD,
                            resolved.tractionBlocked() ? 0d : 1d,
                            resolved.command().brakeI(),
                            resolved.command().brakeD()));
        return command;
    }

    public static float stressMultiplier(CabCommand command) {
        return (float) command.traction();
    }

    public static float groupBrake(CabCommand command) {
        return (float) command.brake();
    }

    /**
     * Simurail multiplies kinetic RPM, facing axis sign and stress sign to get wheel target speed.
     */
    public static float stressSign(
            CabCommand command, float rpm, int facingSign, boolean bogeyReversed) {
        double direction = bogeyReversed ? -command.signedTraction() : command.signedTraction();
        return (float) Math.signum(direction * rpm * facingSign);
    }
}
