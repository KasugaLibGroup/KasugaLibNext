package cn.kycraft.lattice.rendering.output.mc;

import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import it.unimi.dsi.fastutil.longs.LongSets;
import net.minecraft.core.SectionPos;
import net.minecraft.world.phys.AABB;

import java.util.function.Consumer;

/** Half-open boxes on the integer block grid. */
record CameraBlockBounds(int minX, int minY, int minZ, int maxX, int maxY, int maxZ) {
    // Sodium's chunk build reads two blocks past the edge of each section.
    private static final int MESH_PADDING = 2;

    static LongSet changedSections(AABB previous, AABB next, int cameraX, int cameraZ, int radius,
                                   int minSection, int maxSection) {
        CameraBlockBounds view = new CameraBlockBounds(
                SectionPos.sectionToBlockCoord(cameraX - radius), SectionPos.sectionToBlockCoord(minSection),
                SectionPos.sectionToBlockCoord(cameraZ - radius), SectionPos.sectionToBlockCoord(cameraX + radius + 1),
                SectionPos.sectionToBlockCoord(maxSection), SectionPos.sectionToBlockCoord(cameraZ + radius + 1));
        CameraBlockBounds domain = new CameraBlockBounds(view.minX - MESH_PADDING, view.minY, view.minZ - MESH_PADDING,
                view.maxX + MESH_PADDING, view.maxY, view.maxZ + MESH_PADDING);
        CameraBlockBounds before = domain.clip(previous);
        CameraBlockBounds after = domain.clip(next);
        if (before.equals(after)) return LongSets.EMPTY_SET;
        LongSet sections = new LongOpenHashSet();
        Consumer<CameraBlockBounds> collect = box -> box.pad(MESH_PADDING).intersect(view).addSections(sections);
        before.subtract(after, collect);
        after.subtract(before, collect);
        return sections;
    }

    private CameraBlockBounds clip(AABB box) {
        if (box == null) return this;
        return new CameraBlockBounds(
                grid(box.minX, minX, maxX), grid(box.minY, minY, maxY), grid(box.minZ, minZ, maxZ),
                grid(box.maxX, minX, maxX), grid(box.maxY, minY, maxY), grid(box.maxZ, minZ, maxZ));
    }

    private static int grid(double boundary, int min, int max) {
        return (int) Math.clamp(Math.ceil(boundary), min, max);
    }

    private CameraBlockBounds pad(int blocks) {
        return new CameraBlockBounds(minX - blocks, minY - blocks, minZ - blocks,
                maxX + blocks, maxY + blocks, maxZ + blocks);
    }

    private CameraBlockBounds intersect(CameraBlockBounds other) {
        return new CameraBlockBounds(Math.max(minX, other.minX), Math.max(minY, other.minY), Math.max(minZ, other.minZ),
                Math.min(maxX, other.maxX), Math.min(maxY, other.maxY), Math.min(maxZ, other.maxZ));
    }

    private boolean empty() {
        return minX >= maxX || minY >= maxY || minZ >= maxZ;
    }

    private void subtract(CameraBlockBounds other, Consumer<CameraBlockBounds> collect) {
        if (empty()) return;
        CameraBlockBounds overlap = intersect(other);
        if (overlap.empty()) {
            collect.accept(this);
            return;
        }
        // Split the exterior into non-overlapping slabs, clipping each successive axis to the overlap.
        emit(collect, new CameraBlockBounds(minX, minY, minZ, overlap.minX, maxY, maxZ));
        emit(collect, new CameraBlockBounds(overlap.maxX, minY, minZ, maxX, maxY, maxZ));
        emit(collect, new CameraBlockBounds(overlap.minX, minY, minZ, overlap.maxX, overlap.minY, maxZ));
        emit(collect, new CameraBlockBounds(overlap.minX, overlap.maxY, minZ, overlap.maxX, maxY, maxZ));
        emit(collect, new CameraBlockBounds(overlap.minX, overlap.minY, minZ, overlap.maxX, overlap.maxY, overlap.minZ));
        emit(collect, new CameraBlockBounds(overlap.minX, overlap.minY, overlap.maxZ, overlap.maxX, overlap.maxY, maxZ));
    }

    private static void emit(Consumer<CameraBlockBounds> collect, CameraBlockBounds box) {
        if (!box.empty()) collect.accept(box);
    }

    private void addSections(LongSet sections) {
        if (empty()) return;
        for (int x = SectionPos.blockToSectionCoord(minX); x <= SectionPos.blockToSectionCoord(maxX - 1); x++) {
            for (int y = SectionPos.blockToSectionCoord(minY); y <= SectionPos.blockToSectionCoord(maxY - 1); y++) {
                for (int z = SectionPos.blockToSectionCoord(minZ); z <= SectionPos.blockToSectionCoord(maxZ - 1); z++) {
                    sections.add(SectionPos.asLong(x, y, z));
                }
            }
        }
    }
}
