package cn.kycraft.lattice.rendering.effect.particle;

import cn.kycraft.lattice.rendering.models.uml.math.Transform;
import cn.kycraft.lattice.rendering.output.mc.CameraRenderFilter.PositionRule;
import org.joml.Vector3f;
import org.joml.Vector4f;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ParticleGroupSnapshotTest {
    @Test
    void stableListKeepsOrderWhileDuplicateIdLookupReturnsLastEntry() {
        ParticleSnapshot earlier = particle(Long.MAX_VALUE, 1);
        ParticleSnapshot zero = particle(0, 4);
        ParticleSnapshot negative = particle(Long.MIN_VALUE, -4);
        ParticleSnapshot later = particle(Long.MAX_VALUE, 9);
        List<ParticleSnapshot> order = List.of(earlier, zero, negative, later);
        List<ParticleSnapshot> input = new ArrayList<>(order);

        ParticleGroupSnapshot snapshot = new ParticleGroupSnapshot(input);
        input.clear();

        assertEquals(order, snapshot.instances());
        assertThrows(UnsupportedOperationException.class, () -> snapshot.instances().clear());
        assertSame(zero, snapshot.require(0));
        assertSame(negative, snapshot.require(Long.MIN_VALUE));
        assertSame(later, snapshot.find(Long.MAX_VALUE).orElseThrow());
        assertEquals(List.of(earlier), snapshot.near(new Vector3f(1, 0, 0), 0.125f));
        assertTrue(snapshot.find(-99).isEmpty());
        assertEquals("Unknown particle instance: -99",
                assertThrows(NullPointerException.class, () -> snapshot.require(-99)).getMessage());
    }

    @Test
    void controllerAndBehaviorsObserveTheSamePreCommitSnapshotAndPackingOrder() {
        ParticleGroup group = new ParticleGroup();
        ParticleHandle first = group.add(instance(1));
        ParticleHandle second = group.add(instance(2));
        List<ParticleGroupSnapshot> observed = new ArrayList<>();
        List<ParticleHandle> spawned = new ArrayList<>();
        List<String> calls = new ArrayList<>();
        group.controller((snapshot, updates, level) -> {
            calls.add("controller");
            observed.add(snapshot);
            updates.submit(second.id(), ParticleUpdate.keep(snapshot.require(second.id())).withVisible(false));
            updates.submit(first.id(), ParticleUpdate.keep(snapshot.require(first.id()))
                    .withVelocity(new Vector3f(99, 0, 0)));
            ParticleHandle added = group.add(instance(3));
            added.instance().behavior((particle, addedSnapshot, addedLevel) -> {
                calls.add("new behavior");
                return null;
            });
            spawned.add(added);
        });
        first.instance().behavior((particle, snapshot, level) -> {
            calls.add("first");
            assertSame(observed.getFirst(), snapshot);
            assertSame(particle, snapshot.require(first.id()));
            assertTrue(snapshot.require(second.id()).visible());
            assertTrue(second.instance().visible());
            assertTrue(snapshot.find(spawned.getFirst().id()).isEmpty());
            return ParticleUpdate.keep(particle).withVelocity(new Vector3f(7, 0, 0));
        });
        second.instance().behavior((particle, snapshot, level) -> {
            calls.add("second");
            assertSame(observed.getFirst(), snapshot);
            assertEquals(new Vector3f(), snapshot.require(first.id()).velocity());
            assertEquals(new Vector3f(), first.instance().velocity());
            return null;
        });

        group.update(null);

        assertEquals(List.of("controller", "first", "second"), calls);
        assertEquals(new Vector3f(7, 0, 0), first.instance().velocity());
        assertFalse(second.instance().visible());
        assertEquals(new Vector3f(), observed.getFirst().require(first.id()).velocity());
        assertTrue(observed.getFirst().require(second.id()).visible());

        ParticleInstanceBuffer packed = new ParticleInstanceBuffer(2);
        group.writeVisible(packed, PositionRule.ALL);
        assertEquals(2, packed.size());
        assertEquals(first.id(), packed.id(0));
        assertEquals(spawned.getFirst().id(), packed.id(1));
    }

    @Test
    void unknownSubmittedIdIsRejectedBeforeCheckingTheUpdateValue() {
        ParticleGroup group = new ParticleGroup();
        ParticleHandle existing = group.add(instance(1));
        group.controller((snapshot, updates, level) -> {
            updates.submit(existing.id(), ParticleUpdate.keep(snapshot.require(existing.id())).withVisible(false));
            updates.submit(-7, null);
        });

        assertEquals("Unknown particle instance: -7",
                assertThrows(NullPointerException.class, () -> group.update(null)).getMessage());
        assertTrue(existing.instance().visible());
    }

    private static ParticleSnapshot particle(long id, float x) {
        return new ParticleSnapshot(id, new Transform().translate(x, 0, 0), new Vector3f(),
                new Vector4f(1), new float[0], true);
    }

    private static ParticleInstance instance(float x) {
        return ParticleInstance.builder(new Transform().translate(x, 0, 0)).build();
    }
}
