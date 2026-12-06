package lib.kasuga.create.client.weather;

import com.simibubi.create.content.contraptions.AbstractContraptionEntity;
import com.simibubi.create.content.contraptions.Contraption;
import com.simibubi.create.content.trains.entity.CarriageContraptionEntity;
import lib.kasuga.KasugaLib;
import lib.kasuga.create.client.model.CreateSceneHosts;
import lib.kasuga.create.content.contraption.event.ModifyContraptionWeatherEffectEvent;
import lib.kasuga.create.content.contraption.event.ModifyContraptionWeatherEffectEvent.Mode;
import lib.kasuga.scene.SceneHost;
import lib.kasuga.scene.ScenePose;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.Particle;
import net.minecraft.client.particle.ParticleEngine;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.Tags;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

@EventBusSubscriber(modid = KasugaLib.MODID, value = Dist.CLIENT)
public final class ContraptionWeatherEffects {
    static final int DISTANCE = 64;
    private static final int MAX_EMISSION_PER_TICK = 128;
    private static final double MIN_SPRAY_SPEED = 0.12;
    private static final double FULL_SPRAY_SPEED = 0.65;
    private static final float MIST_LIFETIME_MULTIPLIER = 1.0f;
    private static final Map<Contraption, CachedExterior> EXTERIORS = new WeakHashMap<>();
    private static List<Fog> fog = List.of();
    private static final RandomSource RANDOM = RandomSource.create();

    private ContraptionWeatherEffects() {}

    public static void invalidateExterior(Contraption contraption) {
        EXTERIORS.remove(contraption);
    }

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        Minecraft minecraft = Minecraft.getInstance();
        ClientLevel level = minecraft.level;
        if (level == null) {
            fog = List.of();
            return;
        }
        if (minecraft.isPaused() || !level.tickRateManager().runsNormally()) return;
        if (!minecraft.gameRenderer.getMainCamera().isInitialized()) return;

