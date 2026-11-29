package lib.kasuga.create.content.train.drive;

import com.simibubi.create.content.trains.entity.Train;
import lib.kasuga.create.compat.createconsist.TrainAssemblies;
import lib.kasuga.create.compat.drive.LoconauticsDriveAdapter;
import lib.kasuga.create.content.train.device.TrainDeviceManager;
import net.neoforged.fml.ModList;

import java.util.OptionalDouble;

public final class CreateDriveAdapter {
    private CreateDriveAdapter() {}

    public static boolean isLoconauticsShadow(Train train) {
        return ModList.get().isLoaded("loconautics") && LoconauticsDriveAdapter.isShadow(train);
    }

    public static OptionalDouble step(TrainDeviceManager manager, long gameTick, double speedAtTickStart) {
        TrainDynamicsSystem dynamics = manager.getSystem(TrainDynamicsSystem.TYPE);
        if (dynamics == null) return OptionalDouble.empty();
        var command = manager.drivingControl().command(gameTick);
        if (command.isEmpty()) return OptionalDouble.empty();
        Train train = manager.getTrain();
        if (train.derailed || isLoconauticsShadow(train)) {
            return OptionalDouble.empty();
        }
        return dynamics.step(gameTick, TrainAssemblies.carriageIds(train), command.get(), speedAtTickStart);
    }
}
