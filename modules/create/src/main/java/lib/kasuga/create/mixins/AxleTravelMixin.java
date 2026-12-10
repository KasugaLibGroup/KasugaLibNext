package lib.kasuga.create.mixins;

import com.simibubi.create.content.trains.entity.TravellingPoint;
import com.simibubi.create.content.trains.graph.TrackEdge;
import com.simibubi.create.content.trains.graph.TrackGraph;

import lib.kasuga.create.content.train.device.AxlePassageSensor;
import lib.kasuga.create.content.train.device.AxleTravel;
import lib.kasuga.create.content.train.device.TrainDeviceManager;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = TravellingPoint.class, remap = false)
public abstract class AxleTravelMixin implements AxleTravel {
    @Shadow public TrackEdge edge;
    @Shadow public double position;
    @Unique private TrainDeviceManager kasuga$owner;
    @Unique private lib.kasuga.create.content.train.device.AxleReference kasuga$reference;

    @Override
    public lib.kasuga.create.content.train.device.AxleReference kasuga$setReference(
            lib.kasuga.create.content.train.device.AxleReference reference) {
        var old = kasuga$reference;
        kasuga$reference = reference;
        return old;
    }

    @Override
    public TrainDeviceManager kasuga$setAxleOwner(TrainDeviceManager owner) {
        var previous = kasuga$owner;
        kasuga$owner = owner;
        return previous;
    }

    @Inject(method = "edgeTraversedFrom", at = @At("RETURN"))
    private void kasuga$crossings(
            TrackGraph graph,
            boolean forward,
            TravellingPoint.IEdgePointListener points,
            TravellingPoint.ITurnListener turns,
            double start,
            double travelled,
            CallbackInfoReturnable<Double> result) {
        if (kasuga$owner == null) return;
        double end = result.getReturnValue() == null ? position : result.getReturnValue();
        double length = edge.getLength();
        if (length == 0) return;
        end = Math.clamp(end, 0, length);
        for (var point : edge.getEdgeData().getPoints()) {
            if (!(point instanceof AxlePassageSensor sensor)) continue;
            double cut = point.getLocationOn(edge);
            boolean primaryAtEnd = point.isPrimary(edge.node2);
            // At a node only the selected edge holds this sensor. Treat its endpoint as outside
            // that edge, so entering and leaving it each report exactly one transition.
            boolean includeCutOnRight = cut == length || (cut != 0 && primaryAtEnd);
            boolean before = includeCutOnRight ? start >= cut : start > cut;
            boolean after = includeCutOnRight ? end >= cut : end > cut;
            if (before != after) {
                var reference = kasuga$reference;
                kasuga$owner.notifyAxlePassage(
                        (owner, towards) -> sensor.onAxlePassage(owner, towards, reference),
                        after == primaryAtEnd);
            }
        }
    }
}
