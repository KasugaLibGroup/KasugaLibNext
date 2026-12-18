package lib.kasuga.create.mixins;

import com.llamalad7.mixinextras.injector.wrapoperation.*;
import com.llamalad7.mixinextras.sugar.Local;
import com.simibubi.create.content.trains.entity.TravellingPoint;
import com.simibubi.create.content.trains.graph.TrackEdge;
import com.simibubi.create.content.trains.graph.TrackGraph;
import com.simibubi.create.content.trains.graph.TrackNode;

import lib.kasuga.create.content.train.device.AxleJunction;
import lib.kasuga.create.content.train.device.AxlePassageSensor;
import lib.kasuga.create.content.train.device.AxleTravel;
import lib.kasuga.create.content.train.device.TrainDeviceManager;

import net.createmod.catnip.data.Pair;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;
import java.util.Map;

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

    // Both travel loops use this test, even when the branch selector would be skipped.
    @WrapOperation(
            method =
                    "travel(Lcom/simibubi/create/content/trains/graph/TrackGraph;DLcom/simibubi/create/content/trains/entity/TravellingPoint$ITrackSelector;Lcom/simibubi/create/content/trains/entity/TravellingPoint$IEdgePointListener;Lcom/simibubi/create/content/trains/entity/TravellingPoint$ITurnListener;Lcom/simibubi/create/content/trains/entity/TravellingPoint$IPortalListener;)D",
            at = @At(value = "INVOKE", target = "Ljava/util/List;isEmpty()Z"),
            require = 2)
    private boolean kasuga$beforeCrossing(
            List<Map.Entry<TrackNode, TrackEdge>> options,
            Operation<Boolean> original,
            @Local(argsOnly = true) TrackGraph graph,
            @Local(argsOnly = true, ordinal = 0) double distance,
            @Local(argsOnly = true) TravellingPoint.ITrackSelector route) {
        boolean empty = original.call(options);
        if (kasuga$owner == null || empty) return empty;
        boolean forward = distance > 0;
        var at = (forward ? edge.node2 : edge.node1).getLocation();
        var handler = AxleJunction.Index.get(graph, at);
        if (handler == null) return false;
        var chosen =
                handler.select(
                        graph,
                        (forward ? edge.node1 : edge.node2).getLocation(),
                        kasuga$owner,
                        kasuga$reference);
        if (chosen == null) return true;
        // Let Create consume its path entry only if the route is available.
        var train = kasuga$owner.getTrain();
        var reference = kasuga$reference;
        boolean head =
                reference != null
                        && (forward ? reference.forwardReference() : reference.reverseReference());
        if (head && options.size() > 1 && train.navigation.destination != null) {
            var snapshot = Pair.of(forward, List.copyOf(options));
            var desired = train.navigation.controlSignalScout().apply(graph, snapshot);
            kasuga$owner.notifyAxlePassage(
                    (owner, ignored) -> {
                        if (desired.getKey().getLocation().equals(chosen))
                            route.apply(graph, snapshot);
                        else train.navigation.cancelNavigation();
                    },
                    forward);
        }
        options.removeIf(e -> !e.getKey().getLocation().equals(chosen));
        return options.isEmpty();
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
