package cn.kycraft.lattice.create.compat.drive;

import com.lycoris.loconautics.trainphysics.SableTrain;
import com.lycoris.loconautics.trainphysics.state.CreateTrainShadow;
import com.simibubi.create.content.trains.entity.Train;

import cn.kycraft.lattice.create.content.train.circuit.TrainCircuitSystem;
import cn.kycraft.lattice.create.content.train.device.TrainDeviceManager;
import cn.kycraft.lattice.create.content.train.drive.CabCommand;
import cn.kycraft.lattice.create.content.train.drive.TrainDrivingControl;

import java.util.Map;
import java.util.Optional;
import java.util.WeakHashMap;

/** The Create mirror identifies the consist; its speed is never driven by this adapter. */
public final class LoconauticsDriveAdapter {
    private record NativeInput(double target, boolean braked, double brakeScale) {}

    private static final Map<SableTrain, NativeInput> nativeInputs = new WeakHashMap<>();

    private LoconauticsDriveAdapter() {}

    public static void applyLiveInput(SableTrain cart) {
        var cab = selected(cart);
        if (cab.isEmpty()) {
            nativeInputs.remove(cart);
            return;
        }
        nativeInputs.put(
                cart, new NativeInput(cart.targetSpeed(), cart.isBraked(), cart.brakeScale()));
        if (nativeBrakeActive(cart)) applyNativeConstraints(cart, cab.get().command());
        else if (cab.get().mode() == TrainCircuitSystem.TractionMode.NATIVE)
            applyNativeConstraints(cart, cab.get().command());
        else apply(cart, cab.get().command(), cab.get().reversed());
    }

    /** Restore the input Loconautics would have carried into the ghost before the TDS override. */
    public static boolean restoreNativeInput(SableTrain cart) {
        var input = nativeInputs.remove(cart);
        if (input == null) return false;
        cart.setTargetSpeed(input.target());
        cart.setBraked(input.braked());
        cart.setBrakeScale(input.brakeScale());
        return true;
    }

    public static boolean isShadow(Train train) {
        return CreateTrainShadow.isShadow(train);
    }

    private static Optional<cn.kycraft.lattice.create.content.train.device.TrainDeviceLocation>
            carriageLocation(SableTrain cart) {
        Train shadow = CreateTrainShadow.of(cart.id());
        if (shadow == null
                || cart.isDerailed()
                || (cart.isGhost() && cart.isPhysics())
                || cart.car() == null) return Optional.empty();
        var members = CreateTrainShadow.membersOf(shadow);
        for (int i = 0; i < members.size() && i < shadow.carriages.size(); i++)
            if (members.get(i).cart().equals(cart.id())) {
                var identity =
                        ((cn.kycraft.lattice.create.compat.createconsist.CarriageIdentity)
                                        shadow.carriages.get(i))
                                .lattice$carriageId();
                if (identity == null) return Optional.empty();
                return Optional.of(
                        new cn.kycraft.lattice.create.content.train.device.TrainDeviceLocation(
                                shadow.id, i, identity, net.minecraft.core.BlockPos.ZERO));
            }
        return Optional.empty();
    }

    public static Optional<TrainDrivingControl> controls(SableTrain cart) {
        return carriageLocation(cart)
                .map(
                        location ->
                                TrainDeviceManager.getManager(CreateTrainShadow.of(cart.id()))
                                        .drivingControl()
                                        .at(location));
    }

    public record SelectedCab(
            CabCommand command, boolean reversed, TrainCircuitSystem.TractionMode mode) {}

    public static Optional<SelectedCab> selected(SableTrain cart) {
        Train shadow = CreateTrainShadow.of(cart.id());
        if (shadow == null) return Optional.empty();
        var manager = TrainDeviceManager.getManager(shadow);
        // Acquisition remains live when derailment disables the driving controls.
        manager.prepareControl(cart.level(), cart.level().getGameTime());
        var location = carriageLocation(cart);
        if (location.isEmpty()) return Optional.empty();
        var resolved =
                cart.isGhost()
                        ? manager.circuit().resolution()
                        : manager.circuit().effectiveResolution(location.get());
        if (!resolved.controlled()) return Optional.empty();
        CabCommand command = resolved.command();
        // A native-mode surrogate scales effort only; native target/direction stays untouched.
        if (resolved.mode() == TrainCircuitSystem.TractionMode.NATIVE)
            command =
                    new CabCommand(
                            CabCommand.Reverser.FORWARD,
                            resolved.tractionBlocked() ? 0d : 1d,
                            command.brakeI(),
                            command.brakeD());
        CabCommand selected = command;
        return reversed(cart).map(reversed -> new SelectedCab(selected, reversed, resolved.mode()));
    }

