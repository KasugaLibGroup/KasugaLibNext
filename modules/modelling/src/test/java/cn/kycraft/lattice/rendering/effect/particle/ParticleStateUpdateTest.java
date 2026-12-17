package cn.kycraft.lattice.rendering.effect.particle;

import cn.kycraft.lattice.rendering.models.uml.math.Transform;
import org.joml.Vector3f;
import org.joml.Vector4f;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ParticleStateUpdateTest {
    @Test
    void completeUpdateCopiesTheNextStateAndDoesNotAliasIt() {
        ParticleSnapshot snapshot = originalSnapshot();
        Transform transform = new Transform().scale(0.25f, 1.5f, 0.75f)
                .rotate(15, 20, 25, true).translateWorld(new Vector3f(7, 8, 9));
        Vector3f velocity = new Vector3f(0.25f, -2, 3);
        Vector4f color = new Vector4f(0.125f, 0.375f, 0.5f, 0.625f);
        float[] attributes = {Float.intBitsToFloat(0x7fc00017), -0.0f, 0.75f};

        ParticleState state = ParticleState.from(snapshot, 1, 8)
                .withTransform(transform)
                .withVelocity(velocity)
                .withColor(color)
                .withAttributes(attributes)
                .withVisible(false);
        ParticleUpdate first = state.toUpdate(snapshot);

        assertEquals(transform.transform(), first.transformValue().transform());
        assertEquals(transform.normal(), first.transformValue().normal());
        assertEquals(velocity, first.velocityValue());
        assertEquals(color, first.colorValue());
        assertArrayEquals(attributes, first.attributeValues());
        assertEquals(0x7fc00017, Float.floatToRawIntBits(first.attributeValues()[0]));
        assertEquals(0x80000000, Float.floatToRawIntBits(first.attributeValues()[1]));
        assertFalse(first.visibleValue());
        assertFalse(first.removesInstance());

        // Mutating the internal update payload, as an internal consumer could, must not
        // affect the state or another update made from it.
        first.transformValue().translateWorld(new Vector3f(10, 20, 30))
                .scale(2, 3, 4);
        first.velocityValue().zero();
        first.colorValue().set(0);
        first.attributeValues()[2] = 100;

        ParticleUpdate second = state.toUpdate(snapshot);
        assertEquals(transform.transform(), second.transformValue().transform());
        assertEquals(transform.normal(), second.transformValue().normal());
        assertEquals(velocity, second.velocityValue());
        assertEquals(color, second.colorValue());
        assertArrayEquals(attributes, second.attributeValues());
        assertFalse(second.visibleValue());
        assertFalse(second.removesInstance());
    }

    @Test
    void removedStateUsesTheOriginalSnapshot() {
        ParticleSnapshot snapshot = originalSnapshot();
        ParticleState removed = ParticleState.from(snapshot, 1, 8)
                .withTransform(new Transform().translateWorld(new Vector3f(5, 7, 11)))
                .withVelocity(new Vector3f(3, 2, 1))
                .withColor(new Vector4f(0.5f))
                .withAttributes(9)
                .withVisible(false)
                .remove();

        ParticleUpdate update = removed.toUpdate(snapshot);

        assertTrue(update.removesInstance());
        assertEquals(snapshot.visible(), update.visibleValue());
        assertEquals(snapshot.transform().transform(), update.transformValue().transform());
        assertEquals(snapshot.transform().normal(), update.transformValue().normal());
        assertEquals(snapshot.velocity(), update.velocityValue());
        assertEquals(snapshot.color(), update.colorValue());
        assertArrayEquals(snapshot.attributes(), update.attributeValues());
    }

    @Test
    void eitherPathRequiresThePreUpdateSnapshot() {
        ParticleState state = ParticleState.from(originalSnapshot(), 1, 8);

        NullPointerException normal = assertThrows(NullPointerException.class, () -> state.toUpdate(null));
        NullPointerException removal = assertThrows(NullPointerException.class, () -> state.remove().toUpdate(null));

        assertEquals("snapshot", normal.getMessage());
        assertEquals("snapshot", removal.getMessage());
    }

    @Test
    void sourceUsesTheUpdatedStateUntilExpiryAndDoesNotCallTheExpiredOperator() {
        ParticleGroup group = new ParticleGroup();
        List<Integer> observedAges = new ArrayList<>();
        ParticleSource source = new ParticleSource(group, ParticleSource.Settings.builder()
                .emissionRate(0)
                .lifetimeTicks(3)
                .operator(state -> {
                    observedAges.add(state.ageTicks());
                    return state.withTransform(state.transform().translateWorld(new Vector3f(1, 0, 0)))
                            .withAttributes(state.ageTicks())
                            .withVisible(false);
                })
                .build());
        ParticleHandle particle = source.burst(1).getFirst();

        group.update(null);
        group.update(null);
        assertTrue(particle.isActive());
        assertEquals(new Vector3f(2, 0, 0), particle.instance().transform().getPosition());
        assertArrayEquals(new float[]{2}, particle.instance().attributes());
        assertFalse(particle.instance().visible());

        group.update(null);

        assertFalse(particle.isActive());
        assertEquals(0, group.size());
        assertEquals(List.of(1, 2), observedAges);
    }

    @Test
    void derivedStatesOwnReplacementsAndKeepTheirAncestorsUnchanged() {
        ParticleSnapshot snapshot = originalSnapshot();
        ParticleState original = ParticleState.from(snapshot, 2, 8);
        Transform transform = new Transform().scale(0.625f, 1.25f, 0.75f)
                .rotate(7, 19, 23, true).translateWorld(new Vector3f(1, 2, 3));
        Transform expectedTransform = transform.copy();
        Vector3f velocity = new Vector3f(0.05f, 0.25f, 0.75f);
        Vector4f color = new Vector4f(0.0625f, 0.2f, 0.3f, 0.45f);
        float[] attributes = {Float.intBitsToFloat(0x7fc00011), -0.0f, 0.0625f, 7};

        ParticleState moved = original.withTransform(transform);
        transform.translateWorld(new Vector3f(5, 7, 11)).scale(2, 3, 4);
        ParticleState accelerated = moved.withVelocity(velocity);
        velocity.zero();
        ParticleState tinted = accelerated.withColor(color);
        color.set(0);
        ParticleState decorated = tinted.withAttributes(attributes);
        attributes[2] = 9;
        ParticleState hidden = decorated.withVisible(false);
        ParticleState removed = hidden.remove();

        // None of these public copy-returning accessors may expose a shared mutable field.
        hidden.transform().translateWorld(new Vector3f(-5));
        hidden.velocity().set(9);
        hidden.color().set(8);
        hidden.attributes()[2] = 99;

        assertEquals(snapshot.transform().transform(), original.transform().transform());
        assertEquals(snapshot.velocity(), moved.velocity());
        assertEquals(snapshot.color(), accelerated.color());
        assertArrayEquals(snapshot.attributes(), tinted.attributes());
        assertTrue(decorated.visible());
        assertFalse(decorated.removed());
        assertFalse(hidden.visible());
        assertFalse(hidden.removed());
        assertFalse(removed.visible());
        assertTrue(removed.removed());
        for (ParticleState state : List.of(decorated, hidden, removed)) {
            assertEquals(expectedTransform.transform(), state.transform().transform());
            assertEquals(expectedTransform.normal(), state.transform().normal());
            assertEquals(new Vector3f(0.05f, 0.25f, 0.75f), state.velocity());
            assertEquals(new Vector4f(0.0625f, 0.2f, 0.3f, 0.45f), state.color());
            assertEquals(0x7fc00011, Float.floatToRawIntBits(state.attributes()[0]));
            assertEquals(0x80000000, Float.floatToRawIntBits(state.attributes()[1]));
            assertEquals(0.0625f, state.attributes()[2]);
            assertEquals(7.0f, state.attributes()[3]);
            assertEquals(2, state.ageTicks());
            assertEquals(8, state.lifetimeTicks());
            assertEquals(0.25f, state.lifetimeProgress());
        }
    }

    @Test
    void directStateDerivationRetainsNullValidationForExternalInputs() {
        ParticleState state = ParticleState.from(originalSnapshot(), 2, 8);

        assertEquals("snapshot", assertThrows(NullPointerException.class,
                () -> ParticleState.from(null, 2, 8)).getMessage());
        assertEquals("transform", assertThrows(NullPointerException.class,
                () -> state.withTransform(null)).getMessage());
        assertEquals("velocity", assertThrows(NullPointerException.class,
                () -> state.withVelocity(null)).getMessage());
        assertEquals("color", assertThrows(NullPointerException.class,
                () -> state.withColor(null)).getMessage());
        assertEquals("attributes", assertThrows(NullPointerException.class,
                () -> state.withAttributes((float[]) null)).getMessage());
    }

    private static ParticleSnapshot originalSnapshot() {
        return new ParticleSnapshot(
                17, new Transform().scale(1.5f, 2, 3).rotate(5, 10, 15, true),
                new Vector3f(1, 1.5f, 2), new Vector4f(0.25f, 0.375f, 0.625f, 1),
                new float[]{1, 2, 3}, true
        );
    }
}
