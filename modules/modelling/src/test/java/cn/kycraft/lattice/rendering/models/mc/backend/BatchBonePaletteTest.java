package cn.kycraft.lattice.rendering.models.mc.backend;

import cn.kycraft.lattice.rendering.models.mc.backend.transform.BoneTransformTBO;
import cn.kycraft.lattice.rendering.models.uml.backend.BonePalettePacker;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ModelInstance;
import cn.kycraft.lattice.rendering.models.uml.dynamic.SkeletonInstance;
import cn.kycraft.lattice.rendering.models.uml.framework.buffer.UploadDevice;
import cn.kycraft.lattice.rendering.models.uml.framework.buffer.UploadRing;
import cn.kycraft.lattice.rendering.models.uml.math.Transform;
import cn.kycraft.lattice.rendering.models.uml.structure.Model;
import cn.kycraft.lattice.rendering.models.uml.structure.basic.Mesh;
import cn.kycraft.lattice.rendering.models.uml.structure.basic.Vertex;
import cn.kycraft.lattice.rendering.models.uml.structure.material.MaterialSet;
import cn.kycraft.lattice.rendering.models.uml.structure.skeleton.Anchor;
import cn.kycraft.lattice.rendering.models.uml.structure.skeleton.Bone;
import cn.kycraft.lattice.rendering.models.uml.structure.skeleton.Skeleton;
import cn.kycraft.lattice.rendering.models.uml.util.MeshMode;
import org.junit.jupiter.api.Test;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class BatchBonePaletteTest {
    private static final int STRIDE = BonePalettePacker.FLOATS_PER_BONE * Float.BYTES;
    private static final BatchBonePalette.Item CPU = () -> null;

    @Test void identicalReevaluationsAdvanceVersionsWithoutRewritingTheTexture() throws Exception {
        try (Actor a = new Actor(1); Actor b = new Actor(1); Draw draw = new Draw()) {
            List<Actor> items = List.of(a, b, a);
            a.pose(2);
            draw.check(items, false);
            a.pose(2);
            a.data().position(2).limit(7);
            draw.check(items, false);
            assertEquals(1, draw.ring.stats().uploads());
            draw.check(items, false);
            assertEquals(4, a.reads, "do not re-read an acknowledged version");
            assertEquals(2, a.data().position());
            assertEquals(7, a.data().limit());
            a.pose(2);
            b.pose(3);
            draw.check(items, false);
            assertEquals(BitSet.valueOf(new long[]{2}), draw.dirty);
            a.pose(2);
            a.data().put(1, -0f);
            draw.check(items, false);
            assertEquals(BitSet.valueOf(new long[]{5}), draw.dirty);
            assertEquals(3, draw.ring.stats().uploads());
            draw.check(items, true);
            assertEquals(4, draw.ring.stats().uploads());
        }
    }

    @Test void repeatedActorsPatchEveryOccurrenceWithoutTouchingNeighbours() throws Exception {
        try (var a = new Actor(2); var b = new Actor(3); var draw = new Draw()) {
            var items = List.of(a, CPU, b, a);
            draw.check(items, false);
            assertEquals(2, a.reads);
            assertEquals(1, b.reads);
            draw.check(items, false);
            assertEquals(1, draw.ring.stats().uploads());
            a.pose(1);
            a.pose(2); // This view skipped a pose consumed by another view.
            a.data().position(2).limit(7);
            draw.check(items, false);
            assertEquals(BitSet.valueOf(new long[]{0b1100011}), draw.dirty);
            assertEquals(4, a.reads);
            assertEquals(1, b.reads);
            assertEquals(2, a.data().position());
            assertEquals(7, a.data().limit());
        }
    }

    @Test void sameSizeReordersAndChangedLayoutsResetAllSlotHistories() throws Exception {
        try (var a = new Actor(2); var b = new Actor(3); var c = new Actor(2); var draw = new Draw()) {
            a.pose(1); b.pose(2); c.pose(3);
            draw.check(List.of(a, b), false);
            draw.check(List.of(c, b), false); // Same count and version, different source.
            assertNull(draw.dirty);
            draw.check(List.of(b, c), false);
            assertNull(draw.dirty);
            for (int i = 0; i < 4; i++) {
                b.pose(4 + i);
                draw.check(List.of(b, c), false);
            }
            draw.check(List.of(b, c), true);
            assertNull(draw.dirty);
            draw.check(List.of(CPU, a), false);
            draw.check(List.of(CPU), false);
            draw.check(List.of(a, b, c), false);
            b.close();
            draw.check(List.of(a, b, c), false);
            assertFalse(draw.palette.hasPalette(1));
            assertEquals(2, draw.palette.offset(2));
        }
    }

    @Test void failedSparseWriteCannotPublishVersionsOrReusePartiallyWrittenData() throws Exception {
        try (var a = new Actor(1); var b = new Actor(2); var draw = new Draw()) {
            var items = List.of(a, b);
            for (int i = 0; i < 3; i++) {
                b.pose(i);
                draw.check(items, false);
            }
            b.pose(5);
            draw.fail = true;
            assertThrows(IllegalStateException.class, () -> draw.check(items, false));
            draw.fail = false;
            draw.check(items, false); // Same versions as failed attempt, must retry both.
            assertNull(draw.dirty);
            assertEquals(2, a.reads);
            assertEquals(5, b.reads);
            assertEquals(4, draw.ring.stats().uploads());
        }
    }

    @Test void readySlotsCatchUpIndependentlyAndBusySlotsReceiveFullSnapshots() throws Exception {
        var actors = new ArrayList<Actor>();
        try (var draw = new Draw()) {
            for (int i = 0; i < 64; i++) actors.add(new Actor(64));
            int actorBytes = 64 * STRIDE;
            for (int i = 1; i <= 3; i++) {
                actors.getFirst().pose(i);
                draw.check(actors, false);
            }
            long before = draw.ring.stats().bytesUploaded();
            for (int i = 0; i < 32; i++) {
                actors.getFirst().pose(4 + i);
                draw.check(actors, false);
            }
            assertEquals(32L * actorBytes, draw.ring.stats().bytesUploaded() - before);
            before = draw.ring.stats().bytesUploaded();
            for (int i = 1; i <= 32; i++) {
                actors.get(i).pose(i);
                draw.check(actors, false);
            }
            assertEquals((2L + 31 * 3) * actorBytes, draw.ring.stats().bytesUploaded() - before);
            assertEquals(64 + 2 + 32 + 32, actors.stream().mapToInt(a -> a.reads).sum());
            for (Actor actor : actors) actor.pose(50);
            draw.check(actors, false);
            assertEquals(4096, draw.dirty.cardinality());
            draw.busy = true;
            before = draw.ring.stats().bytesUploaded();
            actors.getLast().pose(51);
            draw.check(actors, false);
            assertEquals(1, draw.ring.stats().busyOrphans());
            assertEquals(64L * actorBytes, draw.ring.stats().bytesUploaded() - before);
        } finally {
            for (Actor actor : actors) actor.close();
        }
    }

    private static final class Actor extends BoneTransformTBO implements BatchBonePalette.Item {
        int reads;
        Actor(int count) { super(skeleton(count)); }
        @Override public BoneTransformTBO bones() { return this; }
        @Override public FloatBuffer getUploadCache() { reads++; return data(); }
        FloatBuffer data() { return super.getUploadCache(); }
        void pose(float x) {
            getSkeleton().transformRoot(new Transform().translate(x, 0, 0));
            getSkeleton().updateTransform();
            updateForVersion();
        }
        @Override public void close() throws Exception {
            super.close();
            getSkeleton().getModelInstance().close();
        }
        private static SkeletonInstance skeleton(int count) {
            Bone[] bones = new Bone[count];
            for (int i = 0; i < count; i++) bones[i] = new Bone("b" + i, new Transform(), null);
            for (int i = 1; i < count; i++) {
                bones[i].setParent(bones[i - 1]);
                bones[i - 1].setChildren(new Bone[]{bones[i]});
            }
            bones[count - 1].setChildren(new Bone[0]);
            Skeleton skeleton = new Skeleton(bones, bones[0], new Anchor[0], null, new Transform());
            Model model = new Model(new Vertex[0], new Mesh[0], bones, skeleton,
                    new MaterialSet(List.of(), List.of()), MeshMode.TRIANGLES, null, null);
            return new ModelInstance(model, null, null, null, null, null).getSkeletonInstance();
        }
    }

    /** Real per-slot history and orphan handling; only the underlying device is simulated. */
    private static final class Draw implements UploadDevice, AutoCloseable {
        final UploadRing ring = new UploadRing(3, this);
        final BatchBonePalette palette = new BatchBonePalette(this::upload);
        final ByteBuffer[] storage = new ByteBuffer[4];
        BitSet dirty;
        boolean fail, busy;
        int created;

        int upload(ByteBuffer snapshot, BitSet dirty, int stride) {
            assertEquals(STRIDE, stride);
            this.dirty = dirty == null ? null : (BitSet) dirty.clone();
            return ring.upload(snapshot, dirty, stride, 0, false);
        }

        void check(List<? extends BatchBonePalette.Item> items, boolean force) {
            int id = palette.update(items, force);
            FloatBuffer actual = storage[id].asFloatBuffer();
            int bones = 0;
            for (int i = 0; i < items.size(); i++) {
                assertEquals(bones, palette.offset(i));
                Actor actor = (Actor) items.get(i).bones();
                boolean active = actor != null && actor.isValid();
                assertEquals(active, palette.hasPalette(i));
                if (active) {
                    FloatBuffer expected = actor.data().duplicate().clear();
                    assertEquals(-1, expected.mismatch(actual.slice(bones * STRIDE / 4, expected.remaining())));
                    bones += actor.getBoneCount();
                }
            }
            ring.markSubmitted();
        }

        @Override public int createBuffer() { return ++created; }
        @Override public void deleteBuffer(int id) { storage[id] = null; }
        @Override public long fence() { return 1; }
        @Override public boolean ready(long fence) { return !busy; }
        @Override public void deleteFence(long fence) {}
        @Override public void allocate(int id, int bytes) {
            storage[id] = ByteBuffer.allocate(bytes).order(ByteOrder.nativeOrder());
        }
        @Override public void write(int id, ByteBuffer data, BitSet updates, int stride, int gap) {
            assertEquals(0, gap);
            for (int start = updates.nextSetBit(0); start >= 0;) {
                int end = updates.nextClearBit(start);
                storage[id].put(start * stride, data, start * stride, (end - start) * stride);
                if (fail) throw new IllegalStateException("device write failed");
                start = updates.nextSetBit(end);
            }
            assertEquals(-1, data.mismatch(storage[id].slice(0, data.remaining())));
        }
        @Override public void close() { palette.close(); ring.close(); }
    }
}
