package cn.kycraft.lattice.scripting.client;

import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import cn.kycraft.lattice.Lattice;
import cn.kycraft.lattice.rendering.output.FrameOutputMode;
import cn.kycraft.lattice.rendering.output.FrameTexture;
import cn.kycraft.lattice.rendering.output.WorldCameraView;
import cn.kycraft.lattice.rendering.output.camera.CameraRenderSettings;
import cn.kycraft.lattice.rendering.output.gl.FramebufferScope;
import cn.kycraft.lattice.rendering.output.mc.MinecraftCameras;
import cn.kycraft.lattice.rendering.output.mc.MinecraftFrameOutputs;
import cn.kycraft.lattice.rendering.output.mc.MinecraftWorldViews;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterShadersEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.joml.Vector4f;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL30;

import java.io.IOException;
import java.util.Arrays;
import java.util.Objects;

@EventBusSubscriber(modid = Lattice.MODID, value = Dist.CLIENT)
public final class ScriptSceneWindow implements AutoCloseable {
    private static ShaderInstance shader;
    private final String viewId;
    private Definition source;
    private Definition destination;
    private MinecraftWorldViews.Registration camera;
    private AutoCloseable output;
    private TextureTarget texture;
    private boolean sampled;

    ScriptSceneWindow(String id) { viewId = "lattice:script_window/" + id; }

    @SubscribeEvent
    public static void registerShader(RegisterShadersEvent event) throws IOException {
        event.registerShader(new ShaderInstance(event.getResourceProvider(),
                ResourceLocation.fromNamespaceAndPath(Lattice.MODID, "script_window"),
                DefaultVertexFormat.POSITION_TEX_COLOR), value -> shader = value);
    }

    void update(Definition source, Definition destination) {
        if (source.equals(this.source) && Objects.equals(destination, this.destination)) return;
        this.source = source;
        this.destination = destination;
        sampled = false;
        if (destination == null) {
            releaseView();
            return;
        }
        if (camera == null) {
            CameraRenderSettings settings = new CameraRenderSettings(5, CameraRenderSettings.Quality.FAST,
                    CameraRenderSettings.Shader.disabled());
            camera = MinecraftWorldViews.registerWhenAvailable(viewId, this::pose, settings);
            camera.setProjectionModifier(this::clipAtExit);
            output = MinecraftFrameOutputs.open(viewId, FrameOutputMode.OFFSCREEN_ONLY, frame -> copy(frame.resource()));
        }
    }

    private WorldCameraView pose() {
        sampled = false;
        Minecraft minecraft = Minecraft.getInstance();
        Entity viewer = minecraft.getCameraEntity();
        if (viewer == null) return null;
        float partial = minecraft.getTimer().getGameTimeDeltaPartialTick(true);
        Vec3 eye = viewer.getEyePosition(partial);
        Vec3 offset = eye.subtract(source.point());
        if (offset.dot(source.normal()) < 0.05 || offset.lengthSqr() > 48 * 48) return null;
        float yaw = viewer.getViewYRot(partial);
        float pitch = viewer.getViewXRot(partial);
        if (viewer.getViewVector(partial).dot(offset.normalize()) > -0.20) return null;
        float turn = destination.yaw() - source.yaw() + 180;
        Vec3 mapped = destination.point().add(offset.yRot((float) -Math.toRadians(turn)));
        int width = Math.max(1, minecraft.getWindow().getWidth() / 3);
        int height = Math.max(1, minecraft.getWindow().getHeight() / 3);
        return new WorldCameraView(mapped.x, mapped.y, mapped.z, yaw + turn, pitch, 0,
                MinecraftCameras.playerVerticalFov(), width, height);
    }

    private void clipAtExit(WorldCameraView view, Matrix4f projection) {
        Vec3 normal = destination.normal();
        Vec3 offset = new Vec3(view.x(), view.y(), view.z()).subtract(destination.point());
        Vector3f axis = view.withPosition(0, 0, 0).inverseView(new Matrix4f()).transpose()
                .transformDirection(normal.toVector3f());
        Vector4f plane = new Vector4f(axis, (float) offset.dot(normal) - 0.005f);
        // Replace the near clip plane while preserving the projected x and y coordinates.
        Vector4f opposite = new Matrix4f(projection).invert()
                .transform(new Vector4f(Math.copySign(1, plane.x), Math.copySign(1, plane.y), 1, 1));
        float distance = plane.dot(opposite);
        if (distance <= 0.0001f) return;
        plane.mul(2 / distance);
        projection.m02(plane.x).m12(plane.y).m22(plane.z + 1).m32(plane.w);
    }

