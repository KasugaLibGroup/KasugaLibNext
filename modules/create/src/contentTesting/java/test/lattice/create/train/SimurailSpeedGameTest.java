package test.lattice.create.train;

import com.crystaelix.simurail.content.bogey.PhysicsBogeyBlockEntity;
import com.simibubi.create.AllBlocks;
import com.simibubi.create.content.kinetics.motor.CreativeMotorBlockEntity;
import com.simibubi.create.content.trains.track.TrackBlock;
import com.simibubi.create.content.trains.track.TrackShape;
import dev.ryanhcode.sable.api.SubLevelAssemblyHelper;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.companion.math.BoundingBox3i;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.sublevel.storage.SubLevelRemovalReason;
import cn.kycraft.lattice.create.compat.drive.SimurailDriveAdapter;
import cn.kycraft.lattice.create.content.train.drive.CabCommand;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestServer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static cn.kycraft.lattice.create.content.train.drive.CabCommand.Reverser.*;

public class SimurailSpeedGameTest {
    private static final int HALF_TRACK = 48;
    private static final int SAMPLES = 240;
    private static final int START = 50;

    private record Phase(int tick, String source, CabCommand.Reverser reverser, int notch) {}
    private static final List<Phase> PHASES = List.of(
            new Phase(0, "native", NEUTRAL, 0), new Phase(10, "A", NEUTRAL, 4),
            new Phase(30, "A", FORWARD, 2), new Phase(70, "B", FORWARD, 4),
            new Phase(90, "B", FORWARD, 0), new Phase(110, "B", NEUTRAL, -2),
            new Phase(140, "B", NEUTRAL, -4), new Phase(160, "A", REVERSE, 4),
            new Phase(200, "A", REVERSE, -4), new Phase(230, "native", NEUTRAL, 0));

