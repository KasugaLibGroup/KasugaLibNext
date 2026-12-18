package cn.kycraft.lattice.rendering.models.mc.backend;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import cn.kycraft.lattice.rendering.effect.WorldRenderPipelineContext;
import cn.kycraft.lattice.rendering.models.mc.scene.DiscardedVertices;
import cn.kycraft.lattice.rendering.models.mc.backend.data_type.LatticeShaderInstance;
import cn.kycraft.lattice.rendering.models.mc.backend.data_type.MCRenderableContext;
import cn.kycraft.lattice.rendering.models.mc.compat.iris.IrisCompat;
import cn.kycraft.lattice.rendering.models.mc.util.RotHelper;
import cn.kycraft.lattice.rendering.models.uml.backend.Backend;
import cn.kycraft.lattice.rendering.models.uml.backend.BackendContext;
import cn.kycraft.lattice.rendering.models.uml.backend.DepthBias;
import cn.kycraft.lattice.rendering.models.uml.bridge.Bridge;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ModelInstance;
import cn.kycraft.lattice.rendering.models.uml.dynamic.animation.scope.FrameInputSnapshot;
import cn.kycraft.lattice.rendering.models.uml.dynamic.animation.scope.RenderFrameToken;
import cn.kycraft.lattice.rendering.models.uml.dynamic.animation.scope.RenderSampleContext;
import cn.kycraft.lattice.rendering.models.uml.dynamic.SkeletonInstance;
import cn.kycraft.lattice.rendering.models.uml.dynamic.RootTransformDriver;
import cn.kycraft.lattice.rendering.models.uml.framework.schedule.ModelRenderScheduling;
import cn.kycraft.lattice.rendering.models.uml.framework.schedule.RenderScheduler;
import cn.kycraft.lattice.rendering.models.uml.framework.schedule.FrameSampleCache;
import cn.kycraft.lattice.rendering.models.uml.framework.schedule.AnimationLod;
import cn.kycraft.lattice.rendering.output.mc.MinecraftWorldViews;
import cn.kycraft.lattice.rendering.models.uml.math.QuaternionHelper;
import cn.kycraft.lattice.rendering.models.uml.math.Transform;
import cn.kycraft.lattice.rendering.models.uml.structure.basic.Vertex;
import cn.kycraft.lattice.rendering.models.uml.structure.skeleton.Bone;
import lombok.Getter;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3d;
import org.joml.Vector3dc;
import org.joml.Vector3f;

import java.util.Map;
import java.util.Objects;
import java.util.IdentityHashMap;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Vector;
import java.util.function.Predicate;
import java.util.concurrent.ExecutorService;

import static java.util.concurrent.Executors.newFixedThreadPool;

public class MCBackend extends Backend<MCBridge, BackendInstance, MCBackendContext, MCBackend.BackendTransform> implements AutoCloseable {

    @Getter
    public final ExecutorService executor;

    private float t = 0;
    private final GlobalModelBatcher globalBatcher = new GlobalModelBatcher();
    private final OitRenderer oitRenderer = new OitRenderer();
    private final LayeredTransparency layeredTransparency = new LayeredTransparency(this);
    private final FrameSampleCache<ModelInstance> sampledThisFrame = new FrameSampleCache<>();
    private Object renderFrameToken = new Object();
    private long frameNumber;
    private final Map<ModelInstance, PoseBounds> boundsCache = new IdentityHashMap<>();

    /** Private stock draw metadata. Public beforeRender results remain independent mutable snapshots. */
    static final class RootMetadata {
        private final Matrix4f matrix = new Matrix4f();
        private final Vector3d origin = new Vector3d();
        private final Vector3d currentOrigin = new Vector3d();
        private final Vector3d probe = new Vector3d();
        private boolean hasProbe;
        private BackendTransform cached;

        BackendTransform resolve(ModelInstance model) {
            SkeletonInstance skeleton = model.getSkeletonInstance();
            RootTransformDriver driver = model.getRootTransformDriver();
            Vector3dc light = driver == null ? null : driver.worldLightPosition();
            Transform root = skeleton.getTransform();
            skeleton.getWorldOrigin(currentOrigin);
            // Neither the mutable root nor a driver's light point is keyed by the pose version.
            if (cached != null && matrix.equals(root.transform()) && origin.equals(currentOrigin)
                    && hasProbe == (light != null) && (light == null || probe.equals(light))) {
                return cached;
            }
            BackendTransform result = MCRenderableContext.toBackendTransform(root, currentOrigin, light);
            matrix.set(root.transform());
            origin.set(currentOrigin);
            hasProbe = light != null;
            if (hasProbe) probe.set(light);
            cached = result;
            return result;
        }
    }

