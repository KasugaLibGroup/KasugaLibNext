package lib.kasuga.testkit;

/** Provides managed actions and immutable state reads for the current player. */
public final class TestPlayer {
    /** Creates a lazy facade owned by the test executor. */
    TestPlayer() {
        throw new UnsupportedOperationException();
    }

    /** Teleports the player and waits for confirmation of the resulting position. */
    @RequiresCapability({TestCapability.PLAYER_MOVEMENT, TestCapability.WORLD_TICK})
    public void teleportTo(Vec3 pos) {
        throw new UnsupportedOperationException();
    }

    /** Moves the player in the specified direction through client input. */
    @RequiresCapability({TestCapability.WORLD_TICK, TestCapability.PLAYER_STATE, TestCapability.CLIENT_INPUT})
    public void moveToward(Vec3 direction) {
        throw new UnsupportedOperationException();
    }

    /** Stops movement through client input. */
    @RequiresCapability({TestCapability.PLAYER_STATE, TestCapability.CLIENT_INPUT})
    public void stopMoving() {
        throw new UnsupportedOperationException();
    }

    /** Turns the player to face the specified block position. */
    @RequiresCapability(TestCapability.PLAYER_STATE)
    public void lookAt(BlockPos pos) {
        throw new UnsupportedOperationException();
    }

    /** Uses the selected main-hand item on the specified block position. */
    @RequiresCapability(TestCapability.SERVER_INTERACTION)
    public void useItemOn(BlockPos pos) {
        throw new UnsupportedOperationException();
    }

    /** Uses the selected main-hand item. */
    @RequiresCapability(TestCapability.SERVER_INTERACTION)
    public void useItem() {
        throw new UnsupportedOperationException();
    }

    /** Attacks the uniquely identified entity reference. */
    @RequiresCapability(TestCapability.SERVER_INTERACTION)
    public void attack(EntityRef entity) {
        throw new UnsupportedOperationException();
    }

    /** Breaks the block at the specified position immediately. */
    @RequiresCapability(TestCapability.SERVER_INTERACTION)
    public void breakBlock(BlockPos pos) {
        throw new UnsupportedOperationException();
    }

    /** Interacts with the uniquely identified entity reference. */
    @RequiresCapability(TestCapability.SERVER_INTERACTION)
    public void interactEntity(EntityRef entity) {
        throw new UnsupportedOperationException();
    }

    /** Jumps through client input. */
    @RequiresCapability({TestCapability.WORLD_TICK, TestCapability.PLAYER_STATE, TestCapability.CLIENT_INPUT})
    public void jump() {
        throw new UnsupportedOperationException();
    }

    /** Enables or disables sneaking through client input. */
    @RequiresCapability({TestCapability.PLAYER_STATE, TestCapability.CLIENT_INPUT})
    public void sneak(boolean enabled) {
        throw new UnsupportedOperationException();
    }

    /** Enables or disables sprinting through client input. */
    @RequiresCapability({TestCapability.PLAYER_STATE, TestCapability.CLIENT_INPUT})
    public void sprint(boolean enabled) {
        throw new UnsupportedOperationException();
    }

    /** Enables or disables repeated jumping through client input. */
    @RequiresCapability({TestCapability.WORLD_TICK, TestCapability.PLAYER_STATE, TestCapability.CLIENT_INPUT})
    public void jumpRepeatedly(boolean enabled) {
        throw new UnsupportedOperationException();
    }

    /** Inserts the requested item stack into an empty hotbar slot and returns that slot. */
    @RequiresCapability(TestCapability.PLAYER_STATE)
    public int getItem(ItemId item, int count) {
        throw new UnsupportedOperationException();
    }

    /** Selects the specified hotbar slot. */
    @RequiresCapability(TestCapability.PLAYER_STATE)
    public void selectSlot(int index) {
        throw new UnsupportedOperationException();
    }

    /** Drops the selected item or its whole stack. */
    @RequiresCapability(TestCapability.SERVER_INTERACTION)
    public void drop(boolean wholeStack) {
        throw new UnsupportedOperationException();
    }

    /** Returns the current server-received player position. */
    @RequiresCapability(TestCapability.PLAYER_STATE)
    public Vec3 selfPos() {
        throw new UnsupportedOperationException();
    }

    /** Returns the current server-side player eye position. */
    @RequiresCapability(TestCapability.PLAYER_STATE)
    public Vec3 selfEyePos() {
        throw new UnsupportedOperationException();
    }

    /** Returns the current player yaw and pitch. */
    @RequiresCapability(TestCapability.PLAYER_STATE)
    public PlayerRotation selfRotation() {
        throw new UnsupportedOperationException();
    }

    /** Returns the version-one immutable player snapshot. */
    @RequiresCapability(TestCapability.PLAYER_STATE)
    public PlayerSnapshot selfSnapshot() {
        throw new UnsupportedOperationException();
    }
}
