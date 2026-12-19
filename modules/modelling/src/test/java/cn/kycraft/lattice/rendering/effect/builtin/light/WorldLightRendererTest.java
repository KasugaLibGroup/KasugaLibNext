package cn.kycraft.lattice.rendering.effect.builtin.light;

import cn.kycraft.lattice.rendering.lighting.LightBuffer;
import cn.kycraft.lattice.rendering.lighting.LightFrame;
import cn.kycraft.lattice.rendering.lighting.LightSource;
import java.util.List;
import org.junit.jupiter.api.Test;

import static cn.kycraft.lattice.rendering.effect.builtin.light.WorldLightRenderer.hasScattering;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WorldLightRendererTest {
    private static final LightFrame RAIN = LightFrame.world(LightSource.spot(0, 0, 0)
            .medium(0f, 0f).rainDensity(.2f).build());
    private static final LightFrame DRY = LightFrame.world(LightSource.volumetric(0, 0, 0)
            .medium(.1f, 0f).rainDensity(0f).build());

    @Test void weatherEndpointsAndTransitions() {
        assertFalse(hasScattering(List.of(RAIN), 1, 0f));
        assertTrue(hasScattering(List.of(RAIN), 1, .001f));
        assertTrue(hasScattering(List.of(RAIN), 1, 1f));
        assertTrue(hasScattering(List.of(DRY), 1, 0f));
        assertTrue(hasScattering(List.of(DRY), 1, .999f));
        assertFalse(hasScattering(List.of(DRY), 1, 1f));
        assertTrue(hasScattering(List.of(RAIN, DRY), 2, .5f));
    }

    @Test void firstPackedVolumeDeterminesWhetherToSplit() {
        List<LightFrame> lights = List.of(RAIN, DRY);
        LightBuffer.Layout layout = new LightBuffer.Layout();
        layout.prepare(lights, LightBuffer.RECORD_TEXELS);
        assertFalse(hasScattering(lights, layout.count(), 0f));
        layout.prepare(lights, 2 * LightBuffer.RECORD_TEXELS);
        assertTrue(hasScattering(lights, layout.count(), 0f));
    }

    @Test void constantMediumAndNonScatteringLights() {
        LightFrame point = LightFrame.world(LightSource.point(0, 0, 0).build());
        LightFrame area = LightFrame.world(LightSource.area(0, 0, 0, 1, 1).build());
        LightFrame off = LightFrame.world(RAIN.source().toBuilder().intensity(0f).build());
        assertFalse(hasScattering(List.of(point, area, off), 3, 1f));
        LightFrame fog = LightFrame.world(LightSource.volumetric(0, 0, 0).medium(.1f, 0f).build());
        assertTrue(hasScattering(List.of(fog), 1, 0f));
        assertTrue(hasScattering(List.of(fog), 1, 1f));
    }
}
