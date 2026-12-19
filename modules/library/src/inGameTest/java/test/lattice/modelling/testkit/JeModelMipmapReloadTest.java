package test.lattice.modelling.testkit;

import cn.kycraft.lattice.testkit.ExecutionEnvironment;
import cn.kycraft.lattice.testkit.LatticeTest;
import cn.kycraft.lattice.testkit.LatticeTestCase;
import cn.kycraft.lattice.testkit.SaveRef;
import cn.kycraft.lattice.testkit.TestCapability;
import cn.kycraft.lattice.testkit.TestContext;

/**
 * Regression for the JE model loader caching bug: changing the Mipmap level triggers a resource
 * reload, after which a remounted JE {@code .json} model must still resolve its atlas sprite
 * (previously {@code JEModelLoader} returned the cached model, the texture was never re-registered
 * and {@code FlatModelData.setMaterialUvBounds} threw a NullPointerException).
 */
@LatticeTest(
        id = "je-model-mipmap-reload",
        tags = {"modelling", "reload"},
        fixtureId = "vanilla-flat-v1",
        backends = {ExecutionEnvironment.HEADLESS_CLIENT, ExecutionEnvironment.WINDOWED_CLIENT},
        requires = {
                TestCapability.SAVE_LOADING, TestCapability.CLIENT_SETTINGS,
                TestCapability.RESOURCE_RELOAD, TestCapability.WORLD_TICK,
                TestCapability.CLIENT_RENDERING
        })
public final class JeModelMipmapReloadTest extends LatticeTestCase {
    private static final int WAIT_TICKS = 160;

    @Override
    protected void execute(TestContext context) throws Exception {
        SaveRef save = context.fixtureRef().orElseThrow(() -> new IllegalStateException("fixture was not supplied"));
        step("load-fixture", 40, () -> world().loadFromSave(save));

        step("initial-je-model-mount", 240, () -> {
            JeReloadHarness.start();
            await("initial mount", () -> JeReloadHarness.mountCount() > 0 && JeReloadHarness.spriteIsReal());
            assertTrue("initial-mount-no-exception: " + JeReloadHarness.failureDescription(), JeReloadHarness.failure() == null);
            assertTrue("initial-model-published", JeReloadHarness.modelPresent());
            assertTrue("initial-sprite-is-real: " + JeReloadHarness.spriteName(), JeReloadHarness.spriteIsReal());
            return JeReloadHarness.describe();
        });

        step("change-mipmap-and-reload", 1200, () -> {
            int before = client().settings().mipmapLevels();
            int target = before == 0 ? 1 : 0;
            client().settings().setMipmapLevelsAndReload(target);
            assertEquals("mipmap-level-updated", target, client().settings().mipmapLevels());
            assertTrue("reload-listener-ran", JeReloadHarness.reloadListenerCalled());
            return target;
        });

        step("remount-je-model-after-reload", 400, () -> {
            remountAndAssert("after-first-reload");
            return JeReloadHarness.describe();
        });

        step("restore-mipmap-and-reload-again", 1200, () -> {
            int original = client().settings().mipmapLevels();
            client().settings().restore();
            client().resources().reloadAndWait();
            assertTrue("mipmap-restored", original != client().settings().mipmapLevels());
            return null;
        });

        step("remount-je-model-after-second-reload", 400, () -> {
            remountAndAssert("after-second-reload");
            return JeReloadHarness.describe();
        });

        step("capture-after-reload", 40, () -> capture("je-model-after-reload"));

        step("stop-harness", 120, () -> {
            JeReloadHarness.stop();
            for (int i = 0; i < 20 && JeReloadHarness.mounted(); i++) world().tick();
            return null;
        });
    }

    private void remountAndAssert(String label) {
        int generation = JeReloadHarness.remountGeneration();
        int mounts = JeReloadHarness.mountCount();
        JeReloadHarness.requestRemount();
        await(label + " remount", () -> JeReloadHarness.remountGeneration() > generation
                && JeReloadHarness.mountCount() > mounts);
        await(label + " sprite", () -> JeReloadHarness.spriteIsReal());
        assertTrue(label + "-no-exception: " + JeReloadHarness.failureDescription(), JeReloadHarness.failure() == null);
        assertTrue(label + "-model-replaced", JeReloadHarness.modelReplaced());
        assertTrue(label + "-sprite-is-real: " + JeReloadHarness.spriteName(), JeReloadHarness.spriteIsReal());
    }

    private void await(String label, java.util.function.BooleanSupplier condition) {
        for (int tick = 0; tick < WAIT_TICKS; tick++) {
            if (condition.getAsBoolean()) return;
            if (JeReloadHarness.failure() != null) break;
            world().tick();
        }
        assertTrue(label + " did not settle: " + JeReloadHarness.describe(), condition.getAsBoolean());
    }
}