        Vec3 camera = minecraft.gameRenderer.getMainCamera().getPosition();
        List<AbstractContraptionEntity> entities = level.getEntitiesOfClass(AbstractContraptionEntity.class,
                new AABB(camera, camera).inflate(DISTANCE), entity -> entity.isReadyForRender() && !entity.isRemoved());
        entities.sort(Comparator.comparingDouble(entity -> entity.getBoundingBox().distanceToSqr(camera)));
        float particleDensity = switch (minecraft.options.particles().get()) {
            case ALL -> 1f;
            case DECREASED -> 0.6f;
            case MINIMAL -> 0.2f;
        };
        float rain = level.getRainLevel(1f);
        int budget = MAX_EMISSION_PER_TICK;
        List<Fog> nextFog = new ArrayList<>();
        for (AbstractContraptionEntity entity : entities) {
            double distance = Math.sqrt(entity.getBoundingBox().distanceToSqr(camera));
            if (distance >= DISTANCE) break;
            Vec3 motion = entity.position().subtract(entity.getPrevPositionVec());
            double speed = motion.length();
            Mode mode = weatherMode(level, entity.blockPosition(), rain);
            float speedFactor = speedAmount(speed);
            float amount = mode == Mode.OFF ? 0f : rain * speedFactor;
            float grains = mode == Mode.WATER_MIST ? 0f : amount;
            ModifyContraptionWeatherEffectEvent effect =
                    new ModifyContraptionWeatherEffectEvent(entity, speed, mode, amount, grains);
            if (entity instanceof CarriageContraptionEntity) effect.setSnowWakeAmount(speedFactor);
            NeoForge.EVENT_BUS.post(effect);
            if (entity.isRemoved()) continue;
            float distanceFade = (float) Math.min(1, (DISTANCE - distance) / 16);
            if (effect.getSnowWakeAmount() > 0f && entity instanceof CarriageContraptionEntity carriage) {
                CarriageSnowWake.emit(level, carriage, motion, effect.getSnowWakeAmount() * distanceFade,
                        effect.requiresSkyExposure());
            }
            if (effect.getMode() == Mode.OFF) continue;
            if (effect.getFogAmount() > 0f) {
                boolean drifting = effect.getMode() == Mode.WATER_MIST
                        && (entity instanceof CarriageContraptionEntity || effect.getFogWakeDirection() != null);
                nextFog.add(new Fog(entity, effect.getMode(), effect.getFogAmount(), effect.requiresSkyExposure(), drifting));
                if (drifting) emitMist(level, effect, motion);
            }
            if (budget > 0 && effect.getParticleAmount() > 0f) {
                budget -= emit(minecraft.particleEngine, level, effect, motion, particleDensity * distanceFade, budget);
            }
        }
        fog = nextFog;
    }

    static List<Fog> fog() {
        return fog;
    }

    record Fog(AbstractContraptionEntity entity, Mode mode, float amount, boolean requiresSkyExposure,
               boolean drifting) {}

    static boolean canEmit(ClientLevel level, Vec3 point, boolean requiresSkyExposure) {
        BlockPos outside = BlockPos.containing(point);
        return level.hasChunkAt(outside) && (!requiresSkyExposure || outside.getY() + 1 >=
                level.getHeight(Heightmap.Types.MOTION_BLOCKING, outside.getX(), outside.getZ()));
    }

    private static Mode weatherMode(ClientLevel level, BlockPos position, float rain) {
        if (rain <= 0f || !level.dimensionType().hasSkyLight() || !level.hasChunkAt(position)) return Mode.OFF;
        Holder<Biome> biome = level.getBiome(position);
        if (biome.is(Tags.Biomes.IS_DESERT)) return Mode.BLOWING_SAND;
        return switch (biome.value().getPrecipitationAt(position)) {
            case RAIN -> Mode.WATER_MIST;
            case SNOW -> Mode.SNOW_MIST;
            case NONE -> Mode.OFF;
        };
    }

    private static float speedAmount(double speed) {
        double fraction = spraySpeedFraction(speed);
        return (float) (fraction * fraction * (3 - 2 * fraction));
    }

    private static double spraySpeedFraction(double speed) {
        return Mth.clamp((speed - MIN_SPRAY_SPEED) / (FULL_SPRAY_SPEED - MIN_SPRAY_SPEED), 0, 1);
    }

    private static void emitMist(ClientLevel level, ModifyContraptionWeatherEffectEvent effect, Vec3 motion) {
        int budget = ContraptionSurfaceMistRenderer.mistCapacity();
        if (budget == 0) return;
        AbstractContraptionEntity entity = effect.getEntity();
        Contraption contraption = entity.getContraption();
        if (contraption == null) return;
        List<ContraptionExterior.Anchor> anchors = exterior(contraption, level).anchors();
        if (anchors.isEmpty()) return;
        Direction wake = effect.getFogWakeDirection();
        List<ContraptionExterior.Anchor> rearAnchors = wake == null ? List.of()
                : anchors.stream().filter(anchor -> anchor.face() == wake).toList();
        int rearCount = rearAnchors.isEmpty() ? 0 : emissionCount(5f * effect.getFogAmount());
        float bodyRate = Mth.clamp(anchors.size() / 22f, 2f, 7f);
        int count = Math.min(budget, rearCount + emissionCount(bodyRate * effect.getFogAmount()));
        if (count == 0) return;

        SceneHost host = CreateSceneHosts.contraption(entity);
        ScenePose pose = host.pose(1f);
        ScenePose previousPose = host.pose(0f);
        if (pose == null || previousPose == null) return;
        Matrix4f transform = pose.transform();
        Vec3 travelDirection = motion.normalize();
        double speed = motion.length();
        double speedFraction = spraySpeedFraction(speed);
        double lifetimeScale = MIST_LIFETIME_MULTIPLIER * (1 - 0.30 * speedFraction * speedFraction);
        for (int index = 0; index < count; index++) {
            boolean rear = index < rearCount;
            List<ContraptionExterior.Anchor> candidates = rear ? rearAnchors : anchors;
            ContraptionExterior.Anchor anchor = candidates.get(RANDOM.nextInt(candidates.size()));
            if (contraption.isHiddenInPortal(anchor.block())) continue;

            Vec3 local = anchor.samplePoint(RANDOM);
            Vec3 normal = new Vec3(transform.transformDirection(anchor.normal().toVector3f())).normalize();
            Vec3 surface = pose.toWorld(local);
            Vec3 point = surface.add(normal.scale(0.24));
            if (!canEmit(level, point, effect.requiresSkyExposure())) continue;

            Vec3 surfaceMotion = surface.subtract(previousPose.toWorld(local));
            if (surfaceMotion.subtract(motion).lengthSqr() > 1) surfaceMotion = motion;
            double inheritedSpeed = rear ? 0.94 : 0.96;
            double drift = rear ? 0.02 + RANDOM.nextFloat() * 0.02 : 0.04 + RANDOM.nextFloat() * 0.04;
            Vec3 velocity = surfaceMotion.scale(inheritedSpeed)
                    .add(normal.scale(drift)).add(0, 0.015, 0);
            double excessSpeed = velocity.dot(travelDirection) - speed * inheritedSpeed;
            if (excessSpeed > 0) velocity = velocity.subtract(travelDirection.scale(excessSpeed));
            int baseLifetime = (rear ? 30 : 17) + RANDOM.nextInt(9);
            int lifetime = Math.max(1, (int) Math.round(baseLifetime * lifetimeScale));
            float alpha = (rear ? 0.22f : 0.14f) * Material.WATER.mistWeight(anchor);
            ContraptionSurfaceMistRenderer.spawnMist(new ContraptionMistPuff(Material.WATER, point, velocity, lifetime,
                    alpha, RANDOM.nextFloat() * 32f, effect.requiresSkyExposure()));
        }
    }

    private static int emit(ParticleEngine engine, ClientLevel level, ModifyContraptionWeatherEffectEvent effect,
                            Vec3 motion, float density, int budget) {
        Material material = Material.forMode(effect.getMode());
        if (material.grain == null) return 0;
        AbstractContraptionEntity entity = effect.getEntity();
        Contraption contraption = entity.getContraption();
        if (contraption == null || contraption.getBlocks().isEmpty()) return 0;
        List<ContraptionExterior.Anchor> anchors = exterior(contraption, level).anchors();
        if (anchors.isEmpty()) return 0;

        float rate = Mth.clamp(anchors.size() / 16f, 1f, 10f) * density;
        int grains = emissionCount(2 * rate * effect.getParticleAmount());
        if (grains == 0) return 0;

        SceneHost host = CreateSceneHosts.contraption(entity);
        ScenePose pose = host.pose(1f);
        ScenePose previousPose = host.pose(0f);
        if (pose == null || previousPose == null) return 0;
        Matrix4f transform = pose.transform();
        Vec3 wake = motion.normalize().scale(-1);
        int emitted = 0;
        int attempts = Math.min(budget, grains) * 4;
        while (emitted < budget && grains > 0 && attempts-- > 0) {
            ContraptionExterior.Anchor anchor = anchors.get(RANDOM.nextInt(anchors.size()));
            if (contraption.isHiddenInPortal(anchor.block()) || RANDOM.nextFloat() >= material.grainWeight(anchor)) continue;

            Vec3 local = anchor.samplePoint(RANDOM);
            Vec3 normal = new Vec3(transform.transformDirection(anchor.normal().toVector3f())).normalize();
            Vec3 surface = pose.toWorld(local);
            Vec3 point = surface.add(normal.scale(0.10));
            if (!canEmit(level, point, effect.requiresSkyExposure())) continue;

            // Carry the surface velocity, including rotation, then let the particle drift off the shell.
            Vec3 surfaceMotion = surface.subtract(previousPose.toWorld(local));
            if (surfaceMotion.lengthSqr() > 4) surfaceMotion = Vec3.ZERO;
            Vec3 along = wake.subtract(normal.scale(wake.dot(normal)));
            Vec3 velocity = surfaceMotion.add(along.scale(0.08))
                    .add(normal.scale(0.055)).add(0, material.grainLift, 0);
            material.spawnGrain(engine, point, velocity);
            grains--;
            emitted++;
        }
        return emitted;
    }

    static int emissionCount(float rate) {
        int whole = (int) rate;
        return whole + (RANDOM.nextFloat() < rate - whole ? 1 : 0);
    }

    static ContraptionExterior exterior(Contraption contraption, ClientLevel level) {
        CachedExterior cached = EXTERIORS.get(contraption);
        int blockCount = contraption.getBlocks().size();
        if (cached == null || cached.blockCount() != blockCount) {
            cached = new CachedExterior(blockCount, ContraptionExterior.sample(contraption, level));
            EXTERIORS.put(contraption, cached);
        }
        return cached.exterior();
    }

    private record CachedExterior(int blockCount, ContraptionExterior exterior) {}

    enum Material {
        WATER(0.78f, 0.86f, 0.91f, null, 0),
        SNOW(0.91f, 0.95f, 1f, ParticleTypes.SNOWFLAKE, 0.06),
        SAND(0.81f, 0.66f, 0.44f, new DustParticleOptions(new Vector3f(0.82f, 0.64f, 0.40f), 0.65f), 0.02);

        final float red;
        final float green;
        final float blue;
        private final ParticleOptions grain;
        private final double grainLift;

        Material(float red, float green, float blue, ParticleOptions grain, double grainLift) {
            this.red = red;
            this.green = green;
            this.blue = blue;
            this.grain = grain;
            this.grainLift = grainLift;
        }

        static Material forMode(Mode mode) {
            return switch (mode) {
                case WATER_MIST -> WATER;
                case SNOW_MIST -> SNOW;
                case BLOWING_SAND -> SAND;
                case OFF -> throw new IllegalArgumentException("No weather material for OFF");
            };
        }

        float grainWeight(ContraptionExterior.Anchor anchor) {
            boolean roof = anchor.face() == Direction.UP;
            float height = anchor.height();
            return switch (this) {
                case WATER -> 0f;
                case SNOW -> roof ? 1f : 0.08f + 0.6f * height;
                case SAND -> roof ? 0f : Mth.clamp(1.5f - height * 3.5f, 0f, 1f);
            };
        }

        float mistWeight(ContraptionExterior.Anchor anchor) {
            float height = anchor.height();
            if (this == SAND) return grainWeight(anchor);
            if (anchor.face() == Direction.UP) return 1f;
            return this == WATER ? 0.52f + 0.46f * height : 0.35f + 0.62f * height;
        }

        void spawnGrain(ParticleEngine engine, Vec3 point, Vec3 velocity) {
            Particle particle = engine.createParticle(grain, point.x, point.y, point.z, velocity.x, velocity.y, velocity.z);
            if (particle == null) return;
            particle.setParticleSpeed(velocity.x, velocity.y, velocity.z);
            particle.setLifetime(7 + RANDOM.nextInt(6));
        }
    }
}
