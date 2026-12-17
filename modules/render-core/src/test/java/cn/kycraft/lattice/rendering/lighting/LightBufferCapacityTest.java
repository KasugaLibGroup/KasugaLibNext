package cn.kycraft.lattice.rendering.lighting;

import org.junit.jupiter.api.Test;

import java.nio.ByteBuffer;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class LightBufferCapacityTest {
    private final LightBuffer.Layout layout = new LightBuffer.Layout();

    private ByteBuffer pack(int limit, LightFrame... lights) {
        List<LightFrame> frames = List.of(lights);
        int bytes = layout.prepare(frames, limit);
        assertTrue(bytes <= limit * 16);
        ByteBuffer output = ByteBuffer.allocate(bytes);
        layout.write(output, frames, 0, 0, 0);
        assertEquals(bytes, output.position());
        return output.flip();
    }

    @Test void maximumVolumeRetainsItsLightAtMinimumCapacity() {
        LightMask mask = LightMask.volume(64, (x, y, z) -> 1);
        assertEquals(65_537, mask.texels());
        LightFrame volume = LightFrame.world(LightSource.volumetric(1, 2, 3).mask(mask)
                .intensity(21).medium(.2f, .1f).build());
        ByteBuffer data = pack(65_536, volume);
        assertEquals(80, data.remaining());
        assertEquals(21f, data.getFloat(28));
        assertEquals(0f, data.getFloat(68));
        assertEquals(.2f, data.getFloat(72));
        assertEquals(0, layout.maskTexels());
        data = pack(65_542, volume);
        assertEquals(5f, data.getFloat(68));
        assertEquals(64f, data.getFloat(80));
        assertEquals(65_537, layout.maskTexels());
        assertEquals(0f, pack(65_541, volume).getFloat(68));
    }

    @Test void distinctCarriageMasksCompeteOnlyForSpaceAfterAllLightRecords() {
        LightFrame a = LightFrame.world(LightSource.volumetric(0, 0, 0)
                .mask(LightMask.volume(64, (x, y, z) -> 1)).build());
        LightFrame b = LightFrame.world(LightSource.volumetric(10, 0, 0)
                .mask(LightMask.volume(64, (x, y, z) -> .5)).build());
        int limit = 3 * 5 + 65_537;
        ByteBuffer data = pack(limit, a, b, a);
        assertEquals(3, layout.count());
        assertEquals(15f, data.getFloat(68));
        assertEquals(0f, data.getFloat(80 + 68));
        assertEquals(15f, data.getFloat(160 + 68));
        assertEquals(1f, data.getFloat(16 * 16));
        data = pack(limit, b, a, a);
        assertEquals(.5f, data.getFloat(16 * 16));
        assertEquals(0f, data.getFloat(80 + 68));
        assertEquals(0f, data.getFloat(160 + 68));
        assertEquals(0f, pack(limit - 1, a, b, a).getFloat(68));
        assertEquals(0, layout.maskTexels());
    }

    @Test void sharedGridsUseOneAddressAndLargerMissesDoNotBlockSmallerGrids() {
        LightFrame a = spot(4), b = spot(6), c = spot(2);
        // Four records plus one 5-texel mask and one 2-texel mask.
        ByteBuffer data = pack(27, a, b, a, c);
        assertEquals(4, layout.count());
        assertEquals(7, layout.maskTexels());
        assertEquals(20f, data.getFloat(68));
        assertEquals(0f, data.getFloat(80 + 68));
        assertEquals(20f, data.getFloat(160 + 68));
        assertEquals(25f, data.getFloat(240 + 68));
        assertEquals(4f, data.getFloat(20 * 16));
        assertEquals(2f, data.getFloat(25 * 16));
        assertEquals(data, pack(27, a, b, a, c));
    }

    @Test void coneAndScatteringSurviveWhenOnlyRecordsFit() {
        LightFrame spot = spot(16);
        ByteBuffer data = pack(10, spot, spot);
        assertEquals(2, layout.count());
        assertEquals(0, layout.maskTexels());
        assertEquals((float) Math.tan(Math.toRadians(25)), data.getFloat(60));
        assertEquals(.05f, data.getFloat(72));
        assertEquals(0f, data.getFloat(68));
        assertEquals(80, pack(9, spot, spot).remaining());
        assertEquals(0, pack(4, spot).remaining());
    }

    private static LightFrame spot(int size) {
        return LightFrame.world(LightSource.spot(1, 2, 3).medium(.05f, .1f)
                .mask(LightMask.projected(size, (u, v) -> .5)).build());
    }
}
