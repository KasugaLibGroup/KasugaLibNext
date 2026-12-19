package cn.kycraft.lattice.create.content.train.security;

import static org.junit.jupiter.api.Assertions.*;

import cn.kycraft.lattice.create.content.train.device.TrainDeviceLocation;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;

import org.junit.jupiter.api.Test;

import java.util.*;

class CarriageEventBusTest {
    @Test
    void collectorModelFollowsSelectedSourceAndCarriageAndReplaysOnlyCurrentState() {
        var security = new TrainSecuritySystem(null);
        var location = new TrainDeviceLocation(UUID.randomUUID(), 0, UUID.randomUUID(), BlockPos.ZERO);
        var other = new TrainDeviceLocation(location.trainId(), 1, UUID.randomUUID(), BlockPos.ZERO);
        UUID first = UUID.randomUUID(), second = UUID.randomUUID();
        var a = security.register(location, first, new TrainSecuritySystem.Capability("a", TrainSignalProvider.Input::unavailable));
        var b = security.register(location, second, new TrainSecuritySystem.Capability("b", TrainSignalProvider.Input::unavailable));
        var foreign = security.register(other, UUID.randomUUID(), TrainSecuritySystem.Capability.endpoint("foreign"));
        var listener = security.register(location, UUID.randomUUID(), TrainSecuritySystem.Capability.endpoint("host"));
        List<TrainInputEvents.Model> seen = new ArrayList<>(), cross = new ArrayList<>();
        listener.subscribe(TrainInputEvents.MODEL, m -> seen.add(m.payload()));
        foreign.subscribe(TrainInputEvents.MODEL, m -> cross.add(m.payload()));
        var create = new TrainInputEvents.Model(cn.kycraft.lattice.create.content.train.drive.TrainGradeModel.create());
        var lattice = new TrainInputEvents.Model(cn.kycraft.lattice.create.content.train.drive.TrainGradeModel.lattice());
        security.selectProvider(location, first);
        a.emit(TrainInputEvents.MODEL, create, 1);
        b.emit(TrainInputEvents.MODEL, lattice, 1);
        security.dispatch(location, 1);
        security.dispatch(other, 1);
        assertEquals(List.of(create), seen);
        assertTrue(cross.isEmpty());
        security.selectProvider(location, second);
        b.emit(TrainInputEvents.MODEL, lattice, 2);
        security.dispatch(location, 2);
        var late = security.register(location, UUID.randomUUID(), TrainSecuritySystem.Capability.endpoint("late"));
        List<TrainInputEvents.Model> replay = new ArrayList<>();
        late.subscribe(TrainInputEvents.MODEL, m -> replay.add(m.payload()));
        security.dispatch(location, 3);
        assertEquals(List.of(lattice), replay, "Old source model must not remain retained");
        listener.emit(TrainInputEvents.MODEL, create, 4);
        security.dispatch(location, 4);
        assertEquals(List.of(create, lattice), seen, "Only selected collectors may supply a model");
    }

    @Test
    void locationIdentityIgnoresRoutingButCopiesMutablePosition() {
        UUID c = UUID.randomUUID();
        var mutable = new BlockPos.MutableBlockPos(1, 2, 3);
        var a = new TrainDeviceLocation(UUID.randomUUID(), 0, c, mutable);
        mutable.set(5, 6, 7);
        var b = new TrainDeviceLocation(UUID.randomUUID(), 2, c, new BlockPos(1, 2, 3));
        assertEquals(a, b);
        assertEquals(a.hashCode(), b.hashCode());
        assertFalse(a.sameRouting(b));
        var restored = TrainDeviceLocation.read(b.write(new CompoundTag()));
        assertTrue(b.sameRouting(restored));
    }