    /** Camera-independent bounds reused by every material pass and view of a pose. */
    static final class PoseBounds {
        private final RootMetadata rootMetadata = new RootMetadata();
        private final Vector3f min = new Vector3f();
        private final Vector3f max = new Vector3f();
        private final Vector3d origin = new Vector3d(Double.NaN);
        private final Vector3d currentOrigin = new Vector3d();
        private final Vector3f fallbackPosition = new Vector3f(Float.NaN);
        private final float margin;
        private long version = -1;
        private AABB box;
        private boolean fallback;
        private AnimationLod.Tracker lod;
        private boolean sample = true;

        PoseBounds(ModelInstance model) {
            min.set(Float.MAX_VALUE);
            max.set(-Float.MAX_VALUE);
            Vertex[] vertices = model.getModel().getVertices();
            for (Vertex vertex : vertices) {
                min.min(vertex.getPosition());
                max.max(vertex.getPosition());
            }
            margin = vertices.length == 0 ? 0 : max.distance(min) * .5f;
        }

        AABB resolve(ModelInstance model, @Nullable Vector3f position) {
            SkeletonInstance skeleton = model.getSkeletonInstance();
            long currentVersion = skeleton.getVersion();
            skeleton.getWorldOrigin(currentOrigin);
            boolean originChanged = !origin.equals(currentOrigin, 0.0);
            boolean fallbackPositionChanged = fallback && (position == null || !fallbackPosition.equals(position));
            if (box != null && version == currentVersion && !originChanged && !fallbackPositionChanged) return box;

            if (box == null || version != currentVersion) {
                min.set(Float.MAX_VALUE);
                max.set(-Float.MAX_VALUE);
                fallback = !scanEvaluatedBounds(model, min, max);
            }
            if (fallback) {
                // This transform is owned by the host and may move without a pose version change.
                if (position == null) return null;
                // Preserve the static root box as well as the common frustum padding below.
                min.set(position).sub(margin, margin, margin);
                max.set(position).add(margin, margin, margin);
                fallbackPosition.set(position);
            }
            origin.set(currentOrigin);
            version = currentVersion;
            box = new AABB(origin.x + min.x - margin, origin.y + min.y - margin, origin.z + min.z - margin,
                    origin.x + max.x + margin, origin.y + max.y + margin, origin.z + max.z + margin);
            return box;
        }

        void observe(ModelInstance model, MCBackendContext context, long frame, double distanceSquared) {
            AnimationLod policy = model.getAnimationLod();
            sample = true;
            if (policy.interval() == 1 || context.getCamera() == null || context.getItemLighting() != null
                    || context.getProjectionMatrix() == null || model.getRootTransformDriver() != null
                    || model.getAnimationRenderPort() != null || model.isFrameSamplePrepared()
                    || model.getSkeletonInstance().getRelaxation() != null) {
                lod = null;
                return;
            }
            if (lod == null) lod = new AnimationLod.Tracker();
            double radius = min.distance(max) * .5 + margin;
            double depth = Math.sqrt(distanceSquared) - radius;
            double fraction = depth <= 0 ? 1 : radius * Math.abs(context.getProjectionMatrix().m11()) / depth;
            sample = lod.observe(frame, policy, depth > 0 && policy.reduced(distanceSquared, fraction));
        }
    }

    public MCBackend() {
        executor = newFixedThreadPool(Runtime.getRuntime().availableProcessors());
    }

    public RenderScheduler<ModelInstance> getScheduler() {
        return ModelRenderScheduling.scheduler();
    }

    @Override
    protected MCRenderableContext createContext(MCBridge bridge, ModelInstance instance) {
        return new MCRenderableContext(bridge, instance,
                model -> bridge.createRenderable(model, executor));
    }

    @Override
    public void add(Object key, MCBridge bridge, ModelInstance instance) {
        super.add(key, bridge, instance);
        if (cn.kycraft.lattice.rendering.models.mc.dynamic.ModelParticleRuntime.module(instance) != null
                || cn.kycraft.lattice.rendering.models.mc.dynamic.ModelLightRuntime.module(instance) != null)
            cn.kycraft.lattice.rendering.models.mc.dynamic.MinecraftModelRuntime.register(instance);
    }

