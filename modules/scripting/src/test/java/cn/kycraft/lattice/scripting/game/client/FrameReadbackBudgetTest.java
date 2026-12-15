package cn.kycraft.lattice.scripting.game.client;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FrameReadbackBudgetTest {
    private static final int CAMERA_PIXELS = 1024 * 1024;
    private static final long QUARTER_SECOND = 250_000_000L;

    @Test
    void pacesSubscriptionsAcrossCameras() {
        FrameReadbackBudget budget = new FrameReadbackBudget();
        for (int i = 0; i < 8; i++) {
            long time = i * QUARTER_SECOND;
            assertTrue(budget.tryAcquire(time, CAMERA_PIXELS));
            assertFalse(budget.tryAcquire(time, CAMERA_PIXELS));
            assertFalse(budget.tryAcquire(time + QUARTER_SECOND - 1, CAMERA_PIXELS));
        }
    }

    @Test
    void countsMixedSizesInARollingSecond() {
        FrameReadbackBudget budget = new FrameReadbackBudget();
        long now = -90_000_000L;
        assertTrue(budget.tryAcquire(now, CAMERA_PIXELS));
        assertFalse(budget.tryAcquire(now + QUARTER_SECOND, FrameReadbackBudget.PIXELS_PER_SECOND));
        assertTrue(budget.tryAcquire(now + QUARTER_SECOND, 3 * CAMERA_PIXELS));
        assertFalse(budget.tryAcquire(now + 999_999_999L, 1));
        assertTrue(budget.tryAcquire(now + 1_000_000_000L, CAMERA_PIXELS));
    }
}