    public static boolean overridesDriver(SableTrain cart) {
        return selected(cart)
                .filter(c -> c.mode() == TrainCircuitSystem.TractionMode.LATTICE)
                .isPresent();
    }

    public static void applyNativeConstraints(SableTrain cart, CabCommand command) {
        if (command.brake() > 0) {
            cart.setTargetSpeed(0);
            cart.setBrakeScale(Math.max(cart.brakeScale(), command.brake()));
            cart.setBraked(true);
        } else if (command.traction() == 0) {
            double speed = cart.speed();
            cart.setTargetSpeed(
                    speed >= 0
                            ? Math.clamp(cart.targetSpeed(), 0, speed)
                            : Math.clamp(cart.targetSpeed(), speed, 0));
        }
    }

    public static Optional<CabCommand> command(SableTrain cart) {
        return selected(cart).map(SelectedCab::command);
    }

    public static double effortLimit(double available, CabCommand command) {
        return available * command.traction();
    }

    /**
     * Use the powered drivetrain's available speed envelope; the notch scales effort separately.
     */
    public static double target(
            CabCommand command, double speed, double nativeLimit, boolean reversed) {
        if (command.brake() > 0) return 0;
        if (command.traction() == 0) return speed;
        double demand = reversed ? -command.signedTraction() : command.signedTraction();
        return Math.copySign(Math.abs(nativeLimit), demand);
    }

    public static boolean nativeBrakeActive(SableTrain cart) {
        return cart.brakeHold() || cart.brakeHard() || cart.servoBrake() || cart.scheduleHold();
    }

    public static boolean scheduleRequiresBraking(SableTrain cart, double speed) {
        var input = nativeInputs.get(cart);
        return cart.isScheduleDriven()
                && input != null
                && speed != 0
                && input.target() * Math.signum(speed) < Math.abs(speed);
    }

    public static double withinScheduleTarget(double demand, double target) {
        return Math.clamp(demand, Math.min(0, target), Math.max(0, target));
    }

    /** Apply the demand immediately before Loconautics calculates logical or rigid-body effort. */
    public static void apply(SableTrain cart, CabCommand command, boolean reversed) {
        if (cart.isDerailed()) return;
        if (nativeBrakeActive(cart)) {
            applyNativeConstraints(cart, command);
            return;
        }
        double target = target(command, cart.speed(), cart.targetSpeed(), reversed);
        if (cart.isScheduleDriven()) {
            target = withinScheduleTarget(target, cart.targetSpeed());
        }
        cart.setTargetSpeed(cart.isPowered() || command.traction() == 0 ? target : 0);
        cart.setBrakeScale(command.brake());
        cart.setBraked(command.brake() > 0);
    }

    public static double brakingLimit(double available, CabCommand command) {
        // Loconautics also uses its braking branch for a reversal under power.
        return available * Math.max(command.brake(), command.traction());
    }

    private static Optional<Boolean> reversed(SableTrain cart) {
        var shadow = CreateTrainShadow.of(cart.id());
        if (shadow == null || cart.car() == null) return Optional.empty();
        var bogeys = cart.car().bogeys();
        if (bogeys.size() < 2
                && cart.car().carriage() == null
                && (bogeys.isEmpty() || bogeys.getFirst().rail() == null)) return Optional.empty();
        for (var member : CreateTrainShadow.membersOf(shadow)) {
            if (member.cart().equals(cart.id())) {
                return Optional.of(CreateTrainShadow.senseOf(cart, member.reversed()) < 0);
            }
        }
        return Optional.empty();
    }
}