    @Override
    public void render(BackendContext<MCBridge, BackendInstance, MCBackendContext, BackendTransform> renderable, MCBackendContext context) {
        render(renderable, context, ModelRenderPass.OPAQUE);
    }

    private void render(BackendContext<MCBridge, BackendInstance, MCBackendContext, BackendTransform> renderable,
                        MCBackendContext context, ModelRenderPass pass) {
        render(renderable, context, pass, RenderState.getRenderType(pass), OitRenderer.NORMAL);
    }

    private void render(BackendContext<MCBridge, BackendInstance, MCBackendContext, BackendTransform> renderable,
                        MCBackendContext context, ModelRenderPass pass, RenderType renderType,
                        int oitMode) {
        render(renderable, context, pass, renderType, oitMode, null);
    }

    private void render(BackendContext<MCBridge, BackendInstance, MCBackendContext, BackendTransform> renderable,
                        MCBackendContext context, ModelRenderPass pass, RenderType renderType,
                        int oitMode, @Nullable List<PreparedModelDraw> prepared) {
        checkOpen();
        ModelInstance model = renderable.getModelInstance();
        if (model.isClosed() || !getScheduler().shouldRender(model)) return;

        // A host can publish a new root while its model is offscreen. Refresh
        // the evaluated bounds before testing them, even on the first frame back.
        if (model.getRootTransformDriver() != null && sampleOnce(model, context)) {
            model.prepareRenderFrame(renderFrameToken);
        }
        PoseBounds bounds = boundsCache.computeIfAbsent(model, PoseBounds::new);
        boolean stock = renderable.getClass() == MCRenderableContext.class && model.getClass() == ModelInstance.class;
        BackendTransform transform = stock ? bounds.rootMetadata.resolve(model) : renderable.beforeRender(context);
        if (!isInView(model, bounds, transform, context)) return;

        if (stock && sampledThisFrame.hasSampled(model)) {
            BackendInstance allocated = renderable.peekRenderable();
            if (allocated != null && allocated.getClass() == BackendInstance.class && allocated.getModel() == model
                    && allocated.skipPreparedEmptyPass(pass, renderFrameToken)) {
                return;
            }
        }

        PoseStack poseStack = context.getPoseStack();
        poseStack.pushPose();
        try {
            // Animation is sampled once per rendered frame. Configured ragdoll
            // physics is advanced by MinecraftRagdollRuntime independently of
            // render visibility; tying it to this method froze culled instances.
            if (sampleOnce(model, context)) {
                transform = stock ? bounds.rootMetadata.resolve(model) : renderable.beforeRender(context);
            }
            Vec3 cameraPosition = context.getCamera() == null ? Vec3.ZERO : context.getCamera().getPosition();
            var worldOrigin = model.getSkeletonInstance().getWorldOrigin();
            // Compose camera-relative translation in double before it enters the
            // float pose matrix. Origin-local skeletons therefore never subtract
            // two huge float values during rendering.
            Vector3f cameraRelativeOrigin = cameraRelativeOrigin(worldOrigin, cameraPosition);
            poseStack.translate(cameraRelativeOrigin.x, cameraRelativeOrigin.y, cameraRelativeOrigin.z);

            LightData lightData;
            int overlay;
            float emissive;
            if (transform != null) {
                if (transform.isAppliesTransform()) {
                    transform.applyTransform(poseStack);
                }
                lightData = resolveLightData(transform, context);
                overlay = transform.getOverlay();
                emissive = transform.emissiveStrength;
            } else {
                lightData = new LightData(0, 0, LightTexture.FULL_BLOCK, (float) Math.abs(Math.sin(t)));
                t += 0.05f;
                overlay = OverlayTexture.NO_OVERLAY;
                emissive = 1f;
            }

            MCBackendContext.ItemLighting itemLighting = context.getItemLighting();
            if (itemLighting != null) {
                lightData = new LightData(0, 0, itemLighting.packedLight(), 1f);
                overlay = itemLighting.packedOverlay();
            }

            BackendInstance instance = renderable.apply();
            instance.setLighting(itemLighting == null
                    ? ModelLighting.world(model.getLightingMode(), context.getLevel())
                    : ModelLighting.item(model.getLightingMode()));
            instance.renderInFrame(renderFrameToken);
            float ambientLightEnhancement = effectiveAmbientLightEnhancement(
                    model, BackendInstance.isIrisEnabled());
            instance.updateLightData(lightData.packedLight(), overlay, lightData.brightness());
            if (prepared != null) {
                if (instance.prepareDraw(pass, renderType)) {
                    prepared.add(new PreparedModelDraw(instance, poseStack.last().copy(),
                            emissive, ambientLightEnhancement, model.getDepthBias(), instance.lighting()));
                }
            } else if (pass != ModelRenderPass.TRANSLUCENT && globalBatcher.isCollecting()
                    && globalBatcher.submit(instance, pass, poseStack.last().pose(), poseStack.last().normal(),
                    emissive, ambientLightEnhancement)) {
                // The opaque/mask batch is flushed before any translucent pass.
                // This preserves pass order even though both paths share a global
                // batching implementation.
            } else {
                instance.drawBuffer(pass, poseStack.last(), renderType,
                        context.getModelViewMatrix(), context.getProjectionMatrix(), emissive,
                        ambientLightEnhancement, oitMode);
            }

        } finally { poseStack.popPose(); }
    }

