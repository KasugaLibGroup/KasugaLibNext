package cn.kycraft.lattice.create.client.weather;

import com.simibubi.create.content.trains.entity.Carriage;
import com.simibubi.create.content.trains.entity.CarriageBogey;
import com.simibubi.create.content.trains.entity.CarriageContraptionEntity;
import com.simibubi.create.content.trains.entity.TravellingPoint;
import com.simibubi.create.content.trains.graph.TrackGraph;
import com.simibubi.create.content.trains.track.ITrackBlock;
import cn.kycraft.lattice.create.client.weather.ContraptionWeatherEffects.Material;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.SnowLayerBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/** Lifts settled snow from the track shoulders into a low, detached wake. */
final class CarriageSnowWake {
    private static final RandomSource RANDOM = RandomSource.create();

    private CarriageSnowWake() {}

    static void emit(ClientLevel level, CarriageContraptionEntity entity, Vec3 motion, float amount,
                     boolean requiresSkyExposure) {
        Carriage carriage = entity.getCarriage();
        if (carriage == null || carriage.train == null || carriage.train.derailed || carriage.train.graph == null
                || entity.getContraption() == null || motion.horizontalDistanceSqr() < 1e-6) return;

        emitAtBogey(level, entity, carriage.leadingBogey(), BlockPos.ZERO, motion, amount, requiresSkyExposure);
        if (carriage.isOnTwoBogeys()) {
            Direction rear = entity.getInitialOrientation().getCounterClockWise();
            BlockPos rearBogey = BlockPos.ZERO.relative(rear, carriage.bogeySpacing);
            emitAtBogey(level, entity, carriage.trailingBogey(), rearBogey, motion, amount, requiresSkyExposure);
        }
    }

    private static void emitAtBogey(ClientLevel level, CarriageContraptionEntity entity, CarriageBogey bogey,
                                    BlockPos localPos, Vec3 motion, float amount, boolean requiresSkyExposure) {
        int budget = ContraptionSurfaceMistRenderer.mistCapacity();
        if (budget == 0 || bogey.isUpsideDown() || entity.getContraption().isHiddenInPortal(localPos)
                || !level.dimension().equals(bogey.getDimension())) return;

        TrackGraph graph = bogey.carriage.train.graph;
        Vec3 front = trackPosition(graph, bogey.leading());
        Vec3 rear = trackPosition(graph, bogey.trailing());
        Vec3 center = front.lerp(rear, 0.5);
        Vec3 tangent = front.subtract(rear).multiply(1, 0, 1).normalize();
        double alongTrackSpeed = tangent.dot(motion);
        if (Math.abs(alongTrackSpeed) < 1e-3) return;
        Vec3 forward = alongTrackSpeed < 0 ? tangent.reverse() : tangent;
        Vec3 right = new Vec3(-forward.z, 0, forward.x);

        budget -= emitAtShoulder(level, center, forward, right, Math.abs(alongTrackSpeed), amount, requiresSkyExposure, budget);
        emitAtShoulder(level, center, forward, right.reverse(), Math.abs(alongTrackSpeed), amount, requiresSkyExposure, budget);
    }

    private static Vec3 trackPosition(TrackGraph graph, TravellingPoint point) {
        return point.edge.getPosition(graph, point.position / point.edge.getLength());
    }

    private static int emitAtShoulder(ClientLevel level, Vec3 center, Vec3 forward, Vec3 outward, double speed,
                                       float amount, boolean requiresSkyExposure, int budget) {
        int count = Math.min(budget, ContraptionWeatherEffects.emissionCount(2.5f * amount));
        int emitted = 0;
        for (int i = 0; i < count; i++) {
            Vec3 sample = center.add(outward.scale(0.65 + RANDOM.nextDouble() * 0.95))
                    .add(forward.scale(RANDOM.nextDouble() * 1.4 - 0.95));
            double height = snowSurface(level, sample);
            if (!Double.isFinite(height)) continue;
            Vec3 position = new Vec3(sample.x, height + 0.16, sample.z);
            if (!ContraptionWeatherEffects.canEmit(level, position, requiresSkyExposure)) continue;

            // Snow inherits only part of the train's speed. The wheels pull away as it drifts outward.
            Vec3 velocity = forward.scale(speed * (0.25 + RANDOM.nextDouble() * 0.18))
                    .add(outward.scale(0.050 + RANDOM.nextDouble() * 0.090))
                    .add(0, 0.036 + RANDOM.nextDouble() * 0.032, 0);
            int lifetime = 23 + RANDOM.nextInt(11);
            float opacity = (0.27f + RANDOM.nextFloat() * 0.16f) * Mth.lerp(amount, 0.65f, 1f);
            ContraptionSurfaceMistRenderer.spawnMist(new ContraptionMistPuff(Material.SNOW, position, velocity,
                    lifetime, opacity, RANDOM.nextFloat() * 32f, requiresSkyExposure));
            emitted++;
        }
        return emitted;
    }

    private static double snowSurface(ClientLevel level, Vec3 sample) {
        BlockPos.MutableBlockPos position = BlockPos.containing(sample.x, sample.y + 0.75, sample.z).mutable();
        if (!level.hasChunkAt(position)) return Double.NaN;
        for (int y = position.getY(); y >= Mth.floor(sample.y - 1.25); y--) {
            BlockState state = level.getBlockState(position.setY(y));
            if (state.is(BlockTags.SNOW)) {
                double height = y + (state.hasProperty(SnowLayerBlock.LAYERS)
                        ? state.getValue(SnowLayerBlock.LAYERS) / 8.0 : 1.0);
                return height >= sample.y - 1.25 && height <= sample.y + 1 ? height : Double.NaN;
            }
            if (!state.isAir() && !(state.getBlock() instanceof ITrackBlock)) break;
        }
        return Double.NaN;
    }
}
