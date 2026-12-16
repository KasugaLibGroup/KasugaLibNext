package cn.kycraft.lattice.testkit;

/** Topology-specific capability vocabulary; the legacy TestCapability/report-v1 vocabulary is unchanged. */
public enum ParticipantCapability {
    WORLD_TICK, SERVER_INTERACTION, PLAYER_STATE, PLAYER_MOVEMENT, SAVE_LOADING,
    SERVER_READ, CLIENT_RENDERING, CLIENT_INPUT, CLIENT_WORLD_READ, SERVER_FIXTURE_CONTROL, NETWORK_BARRIER
}