    /** Capture mounts intersecting the light volumes, including casters outside the eye frustum. */
    public void collectShadows(WorldRenderPipelineContext world, ModelShadowBatch batch, Predicate<AABB> intersects) {
        if (getRenderingObjects().isEmpty()) return;
        PoseStack pose = new PoseStack();
        MCBackendContext context = new MCBackendContext(DiscardedVertices.INSTANCE, pose, world.renderBuffers(),
                world.bufferSource(), world.camera(), null, world.modelViewMatrix(), world.projectionMatrix(),
                world.renderTick(), world.partialTick(), world.level());
        for (BackendContext<MCBridge, BackendInstance, MCBackendContext, BackendTransform> mounted
                : new ArrayList<>(getRenderingObjects().values())) {
            ModelInstance model = mounted.getModelInstance();
            if (!mounted.isRender() || model.isClosed() || !getScheduler().shouldRender(model)) continue;
            if (model.getRootTransformDriver() != null && sampleOnce(model, context)) {
                model.prepareRenderFrame(renderFrameToken);
            }
            PoseBounds bounds = boundsCache.computeIfAbsent(model, PoseBounds::new);
            boolean stock = mounted.getClass() == MCRenderableContext.class && model.getClass() == ModelInstance.class;
            BackendTransform transform = stock ? bounds.rootMetadata.resolve(model) : mounted.beforeRender(context);
            AABB box = bounds.resolve(model, transform == null ? null : transform.getPosition());
            if (box != null && !intersects.test(box)) continue;
            if (sampleOnce(model, context)) {
                transform = stock ? bounds.rootMetadata.resolve(model) : mounted.beforeRender(context);
            }
            Vector3f origin = cameraRelativeOrigin(model.getSkeletonInstance().getWorldOrigin(), world.camera().getPosition());
            pose.pushPose();
            try {
                pose.translate(origin.x, origin.y, origin.z);
                if (transform != null && transform.isAppliesTransform()) transform.applyTransform(pose);
                BackendInstance instance = mounted.apply();
                instance.renderInFrame(renderFrameToken);
                for (ModelRenderPass pass : ModelRenderPass.values()) {
                    if (instance.prepareDraw(pass, RenderState.getRenderType(false, pass))) {
                        batch.record(instance, pose.last(), pass);
                    }
                }
            } finally {
                pose.popPose();
            }
        }
    }

    /** Frame-local capture: callbacks, culling, lighting, morphs and uploads run once. */
    List<PreparedModelDraw> prepareTranslucent(MCBackendContext context) {
        List<PreparedModelDraw> draws = new ArrayList<>();
        for (var renderable : new ArrayList<>(getRenderingObjects().values())) {
            if (renderable.isRender()) {
                render(renderable, context, ModelRenderPass.TRANSLUCENT,
                        RenderState.getRenderType(ModelRenderPass.TRANSLUCENT), OitRenderer.NORMAL, draws);
            }
        }
        return draws;
    }

