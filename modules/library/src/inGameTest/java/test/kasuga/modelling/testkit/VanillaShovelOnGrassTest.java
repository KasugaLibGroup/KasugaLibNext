package test.kasuga.modelling.testkit;

import java.util.Map;
import lib.kasuga.testkit.BlockDataSnapshot;
import lib.kasuga.testkit.BlockPos;
import lib.kasuga.testkit.ExecutionEnvironment;
import lib.kasuga.testkit.ItemId;
import lib.kasuga.testkit.KasugaTest;
import lib.kasuga.testkit.KasugaTestCase;
import lib.kasuga.testkit.SaveRef;
import lib.kasuga.testkit.ServerReadQuery;
import lib.kasuga.testkit.TestCapability;
import lib.kasuga.testkit.TestContext;
import lib.kasuga.testkit.Vec3;

@KasugaTest(
        id = "vanilla-shovel-on-grass",
        tags = {"vanilla", "interaction"},
        fixtureId = "vanilla-flat-v1",
        backends = {ExecutionEnvironment.HEADLESS_CLIENT, ExecutionEnvironment.WINDOWED_CLIENT},
        requires = {
                TestCapability.SAVE_LOADING, TestCapability.PLAYER_MOVEMENT, TestCapability.WORLD_TICK,
                TestCapability.PLAYER_STATE, TestCapability.CLIENT_INPUT, TestCapability.SERVER_INTERACTION,
                TestCapability.SERVER_READ, TestCapability.CLIENT_RENDERING
        })
public final class VanillaShovelOnGrassTest extends KasugaTestCase {
    private static final BlockPos GRASS = new BlockPos(0, -61, 0);
    private static final Vec3 PLAYER_ABOVE_GRASS = new Vec3(0.5, -60.0, 0.5);

    @Override
    protected void execute(TestContext context) throws Exception {
        SaveRef save = context.fixtureRef().orElseThrow(() -> new IllegalStateException("fixture was not supplied"));
        step("load-fixture", 40, () -> world().loadFromSave(save));

        step("client-input-moves-server-player", 100, () -> {
            Vec3 before = player().selfPos();
            player().moveToward(new Vec3(1.0, 0.0, 0.0));
            try {
                for (int tick = 0; tick < 16; tick++) world().tick();
            } finally {
                player().stopMoving();
            }
            Vec3 after = player().selfPos();
            double dx = after.x() - before.x();
            double dz = after.z() - before.z();
            assertTrue("client-input-produced-positive-x-server-displacement", dx > 0.01 && dx * dx + dz * dz > 0.01);
            return after;
        });

        step("teleport-above-grass", 40, () -> {
            player().teleportTo(PLAYER_ABOVE_GRASS);
            Vec3 actual = player().selfPos();
            assertTrue("player-reached-controlled-grass", Math.abs(actual.x() - 0.5) < 0.25
                    && Math.abs(actual.y() + 60.0) < 0.25 && Math.abs(actual.z() - 0.5) < 0.25);
            return actual;
        });

        step("select-iron-shovel", 20, () -> {
            int slot = player().getItem(ItemId.of("minecraft:iron_shovel"), 1);
            player().selectSlot(slot);
            return slot;
        });

        BlockDataSnapshot beforeUse = step("read-grass-before-use", 40, () -> {
            BlockDataSnapshot snapshot = readBlock(GRASS);
            assertEquals("fixture-starts-with-grass", "minecraft:grass_block", snapshot.blockId());
            return snapshot;
        });

        step("use-shovel-on-grass", 40, () -> {
            player().useItemOn(GRASS);
            return null;
        });

        step("read-dirt-path-after-use", 40, () -> {
            BlockDataSnapshot afterUse = readBlock(GRASS);
            assertEquals("shovel-changed-grass-to-path", "minecraft:dirt_path", afterUse.blockId());
            assertTrue("block-changed-from-fixture-state", !beforeUse.blockId().equals(afterUse.blockId()));
            return afterUse;
        });

        step("capture-after-dirt-path", 40, () -> capture("after-dirt-path"));
    }

    private BlockDataSnapshot readBlock(BlockPos pos) {
        return world().onServerRead(ServerReadQuery.<BlockDataSnapshot>domain("testkit.block",
                Map.of("x", pos.x(), "y", pos.y(), "z", pos.z())), 40);
    }
}
