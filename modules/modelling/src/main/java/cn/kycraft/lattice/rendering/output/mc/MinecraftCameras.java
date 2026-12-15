package cn.kycraft.lattice.rendering.output.mc;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.logging.LogUtils;
import cn.kycraft.lattice.Lattice;
import cn.kycraft.lattice.rendering.output.FrameOutputMode;
import cn.kycraft.lattice.rendering.output.FrameTexture;
import cn.kycraft.lattice.rendering.output.OutputFrame;
import cn.kycraft.lattice.rendering.output.WorldCameraView;
import cn.kycraft.lattice.rendering.output.camera.CameraHandle;
import cn.kycraft.lattice.rendering.output.camera.CameraRenderSettings;
import cn.kycraft.lattice.rendering.output.camera.OwnedCamera;
import cn.kycraft.lattice.rendering.output.camera.CameraSource;
import cn.kycraft.lattice.rendering.output.camera.CameraTarget;
import cn.kycraft.lattice.rendering.output.camera.CameraProjection;
import cn.kycraft.lattice.rendering.output.camera.CameraFollowSettings;
import cn.kycraft.lattice.rendering.output.camera.CameraType;
import cn.kycraft.lattice.mixins.modelling.PlayerCameraAccessor;
import net.minecraft.world.entity.Entity;
import net.minecraft.client.Minecraft;
import net.minecraft.world.phys.BlockHitResult;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;

import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Supplier;

/** One-call camera creation; the returned handle owns both the producer and its output. */
@EventBusSubscriber(modid = Lattice.MODID, value = Dist.CLIENT)
public final class MinecraftCameras {
    private static final LinkedHashMap<String, OwnedCamera> CAMERAS = new LinkedHashMap<>();
    private static final Set<OwnedCamera> PLAYER_OUTPUTS = new LinkedHashSet<>();
    private static float playerFov = Float.NaN;
    private MinecraftCameras() {}

    /** Each handle subscribes independently to the same native final frame. */
    public static CameraHandle createPlayer(Consumer<OutputFrame<FrameTexture>> consumer) {
        RenderSystem.assertOnRenderThread();
        Objects.requireNonNull(consumer);
        String viewId = MinecraftFrameOutputs.MAIN_VIEW;
        OwnedCamera[] owner = new OwnedCamera[1];
        var output = new PlayerOutput(frame -> {
            try { consumer.accept(frame); }
            catch (RuntimeException failure) { owner[0].fail(failure); throw failure; }
        });
        var camera = new OwnedCamera(viewId, new CameraSource.Player(MinecraftCameras::playerPose),
                output, output, RenderSystem::assertOnRenderThread, () -> PLAYER_OUTPUTS.remove(owner[0]));
        owner[0] = camera;
        PLAYER_OUTPUTS.add(camera);
        return camera;
    }

    /**
     * Select a block in a detached camera's latest rendered view, on the render thread.
     * Use top-left coordinates relative to the displayed image (exclude letterboxing);
     * x/y and width/height must use the same units. A paused, unavailable or off-image
     * view returns MISS. This never replaces the player's hitResult or sends an interaction.
     */
    public static BlockHitResult pickBlock(CameraHandle camera, double x, double y, double width, double height) {
        var picker = picker(camera);
        return picker == null ? CameraPicking.miss() : picker.pickBlock(x, y, width, height);
    }

    /** Query blocks and entities without posting an event. Empty means there is no usable ray, not a MISS. */
    public static Optional<GodViewPickResult> pick(CameraHandle camera, double x, double y, double width, double height) {
        var picker = picker(camera);
        if (picker == null) return Optional.empty();
        // getMainCamera() is redirected to the detached camera during world rendering and output callbacks.
        var access = (PlayerCameraAccessor) Minecraft.getInstance().gameRenderer;
        return picker.pick(x, y, width, height, access.lattice$playerCamera().getPosition());
    }

    /** Forward a mouse press from an embedded image. Never invokes vanilla mining or use actions. */
    public static Optional<GodViewClickEvent> click(CameraHandle camera, double x, double y,
                                                    double width, double height, int button) {
        return pick(camera, x, y, width, height).map(hit -> new GodViewClickEvent(camera, button, hit).post());
    }

    /** Changes only future picks for this camera, never entity physics or terrain meshes. */
    public static void setEntityPickRule(CameraHandle camera, CameraEntityPickRule rule) {
        var picker = picker(camera);
        if (picker == null) throw new IllegalStateException("Expected an open Minecraft camera");
        picker.rule = Objects.requireNonNull(rule);
    }