    record PreparedModelDraw(BackendInstance instance, PoseStack.Pose pose,
                             float emissive, float ambientLightEnhancement,
                             DepthBias depthBias, ModelLighting lighting) {
        PreparedModelDraw(BackendInstance instance, PoseStack.Pose pose,
                          float emissive, float ambientLightEnhancement, DepthBias depthBias) {
            this(instance, pose, emissive, ambientLightEnhancement, depthBias, instance.lighting());
        }

        void draw(MCBackendContext context, int mode) {
            draw(context, RenderState.getRenderType(false, ModelRenderPass.OPAQUE), mode);
        }

        void draw(MCBackendContext context, RenderType renderType, int mode) {
            instance.setLighting(lighting);
            instance.drawPreparedBuffer(ModelRenderPass.TRANSLUCENT, pose, renderType,
                    context.getModelViewMatrix(), context.getProjectionMatrix(),
                    emissive, ambientLightEnhancement, mode, depthBias);
        }
    }

    static float effectiveAmbientLightEnhancement(ModelInstance model, boolean irisEnabled) {
        return irisEnabled ? 1f : model.getAmbientLightEnhancement();
    }

    static LightData resolveLightData(BackendTransform transform, MCBackendContext context) {
        MCBackendContext.ItemLighting itemLighting = context.getItemLighting();
        return itemLighting == null
                ? transform.getLightAndBrightness(context.getLevel())
                : new LightData(0, 0, itemLighting.packedLight(), 1f);
    }

    private boolean sampleOnce(ModelInstance model, MCBackendContext context) {
        if (!sampledThisFrame.firstSample(model)) return false;
        PoseBounds bounds = boundsCache.get(model);
        if (model.getRootTransformDriver() == null && bounds != null && !bounds.sample) return false;
        model.sample(new RenderSampleContext(new RenderFrameToken(renderFrameToken),
                context.getPartialTickFraction(), FrameInputSnapshot.empty()));
        return true;
    }

    /**
     * The bounds are taken from the live evaluated skeleton. Bone
     * origin-local absolutes include root, IK and physics writeback — because a ragdoll's
     * rendered geometry wanders far from its root transform; testing against
     * static bind-pose bounds culled on-screen ragdolls (they flickered
     * invisible whenever physics dragged the pose outside the authored box).
     */
    private boolean isInView(ModelInstance model, PoseBounds bounds, @Nullable BackendTransform transform,
                             MCBackendContext context) {
        Vector3f position = transform == null ? null : transform.getPosition();
        AABB box = bounds.resolve(model, position);
        if (box == null) return true;
        Vec3 camera = context.getCamera() == null ? null : context.getCamera().getPosition();
        double distanceSquared = 0;
        if (camera != null) {
            distanceSquared = camera.distanceToSqr((box.minX + box.maxX) * .5,
                    (box.minY + box.maxY) * .5, (box.minZ + box.maxZ) * .5);
            if (!getScheduler().withinRenderDistance(model, (float) distanceSquared)) return false;
        }
        Frustum frustum = context.getFrustum();
        if (frustum != null && !frustum.isVisible(box)) return false;
        bounds.observe(model, context, frameNumber, distanceSquared);
        return true;
    }

    static Vector3f cameraRelativeOrigin(org.joml.Vector3dc worldOrigin, Vec3 cameraPosition) {
        return new Vector3f((float) (worldOrigin.x() - cameraPosition.x),
                (float) (worldOrigin.y() - cameraPosition.y),
                (float) (worldOrigin.z() - cameraPosition.z));
    }

    /**
     * Scans every evaluated bone's origin-local position into {@code min}/{@code max}.
     * Returns false when nothing has been evaluated yet. Package-private so
     * the extent math stays unit-testable without Minecraft types.
     */
    static boolean scanEvaluatedBounds(ModelInstance model, Vector3f min, Vector3f max) {
        Map<Bone, Transform> absolute = model.getSkeletonInstance().getAbsoluteTransforms();
        if (absolute.isEmpty()) return false;
        float minX = min.x, minY = min.y, minZ = min.z;
        float maxX = max.x, maxY = max.y, maxZ = max.z;
        for (Transform transform : absolute.values()) {
            Matrix4f m = transform.transform();
            float x = m.m30(), y = m.m31(), z = m.m32();
            minX = Math.min(minX, x);
            minY = Math.min(minY, y);
            minZ = Math.min(minZ, z);
            maxX = Math.max(maxX, x);
            maxY = Math.max(maxY, y);
            maxZ = Math.max(maxZ, z);
        }
        min.set(minX, minY, minZ);
        max.set(maxX, maxY, maxZ);
        return true;
    }

