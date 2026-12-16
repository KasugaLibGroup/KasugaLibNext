package cn.kycraft.lattice.rendering.effect.particle;

import org.joml.Vector3f;

import java.util.Objects;

/**
 * Reusable CPU-side particle index sorter for conventional alpha blending.
 *
 * <p>The result is ordered from farthest to nearest relative to the camera. Storage grows only
 * when the particle count exceeds the previous high-water mark.</p>
 */
public final class ParticleDepthSorter {
    private static final int INSERTION_SORT_LIMIT = 13;

    private long[] order = new long[0];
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
        boolean ordered = true;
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
            ordered &= previous <= key;
            previous = key;
            order[index] = key;
        }
        inputOrdered = ordered;
        if (!ordered) sort(0, size - 1);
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
