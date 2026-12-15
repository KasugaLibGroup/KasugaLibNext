package cn.kycraft.lattice.rendering.output.mc;

import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import net.minecraft.core.SectionPos;
import net.minecraft.world.phys.AABB;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CameraBlockBoundsTest {
    @Test
    void movingOneColumnInvalidatesBothEdgesAndTheirMeshNeighbors() {
        AABB before = new AABB(-16, 4, 4, 32, 12, 12);
        AABB after = before.move(1, 0, 0);
        assertEquals(LongSet.of(section(-2, 0, 0), section(-1, 0, 0), section(1, 0, 0), section(2, 0, 0)),
                CameraBlockBounds.changedSections(before, after, 0, 0, 3, -4, 20));
    }

    @Test
    void fractionalMotionBetweenGridPointsKeepsMeshes() {
        AABB before = new AABB(-16.75, 4.25, 4.25, 32.25, 12.25, 12.25);
        assertTrue(CameraBlockBounds.changedSections(before, before.move(.25, .25, .25),
                0, 0, 3, -4, 20).isEmpty());
    }

    @Test
    void changeOutsideRenderWindowOnlyMattersWithinMeshPadding() {
        AABB before = new AABB(-1e10, -1e10, -1e10, 17, 1e10, 1e10);
        assertEquals(LongSet.of(section(0, 0, 0)),
                CameraBlockBounds.changedSections(before, null, 0, 0, 0, 0, 1));
        assertTrue(CameraBlockBounds.changedSections(before.move(1, 0, 0), null, 0, 0, 0, 0, 1).isEmpty());
    }

    @Test
    void disjointBoundsInvalidateTheTwoVolumesWithDiagonalNeighbors() {
        AABB before = new AABB(15, 15, 15, 16, 16, 16);
        AABB after = new AABB(-23, -23, -23, -22, -22, -22);
        LongSet sections = new LongOpenHashSet();
        sections.add(section(-2, -2, -2));
        for (int x = 0; x <= 1; x++) {
            for (int y = 0; y <= 1; y++) {
                for (int z = 0; z <= 1; z++) sections.add(section(x, y, z));
            }
        }
        assertEquals(sections, CameraBlockBounds.changedSections(before, after, 0, 0, 2, -2, 2));
    }

    private static long section(int x, int y, int z) {
        return SectionPos.asLong(x, y, z);
    }
}