    @Override
    public void renderAllObjects(MCBackendContext context) {
        renderAllObjects(context, ModelRenderPass.OPAQUE, true, false);
        renderAllObjects(context, ModelRenderPass.MASK, false, false);
        renderAllObjects(context, ModelRenderPass.TRANSLUCENT, false, true);
    }

    /**
     * Renders one material pass. The frame is flipped once before OPAQUE and
     * the sampled-instance cache is shared by all views of a multi-view frame, so a
     * model mounted through a vanilla renderer is sampled at most once even
     * though its geometry can participate in multiple passes. Native BLEND
     * rendering selects WBOIT; unsupported paths use the sorted fallback.
     */
    public void renderAllObjects(MCBackendContext context, ModelRenderPass pass,
                                 boolean frameStart, boolean frameEnd) {
        checkOpen();
        if (frameStart) {
            Object sharedFrame = MinecraftWorldViews.currentFrameToken();
            Object nextFrame = sharedFrame == null ? new Object() : sharedFrame;
            if (renderFrameToken != nextFrame) frameNumber++;
            sampledThisFrame.beginFrame(nextFrame);
            renderFrameToken = nextFrame;
            globalBatcher.beginFrame();
            layeredTransparency.beginFrame();
            getScheduler().flipFrame();
        }

        try {
            if (IrisCompat.isUsingShaderPack() && !IrisCompat.supportsModelRendering()) {
                if (!getRenderingObjects().isEmpty()) IrisCompat.reportUnsupportedModelFormat();
                return;
            }
            if (pass == ModelRenderPass.TRANSLUCENT && layeredTransparency.handled()) return;
            if (pass == ModelRenderPass.TRANSLUCENT && oitRenderer.render(this, context)) {
                return;
            }

            renderObjectsInternal(context, pass, RenderState.getRenderType(pass),
                    OitRenderer.NORMAL, pass == ModelRenderPass.TRANSLUCENT);

            if (pass == ModelRenderPass.MASK && !BackendInstance.isIrisEnabled()) {
                // A PMX texture can contain both opaque skin/cloth and soft
                // alpha edges. Reuse the BLEND geometry, rejecting everything
                // except fully opaque fragments in the native shader. Do this
                // before translucent world blocks and before OIT copies depth,
                // so surfaces behind solid texels never enter the OIT average.
                // Iris shader-pack programs do not implement our alpha split.
                renderObjectsInternal(context, ModelRenderPass.TRANSLUCENT,
                        RenderState.getRenderType(false, ModelRenderPass.OPAQUE),
                        OitRenderer.OPAQUE_COVERAGE, false);
                layeredTransparency.arm(context);
            }
        } finally {
            if (frameEnd) {
                if (MinecraftWorldViews.currentFrameToken() == null)
                    sampledThisFrame.clear();
                globalBatcher.endFrame();
            }
        }
    }

    /**
     * Draws one instance outside the world pass (item display, previews). The caller owns the pose and
     * the projection: the pose is used as-is (no camera-relative rebase), so the instance should sit at
     * the origin and carry no world transform.
     *
     * <p>Intended for instances in {@link cn.kycraft.lattice.rendering.models.mc.backend.schedule.RenderScheduleMode#VANILLA_RENDERER}:
     * the caller marks the instance for the current frame (or uses an {@code ALWAYS} policy) so the
     * scheduling gate lets it through. Sampling is released afterwards because this path has no frame
     * begin/end, so the next draw samples again.
     *
     * @return true when an instance with this model was found and submitted
     */
    public boolean renderInstance(ModelInstance model, MCBackendContext context) {
        checkOpen();
        for (var renderable : new ArrayList<>(getRenderingObjects().values())) {
            if (renderable.getModelInstance() != model || !renderable.isRender()) continue;
            sampledThisFrame.forget(model);       // no beginFrame here: sample on every draw
            render(renderable, context, ModelRenderPass.OPAQUE,
                    RenderState.getRenderType(ModelRenderPass.OPAQUE), OitRenderer.NORMAL, null);
            render(renderable, context, ModelRenderPass.MASK,
                    RenderState.getRenderType(ModelRenderPass.MASK), OitRenderer.NORMAL, null);
            render(renderable, context, ModelRenderPass.TRANSLUCENT,
                    RenderState.getRenderType(ModelRenderPass.TRANSLUCENT), OitRenderer.NORMAL, null);
            sampledThisFrame.forget(model);
            return true;
        }
        return false;
    }