    @GameTest(templateNamespace = "lattice", template = "empty", timeoutTicks = 320)
    public static void driveOnStraightTrack(GameTestHelper helper) {
        var level = helper.getLevel();
        // Vanilla GameTestServer picks test sites up to 15 million blocks out. Keep native
        // rigid-body coordinates near the origin of its disposable flat world.
        var anchor = level.getServer() instanceof GameTestServer ? new BlockPos(32, 128, 32)
                : helper.absolutePos(new BlockPos(2, 8, 2));
        var forced = new ArrayList<ChunkPos>();
        for (int x = -HALF_TRACK; x <= HALF_TRACK; x++) {
            var rail = anchor.offset(x, -1, 0);
            if (!level.isEmptyBlock(rail) || !level.isEmptyBlock(rail.below()) || !level.isEmptyBlock(rail.above())) {
                helper.fail("Speed test needs a clear straight track bed at " + rail);
                return;
            }
        }
        var track = AllBlocks.TRACK.getDefaultState().setValue(TrackBlock.SHAPE, TrackShape.XO);
        for (int x = -HALF_TRACK; x <= HALF_TRACK; x++) {
            var rail = anchor.offset(x, -1, 0);
            var chunk = new ChunkPos(rail);
            if (level.setChunkForced(chunk.x, chunk.z, true)) forced.add(chunk);
            level.setBlockAndUpdate(rail.below(), Blocks.STONE.defaultBlockState());
            level.setBlockAndUpdate(rail, track);
        }
        var block = BuiltInRegistries.BLOCK.get(ResourceLocation.parse("simurail:physics_bogey"));
        level.setBlockAndUpdate(anchor, block.defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.EAST));
        level.setBlockAndUpdate(anchor.west(), AllBlocks.CREATIVE_MOTOR.getDefaultState()
                .setValue(BlockStateProperties.FACING, Direction.EAST));
        level.setBlockAndUpdate(anchor.east(), Blocks.IRON_BLOCK.defaultBlockState());
        // A single pivot lets the weighted nose pitch into the rail during coasting.
        var idlerPos = anchor.west(4);
        var idlerBlock = BuiltInRegistries.BLOCK.get(ResourceLocation.parse("simurail:unpowered_physics_bogey"));
        level.setBlockAndUpdate(idlerPos, idlerBlock.defaultBlockState()
                .setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.EAST));
        level.setBlockAndUpdate(anchor.west(2), Blocks.IRON_BLOCK.defaultBlockState());
        level.setBlockAndUpdate(anchor.west(3), Blocks.IRON_BLOCK.defaultBlockState());
        var parts = List.of(anchor, anchor.west(), anchor.east(), anchor.west(2), anchor.west(3), idlerPos);
        var body = SubLevelAssemblyHelper.assembleBlocks(level, anchor, parts, new BoundingBox3i(idlerPos, anchor.east()));
        var plot = body.getPlot().getCenterBlock();
        var bogey = (PhysicsBogeyBlockEntity) level.getBlockEntity(plot);
        var motor = (CreativeMotorBlockEntity) level.getBlockEntity(plot.west());
        var idler = (PhysicsBogeyBlockEntity) level.getBlockEntity(plot.west(4));
        var run = new Run(helper, body, bogey, idler);
        helper.runAtTickTime(6, () -> {
            motor.generatedSpeed.setValue(0);
            run.apply(new Phase(-1, "A", NEUTRAL, -4));
        });
        for (int tick = 0; tick < SAMPLES; tick++) {
            int sample = tick;
            helper.runAtTickTime(START + tick, () -> {
                if (sample == 10) motor.generatedSpeed.setValue(-64);
                run.sample(sample);
            });
        }
        helper.runAtTickTime(START + SAMPLES, () -> {
            SubLevelContainer.getContainer(level).removeSubLevel(body, SubLevelRemovalReason.REMOVED);
            for (int x = -HALF_TRACK; x <= HALF_TRACK; x++) {
                var rail = anchor.offset(x, -1, 0);
                level.removeBlock(rail, false);
                level.removeBlock(rail.below(), false);
            }
            for (var chunk : forced) level.setChunkForced(chunk.x, chunk.z, false);
            run.finish();
        });
    }

    private static final class Run {
        final GameTestHelper helper;
        final ServerSubLevel body;
        final PhysicsBogeyBlockEntity bogey, idler;
        final UUID cabA = UUID.randomUUID(), cabB = UUID.randomUUID();
        final List<String> rows = new ArrayList<>();
        final double[] speeds = new double[SAMPLES];
        int phaseIndex, onTrack;
        long firstTick;
        double previousX, absoluteError, maximumPitch, maximumCoastSpeedDrop;
        boolean brakeDuringCoast;

        Run(GameTestHelper helper, ServerSubLevel body, PhysicsBogeyBlockEntity bogey, PhysicsBogeyBlockEntity idler) {
            this.helper = helper;
            this.body = body;
            this.bogey = bogey;
            this.idler = idler;
            rows.add("tick,world_tick,time_s,source,reverser,notch,shaft_rpm,stress_multiplier,stress_sign,group_brake,on_track,axle_speed_bps,body_x,body_dx_bps,pitch_deg,idler_on_track");
        }

        void apply(Phase phase) {
            var control = SimurailDriveAdapter.controls(bogey.getGroup());
            if (phase.source.equals("native")) {
                control.release();
            } else {
                var cab = phase.source.equals("A") ? cabA : cabB;
                control.submit(cab, new CabCommand(phase.reverser, phase.notch, 4, 4));
                control.select(cab);
            }
        }

        void sample(int tick) {
            if (phaseIndex + 1 < PHASES.size() && tick == PHASES.get(phaseIndex + 1).tick) phaseIndex++;
            var phase = PHASES.get(phaseIndex);
            if (tick == phase.tick) apply(phase);
            // Read both observations on the same server tick. Shaft RPM and commands are separate columns.
            long now = helper.getLevel().getGameTime();
            if (tick == 0) firstTick = now;
            if (now != firstTick + tick) throw new IllegalStateException("Missing game tick " + tick);
            double x = body.logicalPose().transformPosition(bogey.getBlockPos().getCenter()).x;
            double speed = bogey.getMovementSpeed();
            double bodySpeed = (x - previousX) * 20;
            speeds[tick] = speed;
            if (tick > 0) absoluteError += Math.abs(bodySpeed - speed);
            previousX = x;
            double pitch = Math.toDegrees(Math.asin(body.logicalPose().transformNormal(new Vec3(1, 0, 0)).y));
            maximumPitch = Math.max(maximumPitch, Math.abs(pitch));
            // Skip the command transition. Check every settled coasting tick before the brake request.
            if (tick > 90 && tick < 110) {
                maximumCoastSpeedDrop = Math.max(maximumCoastSpeedDrop, speeds[tick - 1] - speed);
                brakeDuringCoast |= bogey.getGroupBrakeStrength() != 0;
            }
            boolean idlerTracked = !idler.isDerailed();
            boolean tracked = !bogey.isDerailed() && idlerTracked;
            if (tracked) onTrack++;
            boolean nativeMode = phase.source.equals("native");
            rows.add(String.join(",", String.valueOf(tick), String.valueOf(now), String.valueOf(tick / 20d),
                    phase.source, nativeMode ? "" : phase.reverser.name(), nativeMode ? "" : Integer.toString(phase.notch),
                    String.valueOf(bogey.getSpeed()), String.valueOf(bogey.getStressMultiplier()), String.valueOf(bogey.getStressSign()),
                    String.valueOf(bogey.getGroupBrakeStrength()), String.valueOf(tracked), String.valueOf(speed), String.valueOf(x),
                    tick == 0 ? "" : String.valueOf(bodySpeed), String.valueOf(pitch), String.valueOf(idlerTracked)));
        }

        void finish() {
            double mae = absoluteError / (SAMPLES - 1);
            if (!(maximumPitch < 5) || !(maximumCoastSpeedDrop < 1) || brakeDuringCoast || !(speeds[110] > speeds[90] * .75)) {
                helper.fail("Unstable coasting: maximum pitch (deg)=" + maximumPitch + ", maximum one-tick speed drop="
                        + maximumCoastSpeedDrop + ", unexpected brake=" + brakeDuringCoast
                        + ", entry/brake-request speeds=" + List.of(speeds[90], speeds[110]));
                return;
            }
            if (onTrack != SAMPLES || !(mae < .5) || !(Math.abs(speeds[0]) < .15)
                    || !(speeds[89] > 1) || !(Math.abs(speeds[159]) < .15)
                    || !(speeds[199] < -1) || !(Math.abs(speeds[229]) < .15)) {
                helper.fail("On-track ticks=" + onTrack + ", mean sensor discrepancy=" + mae
                        + ", start/forward/braked/reverse/braked speeds=" + List.of(speeds[0], speeds[89], speeds[159], speeds[199], speeds[229]));
                return;
            }
            String filename = System.getenv("SIMURAIL_SPEED_CSV");
            if (filename != null) {
                try { Files.write(Path.of(filename), rows); }
                catch (IOException e) { throw new UncheckedIOException(e); }
            }
            helper.succeed();
        }
    }
}
