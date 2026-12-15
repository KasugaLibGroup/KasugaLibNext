package cn.kycraft.lattice.testkit;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;
import java.util.HashSet;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.*;

final class ClientInputSemanticsTest {
    @Test
    void logicalNamesResolveThroughKeyMappingsIncludingHotbarAndCustomBindingsAfterRemap() {
        FakeKeyMapping forward = new FakeKeyMapping("key.forward", 87);
        FakeKeyMapping jump = new FakeKeyMapping("key.jump", 32);
        FakeKeyMapping hotbarOne = new FakeKeyMapping("key.hotbar.1", 49);
        FakeKeyMapping custom = new FakeKeyMapping("mod.custom_action", 67);
        List<FakeKeyMapping> mappings = List.of(forward, jump, hotbarOne, custom);
        assertEquals("key.forward", ClientInputBindings.name(LogicalKey.FORWARD));
        assertEquals("key.hotbar.1", ClientInputBindings.name(LogicalKey.HOTBAR_1));
        assertSame(forward, ClientInputBindings.resolve(mappings, "key.forward", FakeKeyMapping::getName));
        assertSame(hotbarOne, ClientInputBindings.resolve(mappings, ClientInputBindings.name(LogicalKey.HOTBAR_1), FakeKeyMapping::getName));
        assertSame(custom, ClientInputBindings.resolve(mappings, LogicalKey.binding("mod.custom_action").optionsKeyName(), FakeKeyMapping::getName));

        jump.physicalKey = 74; // Remapping changes the physical key, never the logical getName().
        assertSame(jump, ClientInputBindings.resolve(mappings, "key.jump", FakeKeyMapping::getName));
        assertEquals(74, jump.physicalKey);
        assertThrows(TestFailure.class, () -> ClientInputBindings.resolve(mappings, "key.not_registered", FakeKeyMapping::getName));

        custom.setDown(true);
        Set<String> held = new HashSet<>(List.of("mod.custom_action"));
        ClientInputBindings.release(mappings, held, FakeKeyMapping::getName, mapping -> mapping.setDown(false));
        assertFalse(custom.down, "closing the managed input path must release custom logical bindings too");
        assertTrue(held.isEmpty());
    }

    @Test
    void holdGeneratesOneInitialActionClickAndPositiveXUsesLeftImpulse() {
        FakeKeyMapping action = new FakeKeyMapping("key.attack", 333);
        AtomicBoolean firstTick = new AtomicBoolean(true);
        ClientInputBindings.holdTick(firstTick, () -> action.setDown(true), action::click);
        assertTrue(action.down);
        assertEquals(1, action.clicks, "a held action binding needs its first click edge");
        ClientInputBindings.holdTick(firstTick, () -> action.setDown(true), action::click);
        assertEquals(1, action.clicks, "continued hold ticks must not create extra click edges");

        ClientInputVector positiveX = ClientInputVector.forDirection(new Vec3(1, 0, 0), 0);
        assertTrue(positiveX.left());
        assertFalse(positiveX.right());
        ClientInputVector negativeX = ClientInputVector.forDirection(new Vec3(-1, 0, 0), 0);
        assertFalse(negativeX.left());
        assertTrue(negativeX.right());
    }

    private static final class FakeKeyMapping {
        private final String name;
        private int physicalKey;
        private boolean down;
        private int clicks;
        private FakeKeyMapping(String name, int physicalKey) { this.name = name; this.physicalKey = physicalKey; }
        String getName() { return name; }
        void setDown(boolean value) { down = value; }
        void click() { clicks++; }
    }
}
