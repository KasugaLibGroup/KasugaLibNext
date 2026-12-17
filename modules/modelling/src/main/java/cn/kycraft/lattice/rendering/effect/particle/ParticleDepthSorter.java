package cn.kycraft.lattice.rendering.effect.particle;

import org.joml.Vector3f;

import java.util.Arrays;
import java.util.Objects;

/**
 * Reusable CPU-side particle index sorter for conventional alpha blending.
 *
 * <p>The result is ordered from farthest to nearest relative to the camera. The key and radix
 * buffers are reused between sorts, with radix storage allocated only on demand.</p>
 */
public final class ParticleDepthSorter {
    private static final int INSERTION_SORT_LIMIT = 13;
    private static final int RADIX_THRESHOLD = 512;
    private static final int BUCKETS = 256;

    private long[] order = new long[0];
    private long[] radixScratch;
    private int[] histogram;
    private final Vector3f position = new Vector3f();
    private int size;
    private boolean inputOrdered;

    public void sortBackToFront(
            ParticleInstanceBuffer instances,
            float cameraX,
            float cameraY,
            float cameraZ
    ) {
        Objects.requireNonNull(instances, "instances");
        size = instances.size();
        inputOrdered = true;
        ensureCapacity(size);
        if (size == 0) return;
        if (size == 1) {
            order[0] = 0;
            return;
        }
        long previous = Long.MIN_VALUE;
        int descents = 0;
        for (int index = 0; index < size; index++) {
            instances.position(index, position);
            float x = position.x - cameraX;
            float y = position.y - cameraY;
            float z = position.z - cameraZ;
            float distanceSquared = x * x + y * y + z * z;
            // Squared distances are non-negative. Canonicalize NaNs as in Float.compare,
            // invert the high word for far-to-near order and break ties by input offset.
            // Offsets fit in a non-negative int because each record is inside one ByteBuffer.
            int bits = Float.floatToIntBits(distanceSquared);
            long key = ((long) ~bits << 32) | (index * ParticleInstanceBuffer.STRIDE_BYTES);
            descents += previous > key ? 1 : 0;
            previous = key;
            order[index] = key;
        }
        inputOrdered = descents == 0;
        if (inputOrdered) return;
        // Nearly monotone inputs in either direction still favor the comparison sort.
        int ascents = size - 1 - descents;
        if (size < RADIX_THRESHOLD || Math.min(ascents, descents) < size / 16) {
            sort(0, size - 1);
        } else {
            radixSort();
        }
    }

    /** Return the source directly when the camera order already matches the packed records. */
    ParticleInstanceBuffer sortedInstances(ParticleInstanceBuffer source, ParticleInstanceBuffer scratch,
                                           float cameraX, float cameraY, float cameraZ) {
        sortBackToFront(source, cameraX, cameraY, cameraZ);
        if (inputOrdered) return source;
        scratch.copyFrom(source, this);
        return scratch;
    }

    public int size() {
        return size;
    }

    public int indexAt(int sortedIndex) {
        return byteOffsetAt(sortedIndex) / ParticleInstanceBuffer.STRIDE_BYTES;
    }

    int byteOffsetAt(int sortedIndex) {
        if (sortedIndex < 0 || sortedIndex >= size) {
            throw new IndexOutOfBoundsException("index=" + sortedIndex + ", size=" + size);
        }
        return (int) order[sortedIndex];
    }

    public int capacity() {
        return order.length;
    }

    private void ensureCapacity(int required) {
        if (required <= order.length) return;
        int capacity = Math.max(required, Math.max(16, order.length * 2));
        order = new long[capacity];
    }

    private void radixSort() {
        if (radixScratch == null || radixScratch.length < size) radixScratch = new long[order.length];
        if (histogram == null) histogram = new int[4 * BUCKETS];
        else Arrays.fill(histogram, 0);

        // Every inverted squared distance has its sign bit set, so unsigned byte order works.
        // The input offsets already increase: stable passes on the high word preserve ties.
        for (int i = 0; i < size; i++) {
            int bits = (int) (order[i] >>> 32);
            histogram[bits & 0xff]++;
            histogram[BUCKETS + ((bits >>> 8) & 0xff)]++;
            histogram[2 * BUCKETS + ((bits >>> 16) & 0xff)]++;
            histogram[3 * BUCKETS + (bits >>> 24)]++;
        }
        scatter(order, radixScratch, 0, 32);
        scatter(radixScratch, order, BUCKETS, 40);
        scatter(order, radixScratch, 2 * BUCKETS, 48);
        scatter(radixScratch, order, 3 * BUCKETS, 56);
    }

    private void scatter(long[] source, long[] target, int base, int shift) {
        int start = 0;
        for (int bucket = base; bucket < base + BUCKETS; bucket++) {
            int count = histogram[bucket];
            histogram[bucket] = start;
            start += count;
        }
        for (int i = 0; i < size; i++) {
            long key = source[i];
            int bucket = base + ((int) (key >>> shift) & 0xff);
            target[histogram[bucket]++] = key;
        }
    }

    private void sort(int low, int high) {
        while (high - low + 1 > INSERTION_SORT_LIMIT) {
            int left = low;
            int right = high;
            long pivot = order[(low + high) >>> 1];
            while (left <= right) {
                while (order[left] < pivot) left++;
                while (order[right] > pivot) right--;
                if (left <= right) {
                    long value = order[left];
                    order[left] = order[right];
                    order[right] = value;
                    left++;
                    right--;
                }
            }
            // Recurse only on the smaller partition to bound stack use.
            if (right - low < high - left) {
                if (low < right) sort(low, right);
                low = left;
            } else {
                if (left < high) sort(left, high);
                high = right;
            }
        }
        for (int i = low + 1; i <= high; i++) {
            long key = order[i];
            int j = i;
            while (j > low && key < order[j - 1]) {
                order[j] = order[j - 1];
                j--;
            }
            order[j] = key;
        }
    }
}
