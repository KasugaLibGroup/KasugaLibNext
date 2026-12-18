package test.lattice.create.train;

import static cn.kycraft.lattice.create.content.train.drive.CabCommand.Reverser.*;

import com.lycoris.loconautics.trainphysics.SableTrain;
import com.lycoris.loconautics.trainphysics.drive.SableTrainDriver;
import com.lycoris.loconautics.trainphysics.spawn.SableTrainSpawner;
import com.simibubi.create.AllBlocks;
import com.simibubi.create.content.contraptions.glue.SuperGlueEntity;
import com.simibubi.create.content.trains.track.TrackBlock;
import com.simibubi.create.content.trains.track.TrackShape;

import cn.kycraft.lattice.create.compat.drive.LoconauticsDriveAdapter;
import cn.kycraft.lattice.create.content.train.drive.CabCommand;
import cn.kycraft.lattice.create.content.train.drive.TrainDrivingControl;

import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestServer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

public class LoconauticsGhostGameTest {
    @GameTest(templateNamespace = "lattice", template = "empty", timeoutTicks = 1800)
    public static void unloadDriveAndEmbody(GameTestHelper helper) {
        var run = new Run(helper);
        run.start();
    }

    private static final class Run {
        final GameTestHelper helper;
        final BlockPos origin;
        final UUID cab = UUID.randomUUID();
        final Set<ChunkPos> tickets = new HashSet<>();
        final String tracePath = System.getenv("LOCONAUTICS_GHOST_CSV");
        final List<String> samples = new ArrayList<>();
        CabCommand input;
        SableTrain cart;
        TrainDrivingControl controls;
        double startZ, forwardZ, forwardSpeed, releaseSpeed, nativeTarget;

        Run(GameTestHelper helper) {
            this.helper = helper;
            this.origin =
                    helper.getLevel().getServer() instanceof GameTestServer
                            ? new BlockPos(2056, 100, 2056)
                            : helper.absolutePos(new BlockPos(512, 16, 512));
        }

        void start() {
            var level = helper.getLevel();
            for (int z = -80; z <= 80; z++) {
                var pos = origin.south(z).below();
                helper.assertTrue(
                        level.isEmptyBlock(pos)
                                && level.isEmptyBlock(pos.below())
                                && level.isEmptyBlock(pos.above()),
                        "Ghost test needs a free track bed");
                addTicket(new ChunkPos(pos));
                level.setBlockAndUpdate(pos.below(), Blocks.STONE.defaultBlockState());
                level.setBlockAndUpdate(
                        pos,
                        AllBlocks.TRACK
                                .getDefaultState()
                                .setValue(TrackBlock.SHAPE, TrackShape.ZO));
            }
            if (tracePath != null) {
                samples.add(
                        "world_tick,residency,control,direction,traction,brake_i,brake_d,speed_blocks_per_tick,axle_z,track_chunk_loaded,track_entity_ticking");
                helper.onEachTick(this::sample);
            }
            var sequence = helper.startSequence();
            sequence.thenIdle(40)
                    .thenExecute(
                            () -> {
                                var template =
                                        level.getStructureManager()
                                                .get(
                                                        ResourceLocation.parse(
                                                                "loconautics:default_cart"))
                                                .orElseThrow();
                                template.placeInWorld(
                                        level,
                                        origin,
                                        origin,
                                        new StructurePlaceSettings(),
                                        level.random,
                                        3);
                                level.addFreshEntity(
                                        new SuperGlueEntity(
                                                level,
                                                new AABB(origin)
                                                        .minmax(
                                                                new AABB(
                                                                        origin.south(4).above()))));
                                cart =
                                        SableTrainSpawner.assembleAt(
                                                level,
                                                origin,
                                                new Vec3(0, 0, 1),
                                                null,
                                                "Ghost TDS");
                                helper.assertTrue(
                                        cart != null && cart.car().bogeys().size() == 2,
                                        "Expected an assembled two-bogey cart");
                            })
                    .thenIdle(15)
                    .thenExecute(
                            () -> {
                                var controller = SableTrainDriver.controllerIn(cart);
                                helper.assertTrue(
                                        controller != null,
                                        "Loconautics controller missing from assembled cart");
                                controller.setCurrentPower(10);
                                controls = LoconauticsDriveAdapter.controls(cart).orElseThrow();
                                command(NEUTRAL, -4);
                                controls.select(cab);
                            })
                    .thenWaitUntil(
                            () ->
                                    helper.assertTrue(
                                            cart.ghostCruise() > 0,
                                            "Waiting for native drivetrain power"))
                    .thenExecute(this::releaseTickets)
                    .thenWaitUntil(
                            () ->
                                    helper.assertTrue(
                                            cart.isGhost() && !axleChunkLoaded(),
                                            "Waiting for the track and Sable body to unload"))
                    .thenExecute(
                            () -> {
                                checkBinding();
                                startZ = z();
                                command(FORWARD, 2);
                            })
                    .thenWaitUntil(
                            () -> {
                                checkGhost();
                                helper.assertTrue(
                                        Math.abs(z() - startZ) > 1,
                                        "Ghost has not advanced its rail cursor");
                            })
                    .thenExecute(
                            () -> {
                                forwardZ = z();
                                command(NEUTRAL, 0);
                            })
                    .thenIdle(2)
                    .thenExecute(() -> forwardSpeed = cart.speed())
                    .thenIdle(5)
                    .thenExecute(
                            () -> {
                                checkGhost();
                                helper.assertTrue(
                                        Math.abs(cart.speed() - forwardSpeed) < 1e-6,
                                        "Coasting changed the ghost speed");
                                command(NEUTRAL, -4);
                            })
                    .thenWaitUntil(
                            () -> {
                                checkGhost();
                                helper.assertTrue(
                                        Math.abs(cart.speed()) < 1e-6,
                                        "Ghost brake has not stopped the train");
                            })
                    .thenExecute(() -> command(REVERSE, 4))
                    .thenWaitUntil(
                            () -> {
                                checkGhost();
                                helper.assertTrue(
                                        cart.speed() * forwardSpeed < 0
                                                && (z() - startZ) * (forwardZ - startZ) < 0,
                                        "Reverse command did not return the ghost past its starting"
                                            + " axle position");
                            })
                    .thenExecute(
                            () -> {
                                controls.release();
                                input = null;
                                nativeTarget = cart.targetSpeed();
                                releaseSpeed = cart.speed();
                            })
                    .thenIdle(6)
                    .thenExecute(
                            () -> {
                                checkGhost();
                                helper.assertTrue(
                                        LoconauticsDriveAdapter.command(cart).isEmpty()
                                                && Math.abs(cart.speed() - nativeTarget)
                                                        < Math.abs(releaseSpeed - nativeTarget),
                                        "Released ghost did not resume its native motion");
                                command(NEUTRAL, -4);
                                controls.select(cab);
                            })
                    .thenWaitUntil(
                            () -> {
                                checkGhost();
                                helper.assertTrue(
                                        Math.abs(cart.speed()) < 1e-6,
                                        "Waiting for brake before loading the body");
                            })
                    .thenExecute(
                            () -> {
                                var center =
                                        new ChunkPos(
                                                BlockPos.containing(
                                                        cart.car()
                                                                .bogeys()
                                                                .getFirst()
                                                                .rail()
                                                                .leadingPos()));
                                for (int x = -1; x <= 1; x++)
                                    for (int z = -1; z <= 1; z++)
                                        addTicket(new ChunkPos(center.x + x, center.z + z));
                            })
                    .thenWaitUntil(
                            () ->
                                    helper.assertTrue(
                                            !cart.isGhost()
                                                    && SableTrainDriver.controllerIn(cart) != null,
                                            "Waiting for Loconautics to restore the physical body"))
                    .thenIdle(3)
                    .thenExecute(
                            () -> {
                                checkBinding();
                                helper.assertTrue(
                                        cart.isBraked() && Math.abs(cart.speed()) < 1e-6,
                                        "Re-embodied cart lost the selected brake");
                                if (tracePath != null) {
                                    try {
                                        Files.write(Path.of(tracePath), samples);
                                    } catch (IOException ex) {
                                        throw new UncheckedIOException(ex);
                                    }
                                }
                                controls.release();
                                SableTrainSpawner.remove(cart);
                                for (int z = -80; z <= 80; z++) {
                                    var pos = origin.south(z).below();
                                    level.removeBlock(pos, false);
                                    level.removeBlock(pos.below(), false);
                                }
                                releaseTickets();
                            })
                    .thenSucceed();
        }

