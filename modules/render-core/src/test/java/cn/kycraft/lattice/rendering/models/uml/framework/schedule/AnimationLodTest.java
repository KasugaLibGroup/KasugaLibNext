package cn.kycraft.lattice.rendering.models.uml.framework.schedule;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AnimationLodTest {
    @Test void distantViewsShareCadenceAndNearbyViewsVetoThrottling() {
        AnimationLod policy = new AnimationLod(16, 0.05f, 3);
        AnimationLod.Tracker tracker = new AnimationLod.Tracker();
        assertTrue(tracker.observe(10, policy, true));
        assertFalse(tracker.observe(11, policy, true));
        assertFalse(tracker.observe(11, policy, true));
        assertFalse(tracker.observe(12, policy, true));
        assertFalse(tracker.observe(12, policy, false));
        assertTrue(tracker.observe(13, policy, true));
        assertFalse(tracker.observe(14, policy, true));
        assertTrue(tracker.observe(16, policy, true));
    }
}
