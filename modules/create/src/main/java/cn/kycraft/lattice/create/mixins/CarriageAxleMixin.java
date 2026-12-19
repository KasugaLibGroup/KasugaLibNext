package cn.kycraft.lattice.create.mixins;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.simibubi.create.content.trains.entity.Carriage;
import com.simibubi.create.content.trains.entity.Train;
import com.simibubi.create.content.trains.entity.TravellingPoint;
import com.simibubi.create.content.trains.graph.TrackGraph;

import cn.kycraft.lattice.create.content.train.device.AxleTravel;
import cn.kycraft.lattice.create.content.train.device.TrainDeviceManager;
import cn.kycraft.lattice.create.content.train.drive.CreateDriveAdapter;

import net.minecraft.world.level.Level;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(value = Carriage.class, remap = false)
public abstract class CarriageAxleMixin {
    @Shadow public Train train;

    @WrapOperation(
            method = "travel",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lcom/simibubi/create/content/trains/entity/TravellingPoint;travel(Lcom/simibubi/create/content/trains/graph/TrackGraph;DLcom/simibubi/create/content/trains/entity/TravellingPoint$ITrackSelector;Lcom/simibubi/create/content/trains/entity/TravellingPoint$IEdgePointListener;Lcom/simibubi/create/content/trains/entity/TravellingPoint$ITurnListener;Lcom/simibubi/create/content/trains/entity/TravellingPoint$IPortalListener;)D"))
    private double lattice$moveWheel(
            TravellingPoint wheel,
            TrackGraph graph,
            double distance,
            TravellingPoint.ITrackSelector route,
            TravellingPoint.IEdgePointListener points,
            TravellingPoint.ITurnListener turns,
            TravellingPoint.IPortalListener portals,
            Operation<Double> move,
            @Local(argsOnly = true) Level level) {
        var owner =
                level.isClientSide || train == null || train.derailed
                        ? null
                        : TrainDeviceManager.getManager(train);
        if (owner != null
                && !owner.isCollectingAxles()
                && CreateDriveAdapter.isLoconauticsShadow(train)) owner = null;
        var axle = (AxleTravel) wheel;
        var previous = axle.lattice$setAxleOwner(owner);
        var carriage = (Carriage) (Object) this;
        var identity =
                ((cn.kycraft.lattice.create.compat.createconsist.CarriageIdentity) carriage)
                        .lattice$carriageId();
        var front = carriage.bogeys.getFirst();
        var rear = carriage.bogeys.getSecond() == null ? front : carriage.bogeys.getSecond();
        // The declared game reference is the first bogie's leading rail cursor in initialized
        // direction.
        var oldReference =
                axle.lattice$setReference(
                        identity == null
                                ? null
                                : new cn.kycraft.lattice.create.content.train.device.AxleReference(
                                        identity,
                                        front != null && carriage == train.carriages.getFirst() && wheel == front.leading(),
                                        rear != null && carriage == train.carriages.getLast() && wheel == rear.trailing(),
                                        distance < 0 ? -1 : 1,
                                        level.getGameTime()));
        try {
            return move.call(wheel, graph, distance, route, points, turns, portals);
        } finally {
            axle.lattice$setReference(oldReference);
            axle.lattice$setAxleOwner(previous);
        }
    }
}
