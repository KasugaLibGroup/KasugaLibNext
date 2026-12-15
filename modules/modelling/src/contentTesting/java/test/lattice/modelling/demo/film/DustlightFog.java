package test.lattice.modelling.demo.film;

import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import cn.kycraft.lattice.Lattice;
import cn.kycraft.lattice.rendering.effect.RegisterRenderPipelinesEvent;
import cn.kycraft.lattice.rendering.effect.RenderPipelineRegistrar;
import cn.kycraft.lattice.rendering.effect.WorldRenderPipelineContext;
import cn.kycraft.lattice.rendering.effect.post.PostProcessTargetDescriptor;
import cn.kycraft.lattice.rendering.effect.post.graph.PostProcessGraph;
import cn.kycraft.lattice.rendering.effect.post.graph.PostProcessGraphContext;
import cn.kycraft.lattice.rendering.effect.post.graph.PostProcessGraphPassDescriptor;
import cn.kycraft.lattice.rendering.effect.post.graph.PostProcessGraphTarget;
import cn.kycraft.lattice.rendering.effect.shader.RenderShaderDescriptor;
import cn.kycraft.lattice.rendering.effect.shader.RenderShaderHandle;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import org.joml.Matrix4f;

@EventBusSubscriber(modid = Lattice.MODID, value = Dist.CLIENT)
public final class DustlightFog {
    private static final PostProcessGraphTarget MAIN = PostProcessGraphTarget.main();
    private static final PostProcessGraphTarget SCENE = PostProcessGraphTarget.managed(id("dustlight_source"));
    private static final Matrix4f INVERSE_VIEW_PROJECTION = new Matrix4f();
    private static RenderShaderHandle shader;
    private static ClientLevel level;
    private static float time;

    private DustlightFog() {}

    @SubscribeEvent
    public static void register(RegisterRenderPipelinesEvent event) {
        RenderPipelineRegistrar registrar = event.registrar(id("dustlight"));
        shader = registrar.shader(RenderShaderDescriptor.builder(id("dustlight_fog"), DefaultVertexFormat.BLIT_SCREEN)
                .resource().build()).handle();
        registrar.graph(PostProcessGraph.builder(id("dustlight_fog"))
                .target(PostProcessTargetDescriptor.builder(SCENE.id()).screenScale(1).useDepth(true).build())
                .prepare((context, frame) -> level != null && context.world().level().dimension().equals(level.dimension())
                        && context.world().viewId().equals("film:dustlight") && shader.isReady())
                .pass(PostProcessGraphPassDescriptor.builder(id("dustlight_copy"), context -> {
                    context.copyColor(MAIN, SCENE, false);
                    context.copyDepth(MAIN, SCENE);
                }).reads(MAIN).writes(SCENE).build())
                .pass(PostProcessGraphPassDescriptor.builder(id("dustlight_integrate"), DustlightFog::draw)
                        .reads(SCENE).writes(MAIN).build()).build(), 730);
    }

    static void start(ClientLevel stage) {
        if (shader == null || !shader.isReady()) throw new IllegalStateException("Dustlight fog shader is unavailable");
        level = stage;
        time = 0;
    }

    static void time(float seconds) { time = seconds; }

    static void stop() { level = null; }

    private static void draw(PostProcessGraphContext context) {
        WorldRenderPipelineContext world = context.world();
        Vec3 eye = world.camera().getPosition();
        INVERSE_VIEW_PROJECTION.set(world.projectionMatrix()).mul(world.modelViewMatrix()).invert();
        context.fullscreen(MAIN, shader)
                .colorSampler("SceneSampler", context.read(SCENE))
                .depthSampler("DepthSampler", context.read(SCENE))
                .uniforms(instance -> {
                    instance.getUniform("InverseViewProjection").set(INVERSE_VIEW_PROJECTION);
                    instance.getUniform("Eye").set((float) eye.x, (float) eye.y, (float) eye.z);
                    instance.getUniform("Time").set(time);
                }).draw(false);
    }

    private static ResourceLocation id(String name) {
        return ResourceLocation.fromNamespaceAndPath("lattice_demo", name);
    }
}
