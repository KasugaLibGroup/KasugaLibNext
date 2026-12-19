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
        assertEquals(2 + 64 * 64 * 64 / 4, mask.texels());
        LightFrame volume = LightFrame.world(LightSource.volumetric(1, 2, 3).mask(mask)
                .intensity(21).medium(.2f, .1f).build());
        ByteBuffer data = pack(65_536, volume);
        assertEquals(96, data.remaining());
        assertEquals(21f, data.getFloat(28));
        assertEquals(0f, data.getFloat(68));
        assertEquals(.2f, data.getFloat(72));
        assertEquals(0, layout.maskTexels());
        data = pack(65_544, volume);
        assertEquals(6f, data.getFloat(68));
        assertEquals(64f, data.getFloat(96));
        assertEquals(65_538, layout.maskTexels());
        assertEquals(0f, pack(65_543, volume).getFloat(68));
    }

    @Test void texelFiveCarriesApertureAndSurfaceLighting() {
        LightFrame tuned = LightFrame.world(LightSource.spot(1, 2, 3).intensity(9)
                .baseRadius(1.25f).surfaceLighting(false).medium(.05f, .1f).build());
        ByteBuffer data = pack(6, tuned);
        assertEquals(1.25f, data.getFloat(80));
        assertEquals(0f, data.getFloat(84));
        LightFrame plain = LightFrame.world(LightSource.spot(4, 5, 6).intensity(9).build());
        data = pack(6, plain);
        assertEquals(0f, data.getFloat(80));
        assertEquals(1f, data.getFloat(84));
    }

    @Test void weatherAndGaussianProfileShareTheExistingSixTexelRecord() {
        var source = LightSource.spot(1, 2, 3).baseRadius(.4f).surfaceLighting(false)
                .medium(.001f, .4f).rainDensity(.004f).gaussianBeam(true).build();
        assertEquals(source, source.toBuilder().build());
        ByteBuffer data = pack(6, LightFrame.world(source));
        assertEquals(96, data.remaining());
        assertEquals(0, layout.maskTexels());
        assertEquals(.001f, data.getFloat(72));
        assertEquals(.4f, data.getFloat(80));
        assertEquals(0f, data.getFloat(84));
        assertEquals(1f, data.getFloat(88));
        assertEquals(.004f, data.getFloat(92));
    }

    @Test void fixedDensityFollowsMediumAndRainOnlyLightsCanScatter() {
        var plain = LightSource.spot(0, 0, 0).medium(.1f, 0).build();
        var changed = plain.toBuilder().medium(.2f, 0).build();
        ByteBuffer data = pack(6, LightFrame.world(changed));
        assertEquals(0f, data.getFloat(88));
        assertEquals(.2f, data.getFloat(92));
        var dry = LightSource.volumetric(0, 0, 0).medium(0, 0).build();
        assertFalse(dry.hasVolume());
        assertTrue(dry.toBuilder().rainDensity(.01f).build().hasVolume());
        assertThrows(IllegalArgumentException.class, () -> dry.toBuilder().gaussianBeam(true).build());
        for (float invalid : new float[]{-1, Float.NaN, Float.POSITIVE_INFINITY}) {
            assertThrows(IllegalArgumentException.class, () -> plain.toBuilder().rainDensity(invalid));
        }
    }

    @Test void distinctCarriageMasksCompeteOnlyForSpaceAfterAllLightRecords() {
        LightFrame a = LightFrame.world(LightSource.volumetric(0, 0, 0)
                .mask(LightMask.volume(64, (x, y, z) -> 1)).build());
        LightFrame b = LightFrame.world(LightSource.volumetric(10, 0, 0)
                .mask(LightMask.volume(64, (x, y, z) -> .5)).build());
        int limit = 3 * 6 + 65_538;
        ByteBuffer data = pack(limit, a, b, a);
        assertEquals(3, layout.count());
        assertEquals(18f, data.getFloat(68));
        assertEquals(0f, data.getFloat(96 + 68));
        assertEquals(18f, data.getFloat(192 + 68));
        assertEquals(1f, data.getFloat(20 * 16));
        data = pack(limit, b, a, a);
        assertEquals(.5f, data.getFloat(20 * 16));
        assertEquals(0f, data.getFloat(96 + 68));
        assertEquals(0f, data.getFloat(192 + 68));
        assertEquals(0f, pack(limit - 1, a, b, a).getFloat(68));
        assertEquals(0, layout.maskTexels());
    }

    @Test void sharedGridsUseOneAddressAndLargerMissesDoNotBlockSmallerGrids() {
        LightFrame a = spot(4), b = spot(6), c = spot(2);
        // Four records plus one 6-texel mask and one 3-texel mask.
        ByteBuffer data = pack(33, a, b, a, c);
        assertEquals(4, layout.count());
        assertEquals(9, layout.maskTexels());
        assertEquals(24f, data.getFloat(68));
        assertEquals(0f, data.getFloat(96 + 68));
        assertEquals(24f, data.getFloat(192 + 68));
        assertEquals(30f, data.getFloat(288 + 68));
        assertEquals(4f, data.getFloat(24 * 16));
        assertEquals(2f, data.getFloat(30 * 16));
        assertEquals(data, pack(33, a, b, a, c));
    }

    @Test void coneAndScatteringSurviveWhenOnlyRecordsFit() {
        LightFrame spot = spot(16);
        ByteBuffer data = pack(12, spot, spot);
        assertEquals(2, layout.count());
        assertEquals(0, layout.maskTexels());
        assertEquals((float) Math.tan(Math.toRadians(25)), data.getFloat(60));
        assertEquals(.05f, data.getFloat(72));
        assertEquals(0f, data.getFloat(68));
        assertEquals(96, pack(11, spot, spot).remaining());
        assertEquals(0, pack(5, spot).remaining());
    }

    private static LightFrame spot(int size) {
        return LightFrame.world(LightSource.spot(1, 2, 3).medium(.05f, .1f)
                .mask(LightMask.projected(size, (u, v) -> .5)).build());
    }
}
