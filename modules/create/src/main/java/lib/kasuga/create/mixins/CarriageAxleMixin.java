package lib.kasuga.create.mixins;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.simibubi.create.content.trains.entity.Carriage;
import com.simibubi.create.content.trains.entity.Train;
import com.simibubi.create.content.trains.entity.TravellingPoint;
import com.simibubi.create.content.trains.graph.TrackGraph;
import lib.kasuga.create.content.train.device.AxleTravel;
import lib.kasuga.create.content.train.device.TrainDeviceManager;
import lib.kasuga.create.content.train.drive.CreateDriveAdapter;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(value = Carriage.class, remap = false)
public abstract class CarriageAxleMixin {
    @Shadow public Train train;

    @WrapOperation(method = "travel", at = @At(value = "INVOKE", target =
            "Lcom/simibubi/create/content/trains/entity/TravellingPoint;travel(Lcom/simibubi/create/content/trains/graph/TrackGraph;DLcom/simibubi/create/content/trains/entity/TravellingPoint$ITrackSelector;Lcom/simibubi/create/content/trains/entity/TravellingPoint$IEdgePointListener;Lcom/simibubi/create/content/trains/entity/TravellingPoint$ITurnListener;Lcom/simibubi/create/content/trains/entity/TravellingPoint$IPortalListener;)D"))
    private double kasuga$moveWheel(TravellingPoint wheel, TrackGraph graph, double distance,
                                    TravellingPoint.ITrackSelector route, TravellingPoint.IEdgePointListener points,
                                    TravellingPoint.ITurnListener turns, TravellingPoint.IPortalListener portals,
                                    Operation<Double> move, @Local(argsOnly = true) Level level) {
        var owner = level.isClientSide || train == null || train.derailed ? null : TrainDeviceManager.getManager(train);
        if (owner != null && !owner.isCollectingAxles() && CreateDriveAdapter.isLoconauticsShadow(train)) owner = null;
        var axle = (AxleTravel) wheel;
        var previous = axle.kasuga$setAxleOwner(owner);
        try {
            return move.call(wheel, graph, distance, route, points, turns, portals);
        } finally {
            axle.kasuga$setAxleOwner(previous);
        }
    }
}
