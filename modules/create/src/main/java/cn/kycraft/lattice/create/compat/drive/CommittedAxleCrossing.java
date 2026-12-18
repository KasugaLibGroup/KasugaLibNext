package cn.kycraft.lattice.create.compat.drive;

import com.simibubi.create.content.trains.entity.TravellingPoint;
import com.simibubi.create.content.trains.graph.TrackEdge;
import com.simibubi.create.content.trains.graph.TrackGraph;

import cn.kycraft.lattice.create.content.train.device.*;

/** Tracks only committed native axle positions. Probe cursors never enter this adapter. */
public final class CommittedAxleCrossing {
    private TrackGraph graph;
    private TrackEdge edge;
    private double position;
    private long tick = Long.MIN_VALUE;

    public record Snapshot(TrackGraph graph, TrackEdge edge, double position) {
        public static Snapshot of(TrackGraph graph, TravellingPoint point) {
            return new Snapshot(
                    graph,
                    point == null ? null : point.edge,
                    point == null ? Double.NaN : point.position);
        }
    }

    public void reset() {
        graph = null;
        edge = null;
        tick = Long.MIN_VALUE;
    }

    public void accept(
            Snapshot snapshot,
            TrainDeviceManager owner,
            AxleReference reference,
            double maximumTravel) {
        var graph = snapshot.graph();
        var next = snapshot.edge();
        double at = snapshot.position();
        if (graph == null || next == null || !Double.isFinite(at) || reference == null) {
            reset();
            return;
        }
        if (tick != Long.MIN_VALUE && (reference.tick() < tick || reference.tick() > tick + 1))
            reset();
        if (this.graph == graph && edge != null) {
            if (edge == next) {
                if (Math.abs(at - position) <= maximumTravel)
                    cross(edge, position, at, owner, reference);
            } else if (edge.node1 == next.node2 && edge.node2 == next.node1) {
                if (Math.abs(edge.getLength() - at - position) <= maximumTravel)
                    cross(edge, position, edge.getLength() - at, owner, reference);
            } else {
                // Only a shared node proves continuity. Do not guess a route across a graph gap.
                var common =
                        edge.node1 == next.node1 || edge.node1 == next.node2
                                ? edge.node1
                                : edge.node2 == next.node1 || edge.node2 == next.node2
                                        ? edge.node2
                                        : null;
                if (common != null
                        && Math.abs(position - (common == edge.node1 ? 0 : edge.getLength()))
                                        + Math.abs(
                                                at - (common == next.node1 ? 0 : next.getLength()))
                                <= maximumTravel) {
                    cross(
                            edge,
                            position,
                            common == edge.node1 ? 0 : edge.getLength(),
                            owner,
                            reference);
                    cross(next, common == next.node1 ? 0 : next.getLength(), at, owner, reference);
                }
            }
        }
        this.graph = graph;
        edge = next;
        position = at;
        tick = reference.tick();
    }

    private static void cross(
            TrackEdge edge,
            double from,
            double to,
            TrainDeviceManager owner,
            AxleReference reference) {
        if (from == to || owner == null || reference == null) return;
        for (var point : edge.getEdgeData().getPoints()) {
            if (!(point instanceof AxlePassageSensor sensor)) continue;
            double cut = point.getLocationOn(edge);
            boolean primary = point.isPrimary(edge.node2);
            boolean inclusive = cut == edge.getLength() || (cut != 0 && primary);
            boolean before = inclusive ? from >= cut : from > cut;
            boolean after = inclusive ? to >= cut : to > cut;
            if (before != after)
                owner.notifyAxlePassage(
                        (manager, towards) -> sensor.onAxlePassage(manager, towards, reference),
                        after == primary);
        }
    }
}
