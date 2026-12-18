package cn.kycraft.lattice.rendering.models.uml.backend;

import java.util.Arrays;
import java.util.BitSet;

/** Independent readers can catch up after any number of skipped frames without consuming changes. */
public final class ElementChanges {
    // Cover two rotations of a three-slot upload ring. Eight masks cost at most
    // one extra byte per element (plus BitSet headers and word rounding).
    private static final int RECENT_BATCHES = 8;
    private final int size;
    // Static buffers see only full uploads and need no per-element timestamps.
    private long[] changedAt;
    private long version;
    private long fullVersion;
    private int lastSingle = -1;
    private BitSet[] recent;
    private int batchCount;

    public ElementChanges(int size) {
        if (size < 0) throw new NegativeArraySizeException();
        this.size = size;
    }

    public long version() { return version; }

    public void mark(int index) {
        if (index < 0 || index >= size) throw new IndexOutOfBoundsException(index);
        if (changedAt == null) changedAt = new long[size];
        changedAt[index] = ++version;
        lastSingle = index;
        batchCount = 0;
    }

    public void mark(BitSet indices) {
        int end = indices.length();
        if (end == 0) return;
        if (end > size) throw new IndexOutOfBoundsException(end - 1);
        int start = indices.nextSetBit(0);
        boolean contiguous = indices.nextClearBit(start) == end;
        long next = ++version;
        lastSingle = -1;
        if (contiguous && start == 0 && end == size) {
            // Preceding timestamps are irrelevant to any reader that has seen this reset.
            fullVersion = next;
            batchCount = 0;
            return;
        }

        if (changedAt == null) changedAt = new long[size];
        if (contiguous) {
            Arrays.fill(changedAt, start, end, next);
        } else {
            for (int i = start; i >= 0; i = indices.nextSetBit(i + 1)) changedAt[i] = next;
        }
        remember(indices);
    }

    private void remember(BitSet indices) {
        if (recent == null) recent = new BitSet[RECENT_BATCHES];
        int slot = (int) (version % RECENT_BATCHES);
        BitSet snapshot = recent[slot];
        if (snapshot == null) {
            snapshot = new BitSet(size);
            recent[slot] = snapshot;
        } else {
            snapshot.clear();
        }
        snapshot.or(indices);
        if (batchCount < RECENT_BATCHES) batchCount++;
    }

    /** Reuses the reader's bitset. Readers can skip arbitrarily many versions. */
    public long collectSince(long previous, BitSet destination) {
        destination.clear();
        if (previous >= version) return version;
        if (previous < fullVersion) {
            destination.set(0, size);
        } else if (previous == version - 1 && lastSingle >= 0) {
            destination.set(lastSingle);
        } else if (version - previous <= batchCount) {
            for (long v = version; v > previous; v--) destination.or(recent[(int) (v % RECENT_BATCHES)]);
        } else {
            for (int i = 0; i < size; i++) if (changedAt[i] > previous) destination.set(i);
        }
        return version;
    }
}
