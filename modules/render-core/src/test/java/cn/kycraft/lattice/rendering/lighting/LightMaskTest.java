package cn.kycraft.lattice.rendering.lighting;

import org.junit.jupiter.api.Test;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

import static org.junit.jupiter.api.Assertions.*;

class LightMaskTest {
    @Test void solidAndEmptyVolumesKeepFullBounds() {
        assertArrayEquals(new float[] {-1, -1, -1, 1, 1, 1},
                LightMask.volume(2, (x, y, z) -> 1).bounds(), 1e-6f);
        assertArrayEquals(new float[] {-1, -1, -1, 1, 1, 1},
                LightMask.volume(2, (x, y, z) -> 0).bounds(), 1e-6f);
    }

    @Test void sparseVolumeBoundsDilateOneVoxelAroundTheSupport() {
        LightMask half = LightMask.volume(4, (x, y, z) -> z > .5 ? 1 : 0);
        // Non-zero voxels sit at z = 1 (index 3); dilation extends one voxel each side.
        assertArrayEquals(new float[] {-1, -1, 1f / 3, 1, 1, 1}, half.bounds(), 1e-6f);
        LightMask corner = LightMask.volume(4, (x, y, z) -> x < -.5 && y < -.5 && z < -.5 ? 1 : 0);
        assertArrayEquals(new float[] {-1, -1, -1, -1f / 3, -1f / 3, -1f / 3}, corner.bounds(), 1e-6f);
    }

    @Test void projectedMasksHaveNoBounds() {
        assertNull(LightMask.projected(4, (u, v) -> .5).bounds());
    }

    @Test void texelsCountTheTwoTexelHeaderPlusSamples() {
        assertEquals(2 + 4, LightMask.projected(4, (u, v) -> .5).texels());
        assertEquals(2 + 16, LightMask.volume(4, (x, y, z) -> 1).texels());
        assertEquals(2 + 65536, LightMask.volume(64, (x, y, z) -> 1).texels());
    }

    @Test void volumeHeaderWritesKindAndTightBounds() {
        ByteBuffer data = ByteBuffer.allocate(18 * 16).order(ByteOrder.nativeOrder());
        LightMask.volume(4, (x, y, z) -> z > .5 ? 1 : 0).write(data);
        assertEquals(18 * 16, data.position());
        assertEquals(4f, data.getFloat(0));
        assertEquals(0f, data.getFloat(4));
        assertEquals(-1f, data.getFloat(8));
        assertEquals(-1f, data.getFloat(12));
        assertEquals(1f / 3, data.getFloat(16));
        assertEquals(1f, data.getFloat(20));
        assertEquals(1f, data.getFloat(24));
        assertEquals(1f, data.getFloat(28));
    }

    @Test void projectedHeaderWritesKindAndZeroBounds() {
        ByteBuffer data = ByteBuffer.allocate(6 * 16).order(ByteOrder.nativeOrder());
        LightMask.projected(4, (u, v) -> .5).write(data);
        assertEquals(6 * 16, data.position());
        assertEquals(4f, data.getFloat(0));
        assertEquals(1f, data.getFloat(4));
        for (int i = 8; i < 32; i += 4) assertEquals(0f, data.getFloat(i));
        assertEquals(.5f, data.getFloat(32));
    }
}
