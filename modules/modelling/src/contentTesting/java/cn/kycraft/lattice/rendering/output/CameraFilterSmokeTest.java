package cn.kycraft.lattice.rendering.output;

import com.mojang.logging.LogUtils;
import cn.kycraft.lattice.Lattice;
import cn.kycraft.lattice.mixins.modelling.PlayerCameraAccessor;
import cn.kycraft.lattice.rendering.output.camera.CameraHandle;
import cn.kycraft.lattice.rendering.output.camera.CameraRenderSettings;
import cn.kycraft.lattice.rendering.output.camera.CameraState;
import cn.kycraft.lattice.rendering.output.gl.RgbaReadback;
import cn.kycraft.lattice.rendering.output.mc.CameraRenderFilter;
import cn.kycraft.lattice.rendering.output.mc.GodViewClickEvent;
import cn.kycraft.lattice.rendering.output.mc.MinecraftCameras;
import net.caffeinemc.mods.sodium.client.render.SodiumWorldRenderer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.particle.Particle;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.WorldDataConfiguration;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.lang.reflect.Field;
import java.util.concurrent.CompletableFuture;

/** Run against a disposable integrated-server world. Compares two actual camera framebuffers. */
@EventBusSubscriber(modid = Lattice.MODID, value = Dist.CLIENT)
public final class CameraFilterSmokeTest {
    private static final boolean ENABLED = Boolean.getBoolean("lattice.testCameraFilter");
    private static final long START = System.nanoTime();
    private static final int WIDTH = 480, HEIGHT = 270;
    private static final DustParticleOptions DUST = new DustParticleOptions(new Vector3f(1, 0, 1), 4);
    private static CameraHandle baseline, filtered;
    private static BlockPos anchor;
    private static WorldCameraView pose;
    private static long sampleFrame;
    private static byte[] baselinePixels;
    private static CompletableFuture<Void> fixture;
    private static int warmup, phase, consecutiveFrames;
    private static boolean creatingWorld;
    private static boolean finished;
    private static int[] lastDifferences;
    private static Field terrainField;
    private static Object terrain;

    @SubscribeEvent
    public static void frame(RenderFrameEvent.Pre event) {
        if (!ENABLED || finished) return;
        Minecraft mc = Minecraft.getInstance();
        if (System.nanoTime() - START > 160_000_000_000L) {
            finish(new IllegalStateException("Camera filter timed out at phase " + phase
                    + " with RGB differences " + java.util.Arrays.toString(lastDifferences)));
            return;
        }
        try {
            if (mc.getOverlay() != null) return;
            if (mc.player == null || mc.getSingleplayerServer() == null) {
                if (!creatingWorld && mc.screen instanceof TitleScreen title) {
                    creatingWorld = true;
                    openWorld(mc, title);
                }
                return;
            }
            if (++warmup < 45) return;
            mc.setScreen(null);
            if (fixture == null) {
                BlockPos player = mc.player.blockPosition();
                anchor = new BlockPos((player.getX() & ~15) + 15, 239, (player.getZ() & ~15) + 8);
                ServerLevel level = mc.getSingleplayerServer().getLevel(mc.level.dimension());
                fixture = mc.getSingleplayerServer().submit(() -> build(level));
                return;
            }
            if (!fixture.isDone()) return;
            fixture.join();
            if (baseline == null) open();
            if (phase >= 2) moveBounds();
            Vec3 position = point(-5.5, 2.5, 0.2);
            Particle particle = mc.particleEngine.createParticle(DUST, position.x, position.y, position.z, 0, 0, 0);
            if (particle != null) {
                particle.setParticleSpeed(0, 0, 0);
                particle.setLifetime(6);
            }
            for (CameraHandle camera : new CameraHandle[]{baseline, filtered}) {
                if (camera.state() == CameraState.FAILED)
                    throw new IllegalStateException("Smoke camera failed", camera.failure().orElseThrow());
            }
        } catch (RuntimeException failure) { finish(failure); }
    }

