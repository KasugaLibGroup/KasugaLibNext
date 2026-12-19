package cn.kycraft.lattice.create.content.train.signal;

import com.simibubi.create.Create;
import com.simibubi.create.content.trains.entity.Train;
import com.simibubi.create.content.trains.graph.*;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import cn.kycraft.lattice.create.CreateModBeans;
import cn.kycraft.lattice.create.content.train.device.TrainDeviceProvider;
import cn.kycraft.lattice.create.content.train.graph.*;
import cn.kycraft.lattice.create.mixins.TrainMixin;
import cn.kycraft.lattice.structure.Pair;
import net.createmod.catnip.data.Couple;
import net.createmod.catnip.data.Iterate;
import net.minecraft.resources.ResourceLocation;

import java.util.*;
import java.util.function.Consumer;
import java.util.function.Predicate;

@Singleton()
@CreateModBeans
public class CustomTrackSegmentPropagator{
    @Inject()
    RailwayManager railwayManager;
    public void propagate(TrackGraph graph, CustomBoundary boundary, boolean direction){
        UUID segmentId = UUID.randomUUID();

        CustomTrackSegment segment = BoundarySegmentRegistry.createSegment(boundary, segmentId);

        ResourceLocation featureName = BoundarySegmentRegistry.getFeatureName(boundary);


        RailwayData data = railwayManager.getData();

        GraphExtraData extraData = data.withGraph(graph);

        TrackGraphSync sync = Create.RAILWAYS.sync;

        data.removeSegment(featureName, boundary.getGroupId(direction));
        boundary.setSegment(direction, segmentId);

        walk(
                graph,
                featureName,
                boundary,
                (EdgePointType<? super CustomBoundary>) boundary.getType(),
                direction,
                (val)->{
                    TrackNode node = val.getFirst();
                    CustomBoundary newBoundary = (CustomBoundary) val.getSecond();
                    UUID currentGroup = newBoundary.getGroupId(newBoundary.isPrimary(node));
                    data.removeSegment(featureName, currentGroup);
                    newBoundary.setSegmentAndUpdate(newBoundary.isPrimary(node), segmentId);
                    sync.pointAdded(graph, newBoundary);
                    return true;
                },
                (val)->{
                    if(val.hasBoundaryFeature(featureName) && val.getBoundaryFeature(featureName) != EdgeExtraData.passiveBoundaryGroup){
                        data.removeSegment(featureName, val.getBoundaryFeature(featureName));
                    }
                    // TrackEdgeLocation location = extraData.findLocationOf(val);
                    val.setBoundaryFeature(featureName, segmentId);
                    return true;
                },
                (immediateBoundary)->{
                    data.removeSegment(featureName, immediateBoundary.getGroupId(!direction));
                    immediateBoundary.setSegmentAndUpdate(!direction, segmentId);
                },
                false
        );
        data.addSegment(featureName, segmentId, segment);
    }

    public void notifyNewNode(TrackGraph graph, TrackNode node){
        for (EdgePointType<? extends CustomBoundary> boundary : BoundarySegmentRegistry.getBoundaries()) {
            List<Couple<TrackNode>> frontier = new ArrayList<>();
            frontier.add(Couple.create(node, (TrackNode) null));
            ResourceLocation featureName = BoundarySegmentRegistry.getFeatureName(boundary);

            RailwayData data = railwayManager.getData();

            GraphExtraData extraData = data.withGraph(graph);

            walk(graph, featureName, frontier, (EdgePointType<? super CustomBoundary>) boundary, (pair)->{
                TrackNode node1 = pair.getFirst();
                CustomBoundary customBoundaryInstance = (CustomBoundary) pair.getSecond();
                customBoundaryInstance.markDirty(customBoundaryInstance.isPrimary(node1));
                return false;
            }, (edge)->{
                if(!edge.hasCustomBoundaryInThisEdge(featureName)){
                    edge.setBoundaryFeature(featureName, EdgeExtraData.passiveBoundaryGroup);
                    return true;
                }
                return false;
            },false);
        }
    }

    public void onRemoved(TrackGraph graph, CustomBoundary customBoundary) {
        ResourceLocation featureName = BoundarySegmentRegistry.getFeatureName(customBoundary);

        RailwayData data = railwayManager.getData();

        GraphExtraData extraData = data.withGraph(graph);

        for(boolean front : Iterate.trueAndFalse){
            // A section bounded on the same edge has no intervening edge data to retire it.
            data.removeSegment(featureName, customBoundary.getGroupId(front));
            if (customBoundary.shouldUpdate(front))
                continue;
            walk(
                    graph,
                    featureName,
                    customBoundary,
                    (EdgePointType<? super CustomBoundary>) customBoundary.getType(),
                    front,
                    boundaryPair->{
                        CustomBoundary boundary = (CustomBoundary) boundaryPair.getSecond();
                        TrackNode node = boundaryPair.getFirst();
                        boundary.markDirty(boundary.isPrimary(node));
                        return false;
                    },edgeData -> {
                        if(!edgeData.hasCustomBoundaryInThisEdge(featureName)){
                            data.removeSegment(featureName, edgeData.getBoundaryFeature(featureName));
                            edgeData.setBoundaryFeature(featureName, EdgeExtraData.passiveBoundaryGroup);
                            return true;
                        }
                        return false;
                    },
                    (immediateBoundary)->{
                        immediateBoundary.markDirty(!front);
                    },
                    false
            );
        }
    }