        void checkBinding() {
            helper.assertTrue(
                    LoconauticsDriveAdapter.controls(cart).orElse(null) == controls,
                    "The cart lost its TDS control across a residency transition");
        }

        void checkGhost() {
            helper.assertTrue(
                    cart.isGhost() && !axleChunkLoaded(),
                    "The body or track reloaded during the offline drive");
        }

        boolean axleChunkLoaded() {
            var chunk =
                    new ChunkPos(
                            BlockPos.containing(
                                    cart.car().bogeys().getFirst().rail().leadingPos()));
            return helper.getLevel().getChunkSource().getChunkNow(chunk.x, chunk.z) != null;
        }

        double z() {
            return cart.car().bogeys().getFirst().rail().leadingPos().z;
        }

        void command(CabCommand.Reverser direction, int notch) {
            input = new CabCommand(direction, notch, 4, 4);
            controls.submit(cab, input);
        }

        void sample() {
            if (cart == null || controls == null) return;
            var axle = cart.car().bogeys().getFirst().rail().leadingPos();
            samples.add(
                    String.join(
                            ",",
                            Long.toString(helper.getLevel().getGameTime()),
                            cart.residency().name(),
                            input == null ? "native" : "TDS",
                            input == null ? "" : input.reverser().name(),
                            input == null ? "" : Double.toString(input.traction()),
                            input == null ? "" : Double.toString(input.brakeI()),
                            input == null ? "" : Double.toString(input.brakeD()),
                            Double.toString(cart.speed()),
                            Double.toString(axle.z),
                            Boolean.toString(axleChunkLoaded()),
                            Boolean.toString(
                                    helper.getLevel()
                                            .isPositionEntityTicking(BlockPos.containing(axle)))));
        }

        void addTicket(ChunkPos pos) {
            if (helper.getLevel().setChunkForced(pos.x, pos.z, true)) tickets.add(pos);
        }

        void releaseTickets() {
            for (var pos : tickets) helper.getLevel().setChunkForced(pos.x, pos.z, false);
            tickets.clear();
        }
    }
}
