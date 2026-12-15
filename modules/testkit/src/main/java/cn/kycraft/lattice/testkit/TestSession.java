package cn.kycraft.lattice.testkit;

import java.time.Duration;

/** Runner-only phase synchronization over the game's testkit-mp/1 payload channel. */
public interface TestSession {
    void barrier(String id,Duration wallBudget) throws Exception;
}
