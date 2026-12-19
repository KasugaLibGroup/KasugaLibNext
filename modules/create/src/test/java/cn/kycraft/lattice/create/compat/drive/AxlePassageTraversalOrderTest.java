package cn.kycraft.lattice.create.compat.drive;

import static org.junit.jupiter.api.Assertions.*;

import com.simibubi.create.content.trains.entity.TravellingPoint;
import com.simibubi.create.content.trains.graph.EdgePointType;
import com.simibubi.create.content.trains.graph.TrackEdge;
import com.simibubi.create.content.trains.graph.TrackGraph;
import com.simibubi.create.content.trains.graph.TrackNode;
import com.simibubi.create.content.trains.graph.TrackNodeLocation;
import com.simibubi.create.content.trains.signal.TrackEdgePoint;
import com.simibubi.create.content.trains.track.TrackMaterial;

import cn.kycraft.lattice.create.content.train.device.AxlePassageSensor;
import cn.kycraft.lattice.create.content.train.device.AxleReference;
import cn.kycraft.lattice.create.content.train.device.AxleTravel;
import cn.kycraft.lattice.create.content.train.device.TrainDeviceManager;

import net.createmod.catnip.data.Couple;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.Vec3;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

class AxlePassageTraversalOrderTest {
    private static final class RecordingSensor extends TrackEdgePoint implements AxlePassageSensor {
        private final int label;
        private final List<Integer> events;

        RecordingSensor(int label, List<Integer> events) {
            this.label = label;
            this.events = events;
        }

        @Override
        public void onAxlePassage(TrainDeviceManager train, boolean towardsPrimary) {
            events.add(label);
        }

        @Override
        public boolean canMerge() {
            return false;
        }

        @Override
        public void invalidate(LevelAccessor level) {}

        @Override
        public void blockEntityAdded(BlockEntity blockEntity, boolean front) {}

        @Override
        public void blockEntityRemoved(BlockPos blockPos, boolean front) {}
    }

    private record Fixture(TrackGraph graph, TrackNode n1, TrackNode n2, TrackEdge forward, TrackEdge reverse) {}

    private static Fixture graphWithSensorsAt3And5(List<Integer> events) {
        TrackGraph graph = new TrackGraph();
        TrackNodeLocation loc1 = new TrackNodeLocation(new Vec3(0, 0, 0));
        loc1.dimension = Level.OVERWORLD;
        TrackNodeLocation loc2 = new TrackNodeLocation(new Vec3(10, 0, 0));
        loc2.dimension = Level.OVERWORLD;
        graph.loadNode(loc1, 1, new Vec3(0, 1, 0));
        graph.loadNode(loc2, 2, new Vec3(0, 1, 0));
        TrackNode n1 = graph.locateNode(loc1);
        TrackNode n2 = graph.locateNode(loc2);
        graph.putConnection(n1, n2, new TrackEdge(n1, n2, null, TrackMaterial.ANDESITE));
        graph.putConnection(n2, n1, new TrackEdge(n2, n1, null, TrackMaterial.ANDESITE));
        TrackEdge forward = graph.getConnectionsFrom(n1).get(n2);
        TrackEdge reverse = graph.getConnectionsFrom(n2).get(n1);

        for (int pos : new int[] {3, 5}) {
            RecordingSensor sensor = new RecordingSensor(pos, events);
            sensor.setId(UUID.randomUUID());
            sensor.setType(EdgePointType.SIGNAL);
            sensor.setLocation(Couple.create(loc1, loc2), pos);
            forward.getEdgeData().addPoint(graph, sensor);
            reverse.getEdgeData().addPoint(graph, sensor);
        }
        return new Fixture(graph, n1, n2, forward, reverse);
    }

    @Test
    void travellingPointMixinEmitsSensorsInTraversalOrderInBothDirections() {
        List<Integer> events = new ArrayList<>();
        Fixture f = graphWithSensorsAt3And5(events);
        TrainDeviceManager manager = new TrainDeviceManager(null);
        AxleReference ref = new AxleReference(UUID.randomUUID(), true, true, 1, 1L);

        TravellingPoint point = new TravellingPoint(f.n1, f.n2, f.forward, 1.0, false);
        ((AxleTravel) point).lattice$setAxleOwner(manager);
        ((AxleTravel) point).lattice$setReference(ref);

        // Forward 1 -> 7 crosses 3 then 5.
        point.travel(f.graph, 6.0, point.random());
        assertEquals(7.0, point.position, 1e-9);
        assertEquals(List.of(3, 5), events);

        // Reverse 7 -> 1 crosses 5 then 3.
        events.clear();
        point.travel(f.graph, -6.0, point.random());
        assertEquals(1.0, point.position, 1e-9);
        assertEquals(List.of(5, 3), events);
    }

    @Test
    void committedAxleCrossingEmitsSensorsInTraversalOrderInBothDirectionsAndSecondaryEdge() {
        List<Integer> events = new ArrayList<>();
        Fixture f = graphWithSensorsAt3And5(events);
        TrainDeviceManager manager = new TrainDeviceManager(null);

        CommittedAxleCrossing tracker = new CommittedAxleCrossing();
        tracker.accept(
                new CommittedAxleCrossing.Snapshot(f.graph, f.forward, 1.0),
                manager,
                new AxleReference(UUID.randomUUID(), true, true, 1, 1L),
                10.0);
        tracker.accept(
                new CommittedAxleCrossing.Snapshot(f.graph, f.forward, 7.0),
                manager,
                new AxleReference(UUID.randomUUID(), true, true, 1, 2L),
                10.0);
        assertEquals(List.of(3, 5), events);

        events.clear();
        tracker.accept(
                new CommittedAxleCrossing.Snapshot(f.graph, f.forward, 1.0),
                manager,
                new AxleReference(UUID.randomUUID(), true, true, -1, 3L),
                10.0);
        assertEquals(List.of(5, 3), events);

        // On the opposite directed edge (n2 -> n1, length 10), sensor 5 is at cut 5 and sensor 3
        // is at cut 7; moving 2 -> 9 must cross 5 before 3.
        events.clear();
        tracker.reset();
        tracker.accept(
                new CommittedAxleCrossing.Snapshot(f.graph, f.reverse, 2.0),
                manager,
                new AxleReference(UUID.randomUUID(), true, true, 1, 4L),
                10.0);
        tracker.accept(
                new CommittedAxleCrossing.Snapshot(f.graph, f.reverse, 9.0),
                manager,
                new AxleReference(UUID.randomUUID(), true, true, 1, 5L),
                10.0);
        assertEquals(List.of(5, 3), events);
    }
}
