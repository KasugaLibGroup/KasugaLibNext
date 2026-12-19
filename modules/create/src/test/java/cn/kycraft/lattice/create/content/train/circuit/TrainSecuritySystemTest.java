package cn.kycraft.lattice.create.content.train.circuit;

import static org.junit.jupiter.api.Assertions.*;

import cn.kycraft.lattice.create.content.train.device.*;
import cn.kycraft.lattice.create.content.train.security.*;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;

import org.junit.jupiter.api.Test;

import java.util.*;

class TrainSecuritySystemTest {
    private static TrainDeviceLocation location(UUID carriage) {
        return new TrainDeviceLocation(UUID.randomUUID(), 0, carriage, BlockPos.ZERO);
    }

    private static TrainSecuritySystem.DeviceConnection provider(
            TrainSecuritySystem s, TrainDeviceLocation l, UUID id) {
        return s.register(
                l,
                id,
                new TrainSecuritySystem.Capability(
                        "sensor", TrainSignalProvider.Input::unavailable));
    }

    @Test
    void twoCarriagesNeverShareSelectedSourceOrPulses() {
        var s = new TrainSecuritySystem(null);
        var a = location(UUID.randomUUID());
        var b = location(UUID.randomUUID());
        UUID ai = UUID.randomUUID(), bi = UUID.randomUUID();
        var pa = provider(s, a, ai);
        var pb = provider(s, b, bi);
        var da = s.register(a, UUID.randomUUID(), TrainSecuritySystem.Capability.endpoint("a"));
        var db = s.register(b, UUID.randomUUID(), TrainSecuritySystem.Capability.endpoint("b"));
        List<Double> av = new ArrayList<>(), bv = new ArrayList<>();
        List<UUID> joints = new ArrayList<>();
        da.subscribe(TrainInputEvents.SPEED, m -> av.add(m.payload().metersPerSecond()));
        db.subscribe(TrainInputEvents.SPEED, m -> bv.add(m.payload().metersPerSecond()));
        db.subscribe(TrainInputEvents.JOINT, m -> joints.add(m.payload().eventId()));
        pa.emit(TrainInputEvents.SPEED, new TrainInputEvents.Speed(1), 1);
        s.sample(1);
        assertTrue(av.isEmpty());
        s.selectProvider(a, ai);
        s.selectProvider(b, bi);
        pa.emit(TrainInputEvents.SPEED, new TrainInputEvents.Speed(2), 2);
        pb.emit(TrainInputEvents.SPEED, new TrainInputEvents.Speed(-3), 2);
        pa.emit(TrainInputEvents.JOINT, new TrainInputEvents.JointPassage(UUID.randomUUID(), 1), 2);
        s.sample(2);
        assertEquals(List.of(2d), av);
        assertEquals(List.of(-3d), bv);
        assertTrue(joints.isEmpty());
        s.setBypassed(a, ai, true);
        pa.emit(TrainInputEvents.SPEED, new TrainInputEvents.Speed(9), 3);
        pb.emit(TrainInputEvents.SPEED, new TrainInputEvents.Speed(-3), 3);
        s.sample(3);
        assertEquals(1, av.size());
        assertEquals(2, bv.size());
    }

    @Test
    void selectedIdentityPersistsWhenMissingAndNoAutomaticFallbackOccurs() {
        var s = new TrainSecuritySystem(null);
        var l = location(UUID.randomUUID());
        UUID id = UUID.randomUUID();
        var p = provider(s, l, id);
        s.selectProvider(l, id);
        p.close();
        var tag = new CompoundTag();
        s.write(tag);
        var restored = new TrainSecuritySystem(null);
        restored.read(tag);
        UUID other = UUID.randomUUID();
        provider(restored, l, other);
        assertFalse(restored.providers(l).getFirst().selected());
        provider(restored, l, id);
        assertTrue(
                restored.providers(l).stream()
                        .filter(v -> v.id().equals(id))
                        .findFirst()
                        .orElseThrow()
                        .selected());
    }

    @Test
    void switchingSourceDropsUndeliveredPassagesAndKeepsOccurrenceTick() {
        var s = new TrainSecuritySystem(null);
        var l = location(UUID.randomUUID());
        UUID a = UUID.randomUUID(), b = UUID.randomUUID();
        var pa = provider(s, l, a);
        var pb = provider(s, l, b);
        var host =
                s.register(l, UUID.randomUUID(), TrainSecuritySystem.Capability.endpoint("host"));
        var messages = new ArrayList<CarriageEventBus.Message<TrainInputEvents.JointPassage>>();
        host.subscribe(TrainInputEvents.JOINT, messages::add);
        s.selectProvider(l, a);
        pa.emit(TrainInputEvents.JOINT, new TrainInputEvents.JointPassage(UUID.randomUUID(), 1), 2);
        s.selectProvider(l, b);
        pb.emit(TrainInputEvents.SPEED, new TrainInputEvents.Speed(0), 5);
        pb.emit(TrainInputEvents.JOINT, new TrainInputEvents.JointPassage(UUID.randomUUID(), 1), 3);
        s.sample(5);
        assertEquals(1, messages.size());
        assertEquals(3, messages.getFirst().occurredTick());
        assertEquals(5, messages.getFirst().receivedTick());
    }

    @Test
    void missingTickPublishesInvalidityRatherThanReusingSpeed() {
        var s = new TrainSecuritySystem(null);
        var l = location(UUID.randomUUID());
        UUID id = UUID.randomUUID();
        var p = provider(s, l, id);
        s.selectProvider(l, id);
        var host =
                s.register(l, UUID.randomUUID(), TrainSecuritySystem.Capability.endpoint("host"));
        List<Boolean> valid = new ArrayList<>();
        host.subscribe(TrainInputEvents.VALIDITY, m -> valid.add(m.payload().valid()));
        p.emit(TrainInputEvents.SPEED, new TrainInputEvents.Speed(0), 10);
        s.sample(10);
        assertTrue(valid.getLast());
        s.sample(11);
        assertFalse(valid.getLast());
    }

    @Test
    void releaseProviderImmediatelyPublishesNullSelectionForLateSubscribers() {
        var s = new TrainSecuritySystem(null);
        var l = location(UUID.randomUUID());
        UUID id = UUID.randomUUID();
        var p = provider(s, l, id);
        s.selectProvider(l, id);
        p.emit(TrainInputEvents.SPEED, new TrainInputEvents.Speed(5), 5);
        s.sample(5);

        // Queue a pulse before release to ensure old port invalidation still discards it.
        p.emit(TrainInputEvents.JOINT, new TrainInputEvents.JointPassage(UUID.randomUUID(), 1), 5);
        s.releaseProvider(l);
        assertTrue(s.providers(l).stream().noneMatch(TrainSecuritySystem.ProviderStatus::selected));
        s.dispatch(l, 5);

        var late =
                s.register(l, UUID.randomUUID(), TrainSecuritySystem.Capability.endpoint("late"));
        List<TrainInputEvents.SourceValidity> replayed = new ArrayList<>();
        List<TrainInputEvents.JointPassage> joints = new ArrayList<>();
        late.subscribe(TrainInputEvents.VALIDITY, m -> replayed.add(m.payload()));
        late.subscribe(TrainInputEvents.JOINT, m -> joints.add(m.payload()));
        s.dispatch(l, 5);

        assertEquals(1, replayed.size());
        assertFalse(replayed.getFirst().valid());
        assertNull(replayed.getFirst().selectedSource());
        assertTrue(joints.isEmpty());
    }
}