    private static void moveBounds() {
        // Intermediate writes in the same frame must coalesce. Sub-block motion must keep the same meshes.
        double edge = phase == 3 ? anchor.getX() : anchor.getX() + 1;
        double offset = (warmup % 8) / 8.0;
        MinecraftCameras.setRenderFilter(filtered, CameraRenderFilter.ALL.withBlocks((x, y, z, state) -> false));
        boolean particlesVisible = warmup % 2 == 0;
        MinecraftCameras.setRenderFilter(filtered, CameraRenderFilter.ALL
                .withBlockBounds(new AABB(edge - offset, anchor.getY() - 8, anchor.getZ() - 32,
                        edge + 16 - offset, anchor.getY() + 16, anchor.getZ() + 32))
                .withParticles((x, y, z) -> particlesVisible));
    }

    private static void openWorld(Minecraft mc, TitleScreen title) {
        mc.options.pauseOnLostFocus = false;
        mc.options.renderDistance().set(4);
        mc.options.simulationDistance().set(5);
        String world = "camera-filter-smoke-" + Long.toString(System.currentTimeMillis(), 36);
        LevelSettings settings = new LevelSettings(world, GameType.CREATIVE, false, Difficulty.PEACEFUL,
                true, new GameRules(), WorldDataConfiguration.DEFAULT);
        mc.createWorldOpenFlows().createFreshLevel(world, settings, new WorldOptions(117, false, false),
                access -> access.registryOrThrow(Registries.WORLD_PRESET)
                        .getHolderOrThrow(WorldPresets.FLAT).value().createWorldDimensions(), title);
    }

    private static void open() {
        pose = new WorldCameraView(anchor.getX() + .5, anchor.getY() + 2, anchor.getZ() - 12,
                0, 0, 0, 45, WIDTH, HEIGHT);
        CameraRenderSettings settings = new CameraRenderSettings(2, CameraRenderSettings.Quality.FANCY,
                CameraRenderSettings.Shader.disabled());
        baseline = MinecraftCameras.createFree("test:filter_baseline", pose, settings, frame -> {
            sampleFrame = frame.frameNumber();
            baselinePixels = RgbaReadback.copy(frame.resource());
        });
        filtered = MinecraftCameras.createFree("test:filter_active", pose, settings, CameraFilterSmokeTest::compare);
        MinecraftCameras.setRenderFilter(filtered, CameraRenderFilter.GOD_VIEW
                .withEntities((x, y, z, entity) -> x < anchor.getX() + 3)
                .withParticles((x, y, z) -> x > anchor.getX() - 4));
    }

    private static void build(ServerLevel level) {
        for (int y = -2; y <= 6; y++) {
            for (int x = -10; x <= 10; x++) {
                level.setBlock(anchor.offset(x, y, 2), Blocks.WHITE_CONCRETE.defaultBlockState(), Block.UPDATE_ALL);
            }
        }
        for (int y = 0; y < 3; y++) level.setBlockAndUpdate(anchor.above(y), Blocks.OAK_LOG.defaultBlockState());
        level.setBlockAndUpdate(anchor.offset(1, 2, 0), Blocks.OAK_LEAVES.defaultBlockState().setValue(LeavesBlock.DISTANCE, 1));
        level.setBlockAndUpdate(anchor.offset(2, 2, 0), Blocks.OAK_LEAVES.defaultBlockState().setValue(LeavesBlock.DISTANCE, 2));
        level.setBlockAndUpdate(anchor.offset(-3, 3, 0), Blocks.OAK_LEAVES.defaultBlockState().setValue(LeavesBlock.PERSISTENT, true));
        level.setBlockAndUpdate(anchor.offset(-4, 1, 0), Blocks.OAK_LOG.defaultBlockState());
        Pig pig = EntityType.PIG.create(level);
        pig.setNoGravity(true);
        pig.setNoAi(true);
        Vec3 position = point(4.5, 1.1, 0.4);
        pig.moveTo(position.x, position.y, position.z, 180, 0);
        level.addFreshEntity(pig);
    }

