package cn.kycraft.lattice.testkit;

/** Names a test operation capability that a backend may provide. */
public enum TestCapability {
    WORLD_TICK,
    SERVER_INTERACTION,
    PLAYER_STATE,
    PLAYER_MOVEMENT,
    SAVE_LOADING,
    SERVER_READ,
    CLIENT_RENDERING,
    CLIENT_INPUT,
    CLIENT_SETTINGS,
    RESOURCE_RELOAD,
    SHADERS
}
