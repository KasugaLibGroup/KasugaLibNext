package cn.kycraft.lattice.rendering.models.uml.backend;
import java.util.BitSet;
import java.util.Random;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class ElementChangesTest {
    @Test void independentReadersRetainChangesAcrossRepeatedWritesAndLongAbsences() {
        var changes = new ElementChanges(4);
        var first = new BitSet(); var late = new BitSet();
        changes.mark(1); long version = changes.collectSince(0,first);
        for (int i=0;i<1000;i++) changes.mark(2);
        changes.mark(3);
        changes.collectSince(version,first); changes.collectSince(0,late);
        assertEquals(BitSet.valueOf(new long[]{12}),first);
        assertEquals(BitSet.valueOf(new long[]{14}),late);
        changes.collectSince(changes.version(),late); assertTrue(late.isEmpty());
    }

    @Test void mixedUpdatesMatchIndependentReadersAcrossRingWraps() {
        int size = 259;
        ElementChanges changes = new ElementChanges(size);
        BitSet input = new BitSet(size);
        BitSet output = new BitSet(size);
        Random random = new Random(124);
        int[] intervals = {1, 2, 3, 4, 8, 9, 17, 211};
        long[] versions = new long[intervals.length];
        BitSet[] expected = new BitSet[intervals.length];
        for (int i = 0; i < expected.length; i++) expected[i] = new BitSet(size);

        long version = 0;
        for (int step = 1; step <= 2000; step++) {
            input.clear();
            if (step % 37 == 0) {
                input.set(0, size);
                changes.mark(input);
            } else if (step % 23 == 0) {
                for (int i = 0; i < size; i += 2) input.set(i);
                changes.mark(input);
            } else if (step % 13 == 0) {
                input.set(31, size);
                changes.mark(input);
            } else if (step % 11 == 0) {
                int index = random.nextInt(size);
                input.set(index);
                changes.mark(index);
            } else {
                int count = random.nextInt(12);
                for (int i = 0; i < count; i++) input.set(random.nextInt(size));
                changes.mark(input);
            }
            if (!input.isEmpty()) version++;
            for (BitSet pending : expected) pending.or(input);
            input.clear(); // Callers reuse the source buffer immediately after mark.
            for (int i = 0; i < intervals.length; i++) {
                if (step % intervals[i] != 0) continue;
                versions[i] = changes.collectSince(versions[i], output);
                assertEquals(version, versions[i]);
                assertEquals(expected[i], output);
                expected[i].clear();
            }
        }
    }

    @Test void invalidWritesLeavePublishedVersionAndSnapshotIntact() {
        ElementChanges changes = new ElementChanges(65);
        BitSet bits = new BitSet();
        bits.set(64);
        changes.mark(bits);
        bits.set(65);
        assertThrows(IndexOutOfBoundsException.class, () -> changes.mark(bits));
        assertThrows(IndexOutOfBoundsException.class, () -> changes.mark(-1));
        assertEquals(1, changes.collectSince(0, bits));
        assertEquals(1, bits.cardinality());
        assertTrue(bits.get(64));
    }

    @Test void fullUploadNeedsNoPriorSparseWritesAndResetsOldHistory() {
        ElementChanges changes = new ElementChanges(129);
        BitSet bits = new BitSet();
        bits.set(0, 129);
        changes.mark(bits);
        long first = changes.collectSince(0, bits);
        assertEquals(129, bits.cardinality());
        changes.mark(64);
        changes.mark(bits);
        long reset = changes.version();
        for (int i = 0; i < 20; i++) {
            bits.clear();
            bits.set(i);
            changes.mark(bits);
        }
        changes.collectSince(first, bits);
        assertEquals(129, bits.cardinality());
        changes.collectSince(reset, bits);
        assertEquals(20, bits.cardinality());
        assertEquals(20, bits.nextClearBit(0));
    }

    @Test void rangesAndEmptyBatchesPreserveVersionBoundaries() {
        ElementChanges changes = new ElementChanges(130);
        BitSet bits = new BitSet();
        bits.set(63, 130);
        changes.mark(bits);
        bits.clear();
        changes.mark(bits);
        assertEquals(1, changes.version());
        for (int i = 0; i < 8; i++) {
            bits.clear();
            bits.set(i, i + 3);
            changes.mark(bits);
        }
        changes.collectSince(1, bits);
        assertEquals(10, bits.cardinality());
        assertEquals(10, bits.nextClearBit(0));
        changes.collectSince(0, bits);
        assertEquals(77, bits.cardinality());
        assertEquals(130, bits.nextClearBit(63));
        changes.collectSince(changes.version(), bits);
        assertTrue(bits.isEmpty());
    }
}