    /**
     * Draws a pass without touching the frame scheduler. OIT instead prepares
     * the BLEND queue once and replays it into both accumulation targets.
     */
    void renderObjectsInternal(MCBackendContext context, ModelRenderPass pass,
                               RenderType renderType, int oitMode, boolean sortTranslucent) {

        boolean batch = pass != ModelRenderPass.TRANSLUCENT
                && !BackendInstance.isIrisEnabled()
                && RenderState.GLOBAL_BATCH_RENDER_TYPE != null;
        try {
            if (batch) {
                globalBatcher.begin(context.getModelViewMatrix(), context.getProjectionMatrix());
            }

            List<BackendContext<MCBridge, BackendInstance, MCBackendContext, BackendTransform>> renderables =
                    new ArrayList<>(getRenderingObjects().values());
            renderables.removeIf(renderable -> !renderable.isRender());
            if (pass == ModelRenderPass.TRANSLUCENT && sortTranslucent) {
                Vec3 camera = context.getCamera() == null ? null : context.getCamera().getPosition();
                if (camera != null) {
                    renderables.sort(Comparator.comparingDouble(
                            renderable -> -renderDistanceSquared(renderable.getModelInstance(), camera)));
                }
            }
            for (BackendContext<MCBridge, BackendInstance, MCBackendContext, BackendTransform> renderable
                    : renderables) {
                render(renderable, context, pass, renderType, oitMode);
            }
        } finally {
            if (batch) {
                globalBatcher.flush();
            }
        }
    }

    private static double renderDistanceSquared(ModelInstance model, Vec3 camera) {
        Vector3d origin = new Vector3d(model.getSkeletonInstance().getWorldOrigin());
        var rootTransform = model.getSkeletonInstance().getTransform();
        if (rootTransform != null && !rootTransform.isIdentity()) {
            Vector3f position = rootTransform.getPosition();
            origin.add(position.x, position.y, position.z);
        }
        double dx = origin.x - camera.x;
        double dy = origin.y - camera.y;
        double dz = origin.z - camera.z;
        return dx * dx + dy * dy + dz * dz;
    }

    @Override
    protected void onContextReleased(BackendContext<MCBridge, BackendInstance, MCBackendContext, BackendTransform> mounted) {
        ModelInstance model = mounted.getModelInstance();
        boundsCache.remove(model);
        sampledThisFrame.forget(model);
        boolean stillMounted = getRenderingObjects().values().stream()
                .anyMatch(context -> context.getModelInstance() == model);
        if (!stillMounted) {
            getScheduler().detach(model);
            if (cn.kycraft.lattice.rendering.models.mc.dynamic.ModelParticleRuntime.module(model) != null
                    || cn.kycraft.lattice.rendering.models.mc.dynamic.ModelLightRuntime.module(model) != null)
                cn.kycraft.lattice.rendering.models.mc.dynamic.MinecraftModelRuntime.unregister(model);
        }
    }

    @Override
    public void close() throws Exception {
        if (isClosed()) return;
        Exception failure = null;
        AutoCloseable[] resources = {super::close, layeredTransparency, oitRenderer, globalBatcher};
        for (AutoCloseable resource : resources) {
            try { resource.close(); }
            catch (Exception cleanup) {
                if (failure == null) failure = cleanup;
                else failure.addSuppressed(cleanup);
            }
        }
        boundsCache.clear();
        sampledThisFrame.clear();
        executor.shutdown();
        if (failure != null) throw failure;
    }

    public record LightData(int blockLight, int skyLight, int packedLight, float brightness) {

        @Override
        public int hashCode() {
            return Objects.hash(blockLight, skyLight, packedLight, brightness);
        }

        @Override
        public boolean equals(Object obj) {
            if (this == obj) return true;
            if (obj == null || getClass() != obj.getClass()) return false;
            LightData other = (LightData) obj;
            return blockLight == other.blockLight &&
                    skyLight == other.skyLight &&
                    packedLight == other.packedLight &&
                    Float.compare(other.brightness, brightness) == 0;
        }
    }

    @Getter
    public static class BackendTransform {

        @Nullable
        private final Vector3f position, rotation, scale;
        @Nullable
        private final Vector3d preciseWorldPosition;
        private final boolean isHurt, isGlowing, enableWorldLightAndBrightness, enableAutoOverlay;
        private final float emissiveStrength, brightness;
        private final int directlyGivenPackedLight, directlyGivenPackedOverlay;
        /** When false the TRS still feeds lighting/culling but is NOT pushed into the pose stack. */
        private final boolean appliesTransform;