    private void copy(FrameTexture frame) {
        try (FramebufferScope ignored = new FramebufferScope(FramebufferScope.OPENGL)) {
            if (texture == null) texture = new TextureTarget(frame.width(), frame.height(), false, Minecraft.ON_OSX);
            else if (texture.width != frame.width() || texture.height != frame.height()) {
                texture.resize(frame.width(), frame.height(), Minecraft.ON_OSX);
            }
            GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, frame.framebufferId());
            GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, texture.frameBufferId);
            GL30.glBlitFramebuffer(0, 0, frame.width(), frame.height(), 0, 0, texture.width, texture.height,
                    GL11.GL_COLOR_BUFFER_BIT, GL11.GL_NEAREST);
            sampled = true;
        }
    }

    void render(RenderLevelStageEvent event) {
        if (shader == null || MinecraftWorldViews.currentView() != null) return;
        Vec3 eye = event.getCamera().getPosition();
        Vec3 center = source.point().subtract(eye);
        Vec3 normal = source.normal();
        if (center.dot(normal) >= 0 || center.lengthSqr() > 80 * 80) return;
        Vec3 right = new Vec3(normal.z, 0, -normal.x).scale(source.radiusX());
        int previousTexture = RenderSystem.getShaderTexture(0);
        ShaderInstance previousShader = RenderSystem.getShader();
        boolean cull = GL11.glIsEnabled(GL11.GL_CULL_FACE);
        boolean blend = GL11.glIsEnabled(GL11.GL_BLEND);
        boolean depthTest = GL11.glIsEnabled(GL11.GL_DEPTH_TEST);
        boolean depthWrite = GL11.glGetBoolean(GL11.GL_DEPTH_WRITEMASK);
        RenderSystem.disableCull();
        RenderSystem.disableBlend();
        RenderSystem.enableDepthTest();
        RenderSystem.depthMask(true);
        RenderSystem.getModelViewStack().pushMatrix().identity();
        RenderSystem.applyModelViewMatrix();
        try {
            Minecraft minecraft = Minecraft.getInstance();
            RenderSystem.setShader(() -> shader);
            RenderSystem.setShaderTexture(0, sampled ? texture.getColorTextureId() : 0);
            shader.safeGetUniform("ViewportSize").set((float) minecraft.getMainRenderTarget().viewWidth,
                    (float) minecraft.getMainRenderTarget().viewHeight);
            shader.safeGetUniform("HasView").set(sampled ? 1f : 0f);
            shader.safeGetUniform("Time").set((event.getRenderTick() % 2400) / 20f);
            BufferBuilder buffer = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR);
            Matrix4f modelView = event.getModelViewMatrix();
            vertex(buffer, modelView, center.subtract(right).add(0, -source.radiusY(), 0), 0, 0);
            vertex(buffer, modelView, center.add(right).add(0, -source.radiusY(), 0), 1, 0);
            vertex(buffer, modelView, center.add(right).add(0, source.radiusY(), 0), 1, 1);
            vertex(buffer, modelView, center.subtract(right).add(0, source.radiusY(), 0), 0, 1);
            BufferUploader.drawWithShader(buffer.buildOrThrow());
        } finally {
            RenderSystem.getModelViewStack().popMatrix();
            RenderSystem.applyModelViewMatrix();
            RenderSystem.setShaderTexture(0, previousTexture);
            RenderSystem.setShader(() -> previousShader);
            if (cull) RenderSystem.enableCull();
            if (blend) RenderSystem.enableBlend();
            if (!depthTest) RenderSystem.disableDepthTest();
            RenderSystem.depthMask(depthWrite);
        }
    }

    private void vertex(BufferBuilder buffer, Matrix4f modelView, Vec3 point, float u, float v) {
        buffer.addVertex(modelView, (float) point.x, (float) point.y, (float) point.z).setUv(u, v).setColor(source.color());
    }

    private void releaseView() {
        if (camera != null) {
            camera.close();
            camera = null;
        }
        if (output != null) {
            try { output.close(); }
            catch (Exception error) { throw new IllegalStateException("Cannot release script window output", error); }
            finally { output = null; }
        }
        if (texture != null) {
            texture.destroyBuffers();
            texture = null;
        }
    }

    @Override public void close() { releaseView(); }

    record Definition(String id, String linked, double[] center, float yaw, float radiusX, float radiusY, int color) {
        Definition {
            if (id == null || id.isBlank() || center == null || center.length != 3
                    || !Double.isFinite(center[0]) || !Double.isFinite(center[1]) || !Double.isFinite(center[2])
                    || !Float.isFinite(yaw) || !(radiusX > 0 && radiusX <= 16 && radiusY > 0 && radiusY <= 16)) {
                throw new IllegalArgumentException("Invalid script window definition");
            }
        }

        Vec3 point() { return new Vec3(center[0], center[1], center[2]); }
        Vec3 normal() { return Vec3.directionFromRotation(0, yaw); }

        @Override public boolean equals(Object other) {
            return other instanceof Definition window && id.equals(window.id) && Objects.equals(linked, window.linked)
                    && Arrays.equals(center, window.center) && yaw == window.yaw && radiusX == window.radiusX
                    && radiusY == window.radiusY && color == window.color;
        }

        @Override public int hashCode() { return id.hashCode(); }
    }
}