    private static void compare(OutputFrame<FrameTexture> frame) {
        if (finished || sampleFrame != frame.frameNumber()) return;
        if (phase >= 2) {
            Object currentTerrain = terrainStorage();
            if (terrain == null) terrain = currentTerrain;
            else if (terrain != currentTerrain) {
                finish(new IllegalStateException("Moving bounds rebuilt the camera's entire terrain renderer"));
                return;
            }
        }
        byte[] pixels = RgbaReadback.copy(frame.resource());
        int trunk = difference(pixels, point(.5, .5, 0));
        int crown = difference(pixels, point(2.5, 2.5, 0));
        int isolatedLog = difference(pixels, point(-3.5, 1.5, 0));
        int placedLeaf = difference(pixels, point(-2.5, 3.5, 0));
        int entity = difference(pixels, point(4.5, 1.6, .1));
        int particle = difference(pixels, point(-5.5, 2.5, .2));
        lastDifferences = new int[]{trunk, crown, isolatedLog, placedLeaf, entity, particle};
        boolean matches = switch (phase) {
            case 0 -> trunk > 35 && crown > 35 && isolatedLog < 8 && placedLeaf < 8 && entity > 20 && particle > 20;
            case 1 -> trunk < 8 && crown < 8 && isolatedLog < 8 && placedLeaf < 8 && entity < 8 && particle < 8;
            case 3 -> trunk < 8 && crown < 8 && isolatedLog > 35 && placedLeaf > 35;
            default -> trunk > 35 && crown < 8 && isolatedLog > 35 && placedLeaf > 35;
        };
        consecutiveFrames = matches ? consecutiveFrames + 1 : 0;
        if (consecutiveFrames < (phase >= 2 ? 12 : 3)) return;
        try { verifyPicking(); }
        catch (RuntimeException failure) { finish(failure); return; }
        LogUtils.getLogger().info("Camera filter phase {} RGB differences {}", phase, java.util.Arrays.toString(lastDifferences));
        if (phase == 0) {
            MinecraftCameras.setRenderFilter(filtered, CameraRenderFilter.ALL);
        }
        if (phase == 4) {
            finish(null);
            return;
        }
        phase++;
        consecutiveFrames = 0;
    }

    private static GodViewClickEvent lastClick;
    private static int clicks;

    @SubscribeEvent public static void click(GodViewClickEvent event) {
        if (!ENABLED || event.camera() != filtered) return;
        lastClick = event;
        clicks++;
    }