        public BackendTransform(Vector3f position, Vector3f rotation, Vector3f scale,
                                boolean isHurt, boolean isGlowing, boolean enableWorldLightAndBrightness,
                                boolean enableAutoOverlay,
                                float emissiveStrength, float brightness,
                                int directlyGivenPackedLight, int directlyGivenPackedOverlay) {
            this(position, rotation, scale, isHurt, isGlowing, enableWorldLightAndBrightness,
                    enableAutoOverlay, emissiveStrength, brightness,
                    directlyGivenPackedLight, directlyGivenPackedOverlay, true, null);
        }

        public BackendTransform(Vector3f position, Vector3f rotation, Vector3f scale,
                                boolean isHurt, boolean isGlowing, boolean enableWorldLightAndBrightness,
                                boolean enableAutoOverlay,
                                float emissiveStrength, float brightness,
                                int directlyGivenPackedLight, int directlyGivenPackedOverlay,
                                boolean appliesTransform) {
            this(position, rotation, scale, isHurt, isGlowing, enableWorldLightAndBrightness,
                    enableAutoOverlay, emissiveStrength, brightness,
                    directlyGivenPackedLight, directlyGivenPackedOverlay,
                    appliesTransform, null);
        }

        public BackendTransform(Vector3f position, Vector3f rotation, Vector3f scale,
                                boolean isHurt, boolean isGlowing, boolean enableWorldLightAndBrightness,
                                boolean enableAutoOverlay,
                                float emissiveStrength, float brightness,
                                int directlyGivenPackedLight, int directlyGivenPackedOverlay,
                                boolean appliesTransform, @Nullable Vector3d preciseWorldPosition) {
            this.position = position;
            this.rotation = rotation;
            this.scale = scale;
            this.preciseWorldPosition = preciseWorldPosition == null
                    ? null : new Vector3d(preciseWorldPosition);
            this.isHurt = isHurt;
            this.isGlowing = isGlowing;
            this.enableWorldLightAndBrightness = enableWorldLightAndBrightness;
            this.emissiveStrength = emissiveStrength;
            this.directlyGivenPackedLight = directlyGivenPackedLight;
            this.enableAutoOverlay = enableAutoOverlay;
            this.directlyGivenPackedOverlay = directlyGivenPackedOverlay;
            this.brightness = brightness;
            this.appliesTransform = appliesTransform;
        }

        public void applyTransform(PoseStack poseStack) {
            if (position != null) {
                poseStack.translate(position.x(), position.y(), position.z());
            }
            if (rotation != null) {
                poseStack.mulPose(QuaternionHelper.fromXYZDegrees(rotation));
            }
            if (scale != null) {
                poseStack.scale(scale.x(), scale.y(), scale.z());
            }
        }

        public int getOverlay() {
            if (enableAutoOverlay) {
                return isHurt ? OverlayTexture.pack(0, true) :
                        (isGlowing ? OverlayTexture.pack(0, OverlayTexture.WHITE_OVERLAY_V) : OverlayTexture.NO_OVERLAY);
            } else {
                return directlyGivenPackedOverlay;
            }
        }

        public LightData getLightAndBrightness(Level level) {
            if (!enableWorldLightAndBrightness) {
                return new LightData(
                        0, 0, directlyGivenPackedLight, brightness
                );
            }
            boolean isPositionGiven = preciseWorldPosition != null || position != null;
            double x = preciseWorldPosition != null ? preciseWorldPosition.x
                    : isPositionGiven ? position.x() : 0.0;
            double y = preciseWorldPosition != null ? preciseWorldPosition.y
                    : isPositionGiven ? position.y() : 0.0;
            double z = preciseWorldPosition != null ? preciseWorldPosition.z
                    : isPositionGiven ? position.z() : 0.0;
            BlockPos pos = BlockPos.containing(x, y, z);
            return getLightData(level, pos);
        }
    }

    public static LightData getLightData(Level level, BlockPos pos) {
        int blockLight = level.getBrightness(LightLayer.BLOCK, pos);
        int skyLight = level.getBrightness(LightLayer.SKY, pos);
        int packedLight = LightTexture.pack(blockLight, skyLight);
        float brightness = LightTexture.getBrightness(level.dimensionType(), level.getMaxLocalRawBrightness(pos));
        return new LightData(blockLight, skyLight, packedLight, brightness);
    }
}
