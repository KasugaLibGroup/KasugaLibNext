package lib.kasuga.create.compat.drive;

import com.lycoris.loconautics.trainphysics.SableTrain;
import com.lycoris.loconautics.trainphysics.state.CreateTrainShadow;
import com.simibubi.create.content.trains.entity.Train;
import lib.kasuga.create.content.train.device.TrainDeviceManager;
import lib.kasuga.create.content.train.drive.CabCommand;
import lib.kasuga.create.content.train.drive.TrainDrivingControl;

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
        if (cab.isEmpty() || nativeBrakeActive(cart)) {
            nativeInputs.remove(cart);
            return;
        }
        nativeInputs.put(cart, new NativeInput(cart.targetSpeed(), cart.isBraked(), cart.brakeScale()));
        apply(cart, cab.get().command(), cab.get().reversed());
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

    public static Optional<TrainDrivingControl> controls(SableTrain cart) {
        Train shadow = CreateTrainShadow.of(cart.id());
        if (shadow == null || cart.isDerailed() || (cart.isGhost() && cart.isPhysics()) || cart.car() == null) return Optional.empty();
        return Optional.of(TrainDeviceManager.getManager(shadow).drivingControl());
    }

    public record SelectedCab(CabCommand command, boolean reversed) {}

    public static Optional<SelectedCab> selected(SableTrain cart) {
        return controls(cart).flatMap(control -> control.command(cart.level().getGameTime()))
                .flatMap(command -> reversed(cart).map(reversed -> new SelectedCab(command, reversed)));
    }

    public static Optional<CabCommand> command(SableTrain cart) {
        return selected(cart).map(SelectedCab::command);
    }

    public static double effortLimit(double available, CabCommand command) {
        return available * command.traction();
    }

    /** Use the powered drivetrain's available speed envelope; the notch scales effort separately. */
    public static double target(CabCommand command, double speed, double nativeLimit, boolean reversed) {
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
        return cart.isScheduleDriven() && input != null && speed != 0
                && input.target() * Math.signum(speed) < Math.abs(speed);
    }

    public static double withinScheduleTarget(double demand, double target) {
        return Math.clamp(demand, Math.min(0, target), Math.max(0, target));
    }

    /** Apply the demand immediately before Loconautics calculates logical or rigid-body effort. */
    public static void apply(SableTrain cart, CabCommand command, boolean reversed) {
        if (nativeBrakeActive(cart) || cart.isDerailed()) return;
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
        if (bogeys.size() < 2 && cart.car().carriage() == null
                && (bogeys.isEmpty() || bogeys.getFirst().rail() == null)) return Optional.empty();
        for (var member : CreateTrainShadow.membersOf(shadow)) {
            if (member.cart().equals(cart.id())) {
                return Optional.of(CreateTrainShadow.senseOf(cart, member.reversed()) < 0);
            }
        }
        return Optional.empty();
    }
}
