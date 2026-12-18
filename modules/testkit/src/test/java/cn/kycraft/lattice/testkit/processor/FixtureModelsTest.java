package cn.kycraft.lattice.testkit.processor;

import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class FixtureModelsTest {
  @Test void validationStageTextUsesStableLowerCaseNames() {
    FixtureModels.ValidationException preflight = new FixtureModels.ValidationException(
        "home", FixtureModels.ValidationStage.PREFLIGHT, "valid", "bad", "hash mismatch");
    FixtureModels.ValidationException ready = new FixtureModels.ValidationException(
        "home", FixtureModels.ValidationStage.WORLD_READY, "loaded", "missing", "metadata mismatch");
    assertTrue(preflight.getMessage().contains("stage=preflight"));
    assertTrue(ready.getMessage().contains("stage=world-ready"));
  }
}