    private static CameraPicking picker(CameraHandle camera) {
        RenderSystem.assertOnRenderThread();
        if (camera instanceof MinecraftFrameWindows.WindowCamera window) camera = window.delegate();
        if (camera.type() == CameraType.PLAYER)
            throw new UnsupportedOperationException("Use Minecraft.hitResult for the player camera");
        return CAMERAS.get(camera.viewId()) == camera ? MinecraftWorldViews.picking(camera.viewId()) : null;
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void capturePicking(RenderLevelStageEvent event) {
        MinecraftWorldViews.capturePicking(event);
    }

    /** Sets the rules on a free or fixed camera. Use {@link CameraRenderFilter#ALL} to clear them. */
    public static void setRenderFilter(CameraHandle camera, CameraRenderFilter filter) {
        RenderSystem.assertOnRenderThread();
        if (camera instanceof MinecraftFrameWindows.WindowCamera window) {
            window.setRenderFilter(filter);
            return;
        }
        if (camera.type() == CameraType.PLAYER)
            throw new UnsupportedOperationException("Player camera renders the shared host view");
        if (CAMERAS.get(camera.viewId()) != camera)
            throw new IllegalStateException("Expected an open Minecraft camera");
        MinecraftWorldViews.setRenderFilter(camera.viewId(), filter);
    }

    public static CameraHandle createFree(String viewId, WorldCameraView pose, CameraRenderSettings settings,
                                          Consumer<OutputFrame<FrameTexture>> consumer) {
        Objects.requireNonNull(pose);
        return createFree(viewId, () -> pose, settings, consumer);
    }
    public static CameraHandle createFree(String viewId, Supplier<WorldCameraView> pose, CameraRenderSettings settings,
                                          Consumer<OutputFrame<FrameTexture>> consumer) {
        return createDetached(viewId, new CameraSource.Free(pose), settings, consumer);
    }
    public static CameraHandle createFree(String viewId, WorldCameraView pose, Consumer<OutputFrame<FrameTexture>> consumer) {
        return createFree(viewId, pose, CameraRenderSettings.defaults(), consumer);
    }
    public static CameraHandle createFree(String viewId, Supplier<WorldCameraView> pose, Consumer<OutputFrame<FrameTexture>> consumer) {
        return createFree(viewId, pose, CameraRenderSettings.defaults(), consumer);
    }

    public static CameraHandle createFixed(String viewId, Entity entity, CameraProjection projection,
                                           CameraRenderSettings settings, Consumer<OutputFrame<FrameTexture>> consumer) {
        return createFixed(viewId, MinecraftCameraTargets.entity(entity), projection, CameraFollowSettings.defaults(), settings, consumer);
    }
    public static CameraHandle createFixed(String viewId, Supplier<? extends Entity> entity, CameraProjection projection,
                                           CameraRenderSettings settings, Consumer<OutputFrame<FrameTexture>> consumer) {
        return createFixed(viewId, MinecraftCameraTargets.entity(entity), projection, CameraFollowSettings.defaults(), settings, consumer);
    }
    public static CameraHandle createFixed(String viewId, CameraTarget target, CameraProjection projection,
                                           CameraRenderSettings settings, Consumer<OutputFrame<FrameTexture>> consumer) {
        return createFixed(viewId, target, projection, CameraFollowSettings.defaults(), settings, consumer);
    }
    public static CameraHandle createFixed(String viewId, CameraTarget target, CameraProjection projection,
                                           CameraFollowSettings follow, CameraRenderSettings settings,
                                           Consumer<OutputFrame<FrameTexture>> consumer) {
        return createDetached(viewId, new CameraSource.Fixed(target, projection, follow), settings, consumer);
    }

    public static CameraHandle create(String viewId, WorldCameraView pose, Consumer<OutputFrame<FrameTexture>> consumer) {
        Objects.requireNonNull(pose);
        return create(viewId, () -> pose, consumer);
    }

    public static CameraHandle create(String viewId, Supplier<WorldCameraView> pose,
                                      Consumer<OutputFrame<FrameTexture>> consumer) {
        return create(viewId, pose, CameraRenderSettings.defaults(), consumer);
    }

    public static CameraHandle create(String viewId, WorldCameraView pose,
                                      CameraRenderSettings settings, Consumer<OutputFrame<FrameTexture>> consumer) {
        Objects.requireNonNull(pose);
        return create(viewId, () -> pose, settings, consumer);
    }

    public static CameraHandle create(String viewId, Supplier<WorldCameraView> pose,
                                      CameraRenderSettings settings, Consumer<OutputFrame<FrameTexture>> consumer) {
        return createFree(viewId, pose, settings, consumer);
    }

    private static CameraHandle createDetached(String viewId, CameraSource source,
                                               CameraRenderSettings settings, Consumer<OutputFrame<FrameTexture>> consumer) {
        RenderSystem.assertOnRenderThread();
        Objects.requireNonNull(source); Objects.requireNonNull(consumer);
        if (MinecraftFrameOutputs.MAIN_VIEW.equals(viewId) || CAMERAS.containsKey(viewId)) {
            throw new IllegalArgumentException("Duplicate camera: " + viewId);
        }
        OwnedCamera[] owner = new OwnedCamera[1];
        var producer = MinecraftWorldViews.registerWhenAvailable(viewId,
                () -> owner[0].sampleAvailablePose(Minecraft.getInstance().getTimer().getGameTimeDeltaPartialTick(true)).orElse(null), settings);
        try {
            var output = MinecraftFrameOutputs.open(viewId, FrameOutputMode.OFFSCREEN_ONLY, frame -> {
                try { consumer.accept(frame); }
                catch (RuntimeException failure) { owner[0].fail(failure); throw failure; }
            });
            var camera = new OwnedCamera(viewId, source, new OwnedCamera.Producer() {
                public void setEnabled(boolean enabled) { producer.setEnabled(enabled); }
                public boolean isClosed() { return producer.isClosed(); }
                public java.util.Optional<Throwable> failure() { return producer.failure(); }
                public java.util.Optional<CameraRenderSettings> renderSettings() { return java.util.Optional.of(producer.renderSettings()); }
                public void updateRenderSettings(CameraRenderSettings settings) { producer.updateRenderSettings(settings); }
                public void close() { producer.close(); }
            }, new OwnedCamera.Output() {
                public boolean isClosed() { return output.isClosed(); }
                public void setReceiving(boolean receiving) { output.setReceiving(receiving); }
                public void close() throws Exception { output.close(); }
            }, RenderSystem::assertOnRenderThread, () -> CAMERAS.remove(viewId, owner[0]));
            owner[0] = camera;
            CAMERAS.put(viewId, camera);
            return camera;
        } catch (RuntimeException failure) {
            producer.close();
            throw failure;
        }
    }

    private static WorldCameraView playerPose(float partialTick) {
        var mc = Minecraft.getInstance();
        var access = (PlayerCameraAccessor) mc.gameRenderer;
        var camera = access.lattice$playerCamera();
        var position = camera.getPosition();
        float fov = playerVerticalFov();
        return new WorldCameraView(position.x, position.y, position.z, camera.getYRot(), camera.getXRot(), camera.getRoll(),
                Math.clamp(fov, Math.nextUp(0f), Math.nextDown(180f)),
                Math.max(1, mc.getWindow().getWidth()), Math.max(1, mc.getWindow().getHeight()));
    }

    public static float playerVerticalFov() {
        return playerFov > 0 && playerFov < 180 ? playerFov : Minecraft.getInstance().options.fov().get();
    }

    /** Mixin entry: retain the actual native projection FOV without firing the host's FOV event twice. */
    public static void capturePlayerFov(double fov) { playerFov = (float) fov; }

    /** Pausing removes this subscription; it leaves the player's normal presentation running. */
    private static final class PlayerOutput implements OwnedCamera.Producer, OwnedCamera.Output {
        private final Consumer<OutputFrame<FrameTexture>> consumer;
        private cn.kycraft.lattice.rendering.output.FrameOutputRouter<FrameTexture>.Registration subscription;
        private boolean closed;
        private boolean receiving = true;
        PlayerOutput(Consumer<OutputFrame<FrameTexture>> consumer) { this.consumer = consumer; setEnabled(true); }
        public void setEnabled(boolean enabled) {
            if (closed) throw new IllegalStateException("Player output closed");
            if (enabled) {
                if (subscription == null) subscription = MinecraftFrameOutputs.open(FrameOutputMode.MIRROR, consumer);
                subscription.setReceiving(receiving);
            } else if (subscription != null) {
                var previous = subscription;
                subscription = null;
                try { previous.close(); } catch (Exception failure) { throw new IllegalStateException("Cannot pause player output", failure); }
            }
        }
        public void setReceiving(boolean receiving) {
            this.receiving = receiving;
            if (subscription != null) subscription.setReceiving(receiving);
        }
        public boolean isClosed() { return closed || (subscription != null && subscription.isClosed()); }
        public void close() throws Exception {
            if (closed) return;
            closed = true;
            if (subscription != null) { var previous = subscription; subscription = null; previous.close(); }
        }
    }

    @SubscribeEvent public static void tick(ClientTickEvent.Post event) {
        var mc = Minecraft.getInstance();
        if (mc.level == null || mc.isPaused()) return;
        for (var camera : CAMERAS.values().toArray(OwnedCamera[]::new)) camera.tick(1f / 20f);
    }

    /** Close every camera before renderer/window teardown. */
    public static void shutdown() {
        RenderSystem.assertOnRenderThread();
        for (OwnedCamera camera : PLAYER_OUTPUTS.toArray(OwnedCamera[]::new)) close(camera);
        for (OwnedCamera camera : CAMERAS.values().toArray(OwnedCamera[]::new)) close(camera);
    }

    private static void close(OwnedCamera camera) {
        try { camera.close(); }
        catch (Exception failure) { LogUtils.getLogger().error("Cannot release camera {}", camera.viewId(), failure); }
    }
}
