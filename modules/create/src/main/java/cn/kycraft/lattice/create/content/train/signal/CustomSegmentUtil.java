package cn.kycraft.lattice.create.content.train.signal;

import com.simibubi.create.content.trains.graph.EdgeData;
import com.simibubi.create.content.trains.graph.EdgePointType;
import com.simibubi.create.content.trains.graph.TrackEdge;
import com.simibubi.create.content.trains.graph.TrackGraph;
import com.simibubi.create.content.trains.signal.TrackEdgePoint;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import cn.kycraft.lattice.create.CreateModBeans;
import cn.kycraft.lattice.create.content.train.graph.EdgeExtraData;
import cn.kycraft.lattice.create.content.train.graph.GraphExtraData;
import cn.kycraft.lattice.create.content.train.graph.RailwayData;
import cn.kycraft.lattice.create.content.train.graph.RailwayManager;
import net.minecraft.resources.ResourceLocation;

import java.util.UUID;

@Singleton()
@CreateModBeans
public class CustomSegmentUtil {
    @Inject() private RailwayManager railwayManager;
    public UUID getSegmentIdAt(
            TrackGraph graph,
            TrackEdge edge,
            EdgeData edgeData,
            EdgeExtraData extraData,
            EdgePointType<? extends CustomBoundary> boundaryType,
            ResourceLocation featureName,
            double position
    ){
        if(!extraData.hasCustomBoundaryInThisEdge(featureName)){
            return getEffectiveCircuit(graph,extraData,featureName);
        }
        CustomBoundary previous = null;
        for (TrackEdgePoint point : edgeData.getPoints()) {
            if (point.getType() != boundaryType || !(point instanceof CustomBoundary boundary))
                continue;
            double offset = boundary.getLocationOn(edge) - position;
            // Use the boundary's own orientation for a contact exactly on the joint.
            if (Math.abs(offset) <= 1e-9)
                return boundary.getGroupId(true);
            if (offset > 0)
                return boundary.getGroupId(boundary.isPrimary(edge.node1));
            previous = boundary;
        }
        return previous == null ? null : previous.getGroupId(previous.isPrimary(edge.node2));
    }

    public CustomTrackSegment getSegment(
            TrackGraph graph,
            TrackEdge edge,
            EdgePointType<? extends CustomBoundary> boundaryType,
            double position
    ){
        RailwayData railwayData = railwayManager.getData();
        GraphExtraData extraData = railwayData.withGraph(graph);

        ResourceLocation featureName = BoundarySegmentRegistry.getFeatureName(boundaryType);
        UUID segmentId = getSegmentIdAt(
                graph,
                edge,
                edge.getEdgeData(),
                extraData.getOrComputeEdgeData(edge),
                boundaryType,
                featureName,
                position
        );

        return railwayData.getSegment(featureName, segmentId);
    }

    public static UUID getEffectiveCircuit(TrackGraph graph, EdgeExtraData extraData, ResourceLocation featureName){
        UUID group = extraData.getBoundaryFeature(featureName);
        return EdgeExtraData.passiveBoundaryGroup.equals(group) ? null : group;
    }
}