    public void walk(
            TrackGraph graph,
            ResourceLocation featureName,
            CustomBoundary boundary,
            EdgePointType<? super CustomBoundary> boundaryEdgePointType,
            boolean front,
            Predicate<Pair<TrackNode, ? super CustomBoundary>> boundaryCallback,
            Predicate<EdgeExtraData> nonBoundaryCallback,
            Consumer<CustomBoundary> immedateBoundaryConsumer,
            boolean forCollection
    ) {

        Couple<TrackNodeLocation> edgeLocation = boundary.edgeLocation;
        Couple<TrackNode> startNodes = edgeLocation.map(graph::locateNode);
        Couple<TrackEdge> startEdges = startNodes.mapWithParams((l1, l2) -> graph.getConnectionsFrom(l1)
                .get(l2), startNodes.swap());

        TrackNode node1 = startNodes.get(front);
        TrackNode node2 = startNodes.get(!front);
        TrackEdge startEdge = startEdges.get(front);
        TrackEdge oppositeEdge = startEdges.get(!front);

        if (startEdge == null)
            return;

        if (!forCollection) {
            // Lattice.STACKS.RAILWAY.sync.edgeExtraDataChanged(graph, node1, node2, startEdge, oppositeEdge);
            notifyTrains(featureName, graph, startEdge, oppositeEdge);
        }

        // Check for signal on the same edge

        CustomBoundary immediateBoundary = (CustomBoundary) startEdge.getEdgeData()
                .next(boundaryEdgePointType, boundary.getLocationOn(startEdge));
        if (immediateBoundary != null) {
            immedateBoundaryConsumer.accept(immediateBoundary);
            return;
        }

        // Search for any connected signals
        List<Couple<TrackNode>> frontier = new ArrayList<>();
        frontier.add(Couple.create(node2, node1));
        walk(
                graph,
                featureName,
                frontier,
                boundaryEdgePointType,
                boundaryCallback,
                nonBoundaryCallback,
                forCollection
        );
    }

    private void walk(
            TrackGraph graph,
            ResourceLocation featureName,
            List<Couple<TrackNode>> frontier,
            EdgePointType<? super CustomBoundary> boundaryEdgePointType,
            Predicate<Pair<TrackNode, ? super CustomBoundary>> circuitCallback,
            Predicate<EdgeExtraData> nonBoundaryCallback,
            boolean forCollection
    ) {
        // Adapted from Create (Copyright (c) 2019 simibubi, MIT). See META-INF/licenses/lattice/rail-compat/Create-1.18.txt.
        // https://github.com/Creators-of-Create/Create/blob/mc1.18/dev/src/main/java/com/simibubi/create/content/trains/signal/SignalPropagator.java#L91
        Set<TrackEdge> visited = new HashSet<>();

        GraphExtraData graphExtraData = railwayManager.getData().withGraph(graph);

        while (!frontier.isEmpty()) {
            Couple<TrackNode> couple = frontier.remove(0);
            TrackNode currentNode = couple.getFirst();
            TrackNode prevNode = couple.getSecond();

            EdgeWalk: for (Map.Entry<TrackNode, TrackEdge> entry : graph.getConnectionsFrom(currentNode)
                    .entrySet()) {
                TrackNode nextNode = entry.getKey();
                TrackEdge edge = entry.getValue();

                if (nextNode == prevNode)
                    continue;

                // already checked this edge
                if (!visited.add(edge))
                    continue;

                // chain signal: check if reachable
                if (forCollection && !graph.getConnectionsFrom(prevNode)
                        .get(currentNode)
                        .canTravelTo(edge))
                    continue;

                TrackEdge oppositeEdge = graph.getConnectionsFrom(nextNode)
                        .get(currentNode);
                visited.add(oppositeEdge);

                for (boolean flip : Iterate.falseAndTrue) {
                    TrackEdge currentEdge = flip ? oppositeEdge : edge;
                    EdgeData signalData = currentEdge.getEdgeData();
                    EdgeExtraData extraData = graphExtraData.getOrComputeEdgeData(currentEdge);

                    // no boundary- update group of edge
                    if (!extraData.hasCustomBoundaryInThisEdge(featureName)) {
                        if (nonBoundaryCallback.test(extraData)) {
                            notifyTrains(featureName, graph, currentEdge);
                            // Lattice.STACKS.RAILWAY.sync.edgeExtraDataChanged(graph, currentNode, nextNode, edge, oppositeEdge);
                        }
                        continue;
                    }

                    // other/own boundary found
                    CustomBoundary nextBoundary = (CustomBoundary) signalData.next(boundaryEdgePointType, 0);
                    if (nextBoundary == null)
                        continue;
                    if (circuitCallback.test(Pair.of(currentNode, nextBoundary))) {
                        notifyTrains(featureName, graph, edge, oppositeEdge);
                        // currentEdge.getEdgeData()
                        //        .refreshIntersectingSignalGroups(graph);
                        // @TODO: Notify ourselves sync module to notify edge data changed
                        // Lattice.STACKS.RAILWAY.sync.edgeExtraDataChanged(graph, currentNode, nextNode, edge, oppositeEdge);

                    }
                    continue EdgeWalk;
                }

                frontier.add(Couple.create(nextNode, currentNode));
            }
        }
    }

    public static void notifyTrains(ResourceLocation segmentType, TrackGraph graph, TrackEdge... edges) {
        for (TrackEdge trackEdge : edges) {
            for (Train train : Create.RAILWAYS.trains.values()) {
                if (train.graph != graph)
                    continue;
                train.forEachTravellingPoint(tp -> {
                    if (tp.edge == trackEdge){
                        ((TrainDeviceProvider) train).lattice$getDeviceManager().onSegmentUpdated(segmentType);
                    }
                });
            }
        }
    }
}