    private static void verifyPicking() {
        // Shoot at the lowest trunk block. The white wall is two blocks behind it.
        var ndc = pose.projection(.05f, 256, new Matrix4f())
                .mul(pose.inverseView(new Matrix4f()).invert()).transformProject(point(.5, .5, 0).toVector3f());
        double x = (ndc.x + 1) * WIDTH / 2, y = (1 - ndc.y) * HEIGHT / 2;
        var playerHit = Minecraft.getInstance().hitResult;
        var raw = MinecraftCameras.pickBlock(baseline, x, y, WIDTH, HEIGHT);
        var event = MinecraftCameras.click(filtered, x / 2, y / 2, WIDTH / 2, HEIGHT / 2, 0).orElseThrow();
        var hit = event.result();
        var playerCamera = ((PlayerCameraAccessor) Minecraft.getInstance().gameRenderer).lattice$playerCamera();
        if (lastClick != event || event.button() != 0 || clicks != phase + 1
                || !hit.playerCameraOffset().equals(hit.location().subtract(playerCamera.getPosition()))
                || hit.rayStart().distanceTo(hit.rayEnd()) < 12 || hit.isHit() != hit.holder().isPresent()
                || MinecraftCameras.click(filtered, -1, y, WIDTH, HEIGHT, 0).isPresent())
            throw new IllegalStateException("Camera click payload or dispatch mismatch in phase " + phase);
        boolean expected = switch (phase) {
            case 0 -> hit.blockHolder().orElseThrow().value() == Blocks.WHITE_CONCRETE
                    && hit.blockPos().equals(anchor.offset(0, 0, 2));
            case 1, 3 -> hit.blockHolder().orElseThrow().value() == Blocks.OAK_LOG && hit.blockPos().equals(anchor);
            default -> !hit.isHit() && hit.hitResult().getType() == HitResult.Type.MISS;
        };
        if (!expected || raw.getType() != HitResult.Type.BLOCK || !raw.getBlockPos().equals(anchor)
                || Minecraft.getInstance().hitResult != playerHit)
            throw new IllegalStateException("Camera pick mismatch in phase " + phase
                    + ": baseline=" + raw + ", filtered=" + hit.hitResult());
        var pig = pose.projection(.05f, 256, new Matrix4f()).mul(pose.inverseView(new Matrix4f()).invert())
                .transformProject(point(4.5, 1.6, .4).toVector3f());
        var target = MinecraftCameras.pick(filtered, (pig.x + 1) * WIDTH / 2, (1 - pig.y) * HEIGHT / 2,
                WIDTH, HEIGHT).orElseThrow();
        if (target.entityHolder().isPresent() != (phase != 0) || clicks != phase + 1
                || phase != 0 && target.entityTypeHolder().orElseThrow().value() != EntityType.PIG)
            throw new IllegalStateException("Camera entity filter or silent pick mismatch in phase " + phase);
    }

    private static Object terrainStorage() {
        try {
            // This development smoke test uses the mapped storage fields that allChanged replaces.
            boolean sodium = ModList.get().isLoaded("sodium");
            Object owner = sodium ? SodiumWorldRenderer.instance() : Minecraft.getInstance().levelRenderer;
            if (terrainField == null) {
                terrainField = sodium ? SodiumWorldRenderer.class.getDeclaredField("renderSectionManager")
                        : LevelRenderer.class.getDeclaredField("viewArea");
                terrainField.setAccessible(true);
            }
            return java.util.Objects.requireNonNull(terrainField.get(owner), "Missing terrain storage");
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException("Cannot inspect camera terrain storage", failure);
        }
    }

    private static Vec3 point(double x, double y, double z) {
        return new Vec3(anchor.getX() + x, anchor.getY() + y, anchor.getZ() + z);
    }

    private static int difference(byte[] pixels, Vec3 world) {
        Matrix4f projection = pose.projection(.05f, 256, new Matrix4f());
        projection.mul(pose.inverseView(new Matrix4f()).invert());
        Vector3f ndc = projection.transformProject(world.toVector3f());
        int x = (int) ((ndc.x + 1) * WIDTH / 2);
        int y = (int) ((1 - ndc.y) * HEIGHT / 2);
        int difference = 0;
        for (int row = y - 3; row <= y + 3; row++) {
            for (int column = x - 3; column <= x + 3; column++) {
                int pixel = (row * WIDTH + column) * 4;
                for (int channel = 0; channel < 3; channel++) {
                    difference += Math.abs((baselinePixels[pixel + channel] & 255) - (pixels[pixel + channel] & 255));
                }
            }
        }
        return difference / (7 * 7 * 3);
    }

    private static void finish(Exception failure) {
        finished = true;
        if (failure == null) LogUtils.getLogger().info("CAMERA_FILTER_SMOKE_PASS {}", java.util.Arrays.toString(lastDifferences));
        else LogUtils.getLogger().error("CAMERA_FILTER_SMOKE_FAIL", failure);
        Minecraft.getInstance().stop();
    }
}
