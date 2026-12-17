package cn.kycraft.lattice.rendering.effect.particle;

import cn.kycraft.lattice.rendering.models.uml.math.Transform;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.joml.Vector4f;
import org.junit.jupiter.api.Test;

import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ParticleInstanceBufferTest {

    @Test
    void packsTransformColorVelocityAndAttributesWithoutPerInstanceViews() {
        ParticleInstanceBuffer buffer = new ParticleInstanceBuffer(1);
        buffer.beginWrite();
        buffer.put(
                42,
                new Transform().translate(1, 2, 3).scale(2, 3, 4),
                new Vector3f(0.1f, 0.2f, 0.3f),
                new Vector4f(0.4f, 0.5f, 0.6f, 0.7f),
                new float[]{8, 9},
                true
        );

        assertEquals(1, buffer.size());
        assertEquals(42, buffer.id(0));
        assertEquals(new Vector3f(1, 2, 3), buffer.position(0, new Vector3f()));
        assertEquals(new Vector3f(0.1f, 0.2f, 0.3f), buffer.velocity(0, new Vector3f()));
        assertEquals(new Vector4f(0.4f, 0.5f, 0.6f, 0.7f), buffer.color(0, new Vector4f()));
        assertEquals(2, buffer.attributeCount(0));
        assertEquals(9, buffer.attribute(0, 1));
        assertEquals(2, buffer.matrix(0, new Matrix4f()).getScale(new Vector3f()).x);
        assertTrue(buffer.visible(0));
        assertEquals(ParticleInstanceBuffer.STRIDE_BYTES, buffer.uploadBytes().remaining());
        assertTrue(buffer.uploadBytes().isReadOnly());
        assertSame(buffer.uploadBytes(), buffer.uploadBytes());

        buffer.setMatrix(0, new Matrix4f().translate(7, 8, 9));
        buffer.setVelocity(0, new Vector3f(3, 2, 1));
        buffer.setColor(0, new Vector4f(1, 0, 0, 0.25f));
        buffer.attribute(0, 1, 12);
        buffer.visible(0, false);
        buffer.remove(0);

        assertEquals(new Vector3f(7, 8, 9), buffer.position(0, new Vector3f()));
        assertEquals(new Vector3f(3, 2, 1), buffer.velocity(0, new Vector3f()));
        assertEquals(new Vector4f(1, 0, 0, 0.25f), buffer.color(0, new Vector4f()));
        assertEquals(12, buffer.attribute(0, 1));
        assertFalse(buffer.visible(0));
        assertTrue(buffer.removed(0));
    }

    @Test
    void growsOnlyWhenCapacityIsExceededAndResetsCountInPlace() {
        ParticleInstanceBuffer buffer = new ParticleInstanceBuffer(1);
        putIdentity(buffer, 1);
        putIdentity(buffer, 2);
        int grownCapacity = buffer.capacity();
        assertEquals(2, buffer.size());

        buffer.beginWrite();
        putIdentity(buffer, 3);

        assertEquals(1, buffer.size());
        assertEquals(grownCapacity, buffer.capacity());
        assertEquals(3, buffer.id(0));
    }

    @Test
    void rejectsAttributesThatCannotFitThePackedLayout() {
        ParticleInstanceBuffer buffer = new ParticleInstanceBuffer(1);
        assertThrows(IllegalArgumentException.class, () -> buffer.put(
                1, new Transform(), new Vector3f(), new Vector4f(),
                new float[ParticleInstanceBuffer.MAX_ATTRIBUTES + 1], true
        ));
    }

    @Test
    void depthSorterReturnsStableBackToFrontInstanceOrder() {
        ParticleInstanceBuffer buffer = new ParticleInstanceBuffer(3);
        putAt(buffer, 1, 2);
        putAt(buffer, 2, 10);
        putAt(buffer, 3, 5);
        ParticleDepthSorter sorter = new ParticleDepthSorter();

        sorter.sortBackToFront(buffer, 0, 0, 0);

        assertEquals(2, buffer.id(sorter.indexAt(0)));
        assertEquals(3, buffer.id(sorter.indexAt(1)));
        assertEquals(1, buffer.id(sorter.indexAt(2)));
        ParticleInstanceBuffer sorted = new ParticleInstanceBuffer(1);
        sorted.copyFrom(buffer, sorter);
        assertEquals(2, sorted.id(0));
        assertEquals(3, sorted.id(1));
        assertEquals(1, sorted.id(2));
        int capacity = sorter.capacity();

        sorter.sortBackToFront(buffer, 12, 0, 0);
        assertEquals(1, buffer.id(sorter.indexAt(0)));
        assertEquals(3, buffer.id(sorter.indexAt(1)));
        assertEquals(2, buffer.id(sorter.indexAt(2)));
        assertEquals(capacity, sorter.capacity());
    }

    @Test
    void alreadySortedAndTiedParticlesBypassTheScratchBufferUntilTheViewChanges() {
        ParticleDepthSorter sorter = new ParticleDepthSorter();
        ParticleInstanceBuffer source = new ParticleInstanceBuffer(3);
        ParticleInstanceBuffer scratch = new ParticleInstanceBuffer(1);
        assertSame(source, sorter.sortedInstances(source, scratch, 0, 0, 0));
        putAt(source, 1, 8);
        assertSame(source, sorter.sortedInstances(source, scratch, 0, 0, 0));
        putAt(source, 2, 8);
        putAt(source, 3, 2);
        assertSame(source, sorter.sortedInstances(source, scratch, 0, 0, 0));
        assertTrue(scratch.isEmpty());
        assertEquals(1, scratch.capacity());
        assertSame(scratch, sorter.sortedInstances(source, scratch, 10, 0, 0));
        assertEquals(3, scratch.id(0));
        assertEquals(1, scratch.id(1));
        assertEquals(2, scratch.id(2));
        assertSame(source, sorter.sortedInstances(source, scratch, 0, 0, 0));
        for (int i = 0; i < 3; i++) {
            assertEquals(i, sorter.indexAt(i));
            assertEquals(i + 1, source.id(i));
        }
    }

    @Test
    void depthKeysMatchStableFloatOrderingAcrossTiesGrowthAndReuse() {
        ParticleDepthSorter sorter = new ParticleDepthSorter();
        ParticleInstanceBuffer source = new ParticleInstanceBuffer(1);
        ParticleInstanceBuffer scratch = new ParticleInstanceBuffer(1);
        Random random = new Random(912);
        for (int count : new int[]{0, 1, 13, 14, 257, 511, 512, 513, 4096, 769, 31, 1, 0}) {
            source.beginWrite();
            Integer[] expected = new Integer[count];
            float[] distances = new float[count];
            for (int i = 0; i < count; i++) {
                float x = switch (i % 16) {
                    case 0 -> Float.NaN;
                    case 1 -> Float.POSITIVE_INFINITY;
                    case 2 -> Float.NEGATIVE_INFINITY;
                    case 3 -> Float.MAX_VALUE;
                    case 4 -> -0f;
                    case 5 -> Float.intBitsToFloat(0xffc00042);
                    case 6 -> 1f;
                    case 7 -> Math.nextUp(1f);
                    case 8, 9, 10 -> random.nextFloat(-16, 17);
                    default -> random.nextInt(-16, 17);
                };
                putAt(source, i, x);
                distances[i] = x * x;
                expected[i] = i;
            }
            Arrays.sort(expected, (a, b) -> Float.compare(distances[b], distances[a]));
            ParticleInstanceBuffer sorted = sorter.sortedInstances(source, scratch, 0, 0, 0);
            assertEquals(count, sorter.size());
            for (int i = 0; i < count; i++) {
                assertEquals(expected[i].longValue(), sorted.id(i));
                assertEquals(expected[i].intValue(), sorter.indexAt(i));
                assertEquals(expected[i] * ParticleInstanceBuffer.STRIDE_BYTES, sorter.byteOffsetAt(i));
            }
            assertThrows(IndexOutOfBoundsException.class, () -> sorter.byteOffsetAt(-1));
            assertThrows(IndexOutOfBoundsException.class, () -> sorter.indexAt(count));
        }
    }

    @Test
    void largeGroupsSwitchBetweenZeroCopyNearOrderAndReversedViews() {
        int count = 4096;
        ParticleDepthSorter sorter = new ParticleDepthSorter();
        ParticleInstanceBuffer source = new ParticleInstanceBuffer(count);
        ParticleInstanceBuffer scratch = new ParticleInstanceBuffer(1);
        for (int i = 0; i < count; i++) putAt(source, i, count - i);

        assertSame(source, sorter.sortedInstances(source, scratch, 0, 0, 0));
        assertTrue(scratch.isEmpty());
        assertSame(scratch, sorter.sortedInstances(source, scratch, count + 1, 0, 0));
        for (int i = 0; i < count; i++) assertEquals(count - 1 - i, scratch.id(i));

        // A single out-of-order pair still requires a copy, not a zero-copy approximation.
        source.setMatrix(0, new Matrix4f().translation(count - 1.5f, 0, 0));
        assertSame(scratch, sorter.sortedInstances(source, scratch, 0, 0, 0));
        assertEquals(1, scratch.id(0));
        assertEquals(0, scratch.id(1));
        for (int i = 2; i < count; i++) assertEquals(i, scratch.id(i));
        assertSame(scratch, sorter.sortedInstances(scratch, source, 0, 0, 0));
    }

    @Test
    void sortedCopyPreservesAllPackedFieldsAcrossGrowthAndReuse() {
        ParticleInstanceBuffer source = new ParticleInstanceBuffer(3);
        ParticleInstanceBuffer output = new ParticleInstanceBuffer(1);
        ParticleDepthSorter sorter = new ParticleDepthSorter();
        for (int count = 3; count >= 0; count--) {
            source.beginWrite();
            for (int i = 0; i < count; i++) {
                source.put(i + 1L, new Transform().translate(i, 2, 3), new Vector3f(i, 1, -1),
                        new Vector4f(.5f, i, 1, .75f), new float[]{i, count}, i != 1);
            }
            if (count > 1) source.remove(1);
            sorter.sortBackToFront(source, 0, 0, 0);
            ByteBuffer input = source.uploadBytes();
            input.position(input.limit());
            output.copyFrom(source, sorter);
            assertEquals(input.limit(), input.position());
            ByteBuffer result = output.uploadBytes();
            int stride = ParticleInstanceBuffer.STRIDE_BYTES;
            assertEquals(count * stride, result.remaining());
            for (int i = 0; i < count; i++) {
                assertEquals(input.slice((count - 1 - i) * stride, stride), result.slice(i * stride, stride));
            }
        }
    }

    private static void putIdentity(ParticleInstanceBuffer buffer, long id) {
        buffer.put(id, new Transform(), new Vector3f(), new Vector4f(1), new float[0], true);
    }

    private static void putAt(ParticleInstanceBuffer buffer, long id, float x) {
        buffer.put(
                id,
                new Transform().translate(x, 0, 0),
                new Vector3f(),
                new Vector4f(1),
                new float[0],
                true
        );
    }
}
