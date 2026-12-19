package cn.kycraft.lattice.create.content.train.drive;

import com.simibubi.create.content.trains.entity.Train;

import cn.kycraft.lattice.create.compat.createconsist.TrainAssemblies;
import cn.kycraft.lattice.create.compat.drive.LoconauticsDriveAdapter;
import cn.kycraft.lattice.create.content.train.device.TrainDeviceManager;

import net.neoforged.fml.ModList;

import java.util.OptionalDouble;

public final class CreateDriveAdapter {
    private CreateDriveAdapter() {}

    public static boolean isLoconauticsShadow(Train train) {
        return ModList.get().isLoaded("loconautics") && LoconauticsDriveAdapter.isShadow(train);
    }

    public static OptionalDouble step(
            TrainDeviceManager manager, long gameTick, double speedAtTickStart) {
        manager.prepareControl(null, gameTick);
        var circuit = manager.circuit();
        var resolved = circuit.resolution();
        if (!resolved.controlled()
                || resolved.mode()
                        != cn.kycraft.lattice.create.content.train.circuit.TrainCircuitSystem.TractionMode
                                .LATTICE) return OptionalDouble.empty();
        TrainDynamicsSystem dynamics;
        try {
            dynamics = manager.getOrCreateSystem(TrainDynamicsSystem.TYPE);
        } catch (IllegalStateException unreadable) {
            return OptionalDouble.empty();
        }
        if (dynamics == null) return OptionalDouble.empty();
        var command = resolved.command();
        Train train = manager.getTrain();
        if (train.derailed || isLoconauticsShadow(train)) {
            return OptionalDouble.empty();
        }
        return dynamics.stepWithBasicVehicle(
                gameTick,
                TrainAssemblies.carriageIds(train),
                command,
                circuit::carriageBrake,
                speedAtTickStart);
    }

    /**
     * Native propulsion remains the host's work. Only the resolved interlocks constrain its result.
     */
    public static double constrainNative(
            double nativeSpeed,
            double previousSpeed,
            double nativeBrakeStep,
            cn.kycraft.lattice.create.content.train.circuit.TrainCircuitSystem.Resolution control) {
        if (!control.controlled()) return nativeSpeed;
        double permitted = nativeSpeed;
        if (control.tractionBlocked()) {
            permitted =
                    previousSpeed >= 0
                            ? Math.clamp(permitted, 0, previousSpeed)
                            : Math.clamp(permitted, previousSpeed, 0);
        }
        return Math.copySign(
                Math.max(
                        0,
                        Math.abs(permitted)
                                - Math.max(0, nativeBrakeStep) * control.command().brake()),
                permitted);
    }
}
