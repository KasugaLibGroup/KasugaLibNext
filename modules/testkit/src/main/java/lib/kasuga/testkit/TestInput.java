package lib.kasuga.testkit;

/** Provides managed logical-key, mouse-button, and camera input operations. */
public final class TestInput {
    /** Creates a client-only facade owned by the test executor. */
    TestInput() {
        throw new UnsupportedOperationException();
    }

    /** Taps the current binding of a logical key for one client frame. */
    @RequiresCapability(TestCapability.CLIENT_INPUT)
    public void tap(LogicalKey key) {
        throw new UnsupportedOperationException();
    }

    /** Holds the current binding of a logical key for the requested ticks. */
    @RequiresCapability({TestCapability.CLIENT_INPUT, TestCapability.WORLD_TICK})
    public void hold(LogicalKey key, int ticks) {
        throw new UnsupportedOperationException();
    }

    /** Releases the current binding of a logical key. */
    @RequiresCapability(TestCapability.CLIENT_INPUT)
    public void release(LogicalKey key) {
        throw new UnsupportedOperationException();
    }

    /** Taps the specified mouse button for one client frame. */
    @RequiresCapability(TestCapability.CLIENT_INPUT)
    public void click(MouseButton button) {
        throw new UnsupportedOperationException();
    }

    /** Holds the specified mouse button for the requested ticks. */
    @RequiresCapability({TestCapability.CLIENT_INPUT, TestCapability.WORLD_TICK})
    public void hold(MouseButton button, int ticks) {
        throw new UnsupportedOperationException();
    }

    /** Releases the specified mouse button. */
    @RequiresCapability(TestCapability.CLIENT_INPUT)
    public void release(MouseButton button) {
        throw new UnsupportedOperationException();
    }

    /** Moves the client mouse by the requested pixel delta. */
    @RequiresCapability(TestCapability.CLIENT_INPUT)
    public void moveMouse(int dxPixels, int dyPixels) {
        throw new UnsupportedOperationException();
    }

    /** Taps a dynamically resolved logical binding for one client frame. */
    @RequiresCapability(TestCapability.CLIENT_INPUT)
    public void tap(LogicalBinding binding) {
        throw new UnsupportedOperationException();
    }

    /** Holds a dynamically resolved logical binding for the requested ticks. */
    @RequiresCapability({TestCapability.CLIENT_INPUT, TestCapability.WORLD_TICK})
    public void hold(LogicalBinding binding, int ticks) {
        throw new UnsupportedOperationException();
    }

    /** Releases a dynamically resolved logical binding. */
    @RequiresCapability(TestCapability.CLIENT_INPUT)
    public void release(LogicalBinding binding) {
        throw new UnsupportedOperationException();
    }
}