    @Test
    void reentrantPublicationsWaitAndClosingSourceCancelsRemainingBatch() {
        UUID c = UUID.randomUUID();
        var bus = new CarriageEventBus(c);
        var l = new TrainDeviceLocation(UUID.randomUUID(), 0, c, BlockPos.ZERO);
        var source = bus.attach(l, UUID.randomUUID());
        var target = bus.attach(l, UUID.randomUUID());
        List<Double> seen = new ArrayList<>();
        target.subscribe(
                TrainInputEvents.SPEED,
                m -> {
                    seen.add(m.payload().metersPerSecond());
                    source.invalidate();
                    source.emit(TrainInputEvents.SPEED, new TrainInputEvents.Speed(3), 3);
                });
        source.emit(TrainInputEvents.SPEED, new TrainInputEvents.Speed(1), 1);
        source.emit(TrainInputEvents.SPEED, new TrainInputEvents.Speed(2), 2);
        bus.dispatch(2);
        assertEquals(List.of(1d), seen);
        bus.dispatch(3);
        assertEquals(List.of(1d, 3d), seen);
    }

    @Test
    void lateSubscriberGetsEachSourcesValidStateButNeverPulse() {
        UUID c = UUID.randomUUID();
        var bus = new CarriageEventBus(c);
        var l = new TrainDeviceLocation(UUID.randomUUID(), 0, c, BlockPos.ZERO);
        var a = bus.attach(l, UUID.randomUUID());
        var b = bus.attach(l, UUID.randomUUID());
        a.emit(TrainInputEvents.JOINT_LEVEL, new TrainInputEvents.JointLevel(true), 1);
        b.emit(TrainInputEvents.JOINT_LEVEL, new TrainInputEvents.JointLevel(false), 1);
        a.emit(TrainInputEvents.JOINT, new TrainInputEvents.JointPassage(UUID.randomUUID(), 1), 1);
        bus.dispatch(1);
        var display = bus.attach(l, UUID.randomUUID());
        List<Boolean> levels = new ArrayList<>();
        List<UUID> pulses = new ArrayList<>();
        display.subscribe(TrainInputEvents.JOINT_LEVEL, m -> levels.add(m.payload().high()));
        display.subscribe(TrainInputEvents.JOINT, m -> pulses.add(m.payload().eventId()));
        bus.dispatch(2);
        assertEquals(List.of(true, false), levels);
        assertTrue(pulses.isEmpty());
    }

    @Test
    void subscriberFailuresAreIsolatedAcrossLiveAndReplayDelivery() {
        UUID c = UUID.randomUUID();
        var bus = new CarriageEventBus(c);
        var l = new TrainDeviceLocation(UUID.randomUUID(), 0, c, BlockPos.ZERO);
        var sourceA = bus.attach(l, UUID.randomUUID());
        var sourceB = bus.attach(l, UUID.randomUUID());
        var broken = bus.attach(l, UUID.randomUUID());
        var healthy = bus.attach(l, UUID.randomUUID());

        // Publish a retained state first so late subscribers exercise replay delivery too.
        sourceA.emit(TrainInputEvents.JOINT_LEVEL, new TrainInputEvents.JointLevel(true), 1);
        bus.dispatch(1);

        List<String> delivered = new ArrayList<>();
        broken.subscribe(
                TrainInputEvents.JOINT_LEVEL,
                m -> {
                    throw new IllegalStateException("broken replay subscriber");
                });
        healthy.subscribe(
                TrainInputEvents.JOINT_LEVEL,
                m -> delivered.add("replay:" + m.payload().high()));

        broken.subscribe(
                TrainInputEvents.SPEED,
                m -> {
                    throw new RuntimeException("broken live subscriber");
                });
        healthy.subscribe(
                TrainInputEvents.SPEED,
                m -> delivered.add("speed:" + (int) m.payload().metersPerSecond()));

        sourceA.emit(TrainInputEvents.SPEED, new TrainInputEvents.Speed(12), 2);
        sourceB.emit(TrainInputEvents.SPEED, new TrainInputEvents.Speed(34), 2);

        assertDoesNotThrow(() -> bus.dispatch(2));
        assertEquals(List.of("replay:true", "speed:12", "speed:34"), delivered);
    }
}
