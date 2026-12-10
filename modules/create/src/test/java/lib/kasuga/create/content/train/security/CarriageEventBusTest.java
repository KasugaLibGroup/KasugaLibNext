package lib.kasuga.create.content.train.security;

import static org.junit.jupiter.api.Assertions.*;

import lib.kasuga.create.content.train.device.TrainDeviceLocation;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;

import org.junit.jupiter.api.Test;

import java.util.*;

class CarriageEventBusTest {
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
}
