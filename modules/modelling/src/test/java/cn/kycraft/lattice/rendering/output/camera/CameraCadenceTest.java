package cn.kycraft.lattice.rendering.output.camera;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class CameraCadenceTest {
    @Test void defaultRemainsFrameLockedAndLimitedViewsStaggerWithoutDrift() {
        CameraRenderSettings defaults = CameraRenderSettings.defaults();
        assertEquals(0, defaults.framesPerSecond());
        assertThrows(IllegalArgumentException.class, () -> defaults.withFrameRate(-1));
        CameraCadence first = new CameraCadence(0);
        CameraCadence second = new CameraCadence(1);
        assertTrue(first.due(1, 0));
        assertTrue(first.due(1, 0));
        int a = 0;
        int b = 0;
        for (long time = 0; time < 10_000_000_000L; time += 1_000_000) {
            boolean left = first.due(time, 30);
            boolean right = second.due(time, 30);
            assertFalse(left && right);
            if (left) a++;
            if (right) b++;
        }
        assertEquals(300, a);
        assertEquals(300, b);
        assertTrue(first.due(50_000_000_000L, 30));
        assertFalse(first.due(50_000_000_001L, 30));
        first.reset();
        assertTrue(first.due(50_000_000_002L, 30));
    }
}
