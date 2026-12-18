package cn.kycraft.lattice.testkit;

/** Names a stable logical player action independently of its configured key. */
public enum LogicalKey {
    FORWARD,
    BACK,
    LEFT,
    RIGHT,
    JUMP,
    SNEAK,
    SPRINT,
    ATTACK,
    USE,
    PICK_BLOCK,
    DROP,
    INVENTORY,
    SWAP_OFFHAND,
    HOTBAR_1,
    HOTBAR_2,
    HOTBAR_3,
    HOTBAR_4,
    HOTBAR_5,
    HOTBAR_6,
    HOTBAR_7,
    HOTBAR_8,
    HOTBAR_9;

    /** Creates a dynamic binding resolved by options key name on each client operation. */
    public static LogicalBinding binding(String optionsKeyName) {
        if (optionsKeyName == null || optionsKeyName.isBlank()) throw new IllegalArgumentException("optionsKeyName must not be blank");
        return new LogicalBinding(optionsKeyName);
    }
}
