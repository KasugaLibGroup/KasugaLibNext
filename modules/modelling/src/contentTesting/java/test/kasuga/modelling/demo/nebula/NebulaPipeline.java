package test.kasuga.modelling.demo.nebula;

import lib.kasuga.rendering.effect.post.PostProcessTargetDescriptor;
import lib.kasuga.rendering.effect.post.graph.*;
import net.minecraft.resources.ResourceLocation;

/** Declarative graph, shared by the running demo and its topology contract tests. */
final class NebulaPipeline {
    static final PostProcessGraphTarget GBUFFER = PostProcessGraphTarget.managed(id("starship_gbuffer"));
    static final PostProcessGraphTarget REFLECTORS = PostProcessGraphTarget.managed(id("nebula_reflectors"));
    static final PostProcessGraphTarget IRRADIANCE = PostProcessGraphTarget.managed(id("nebula_irradiance"));
    static final PostProcessGraphTarget VOLUME = PostProcessGraphTarget.managed(id("nebula_volume_target"));

    static final PostProcessGraphTarget GLOW = PostProcessGraphTarget.managed(id("nebula_glow"));
    static final PostProcessGraphTarget HALO = PostProcessGraphTarget.managed(id("nebula_halo"));

    private static PostProcessTargetDescriptor hdr(PostProcessGraphTarget target, float scale) {
        return PostProcessTargetDescriptor.builder(target.id()).screenScale(scale)
                .colorAttachments(PostProcessTargetDescriptor.ColorFormat.RGBA16F)
                .filter(PostProcessTargetDescriptor.TextureFilter.LINEAR).build();
    }

    static PostProcessGraph create(PostProcessGraphPrepare prepare, PostProcessGraphPass geometry,
                                    PostProcessGraphPass volume, PostProcessGraphPass glow,
                                    PostProcessGraphPass halo, PostProcessGraphPass present) {
        return create(1, prepare, geometry, volume, glow, halo, present);
    }

    static int surfaceGrid(int samples) {
        return switch (samples) {
            case 1 -> 1;
            case 4 -> 2;
            default -> throw new IllegalArgumentException("Film samples must be 1 or 4");
        };
    }

    static PostProcessGraph create(int samples, PostProcessGraphPrepare prepare, PostProcessGraphPass geometry,
                                    PostProcessGraphPass volume, PostProcessGraphPass glow,
                                    PostProcessGraphPass halo, PostProcessGraphPass present) {
        int grid = surfaceGrid(samples);
        int shadowSize = 1024 * grid;
        return PostProcessGraph.builder(id("nebula_graph"))
                .target(PostProcessTargetDescriptor.builder(GBUFFER.id()).screenScale(grid).useDepth(true)
                        .colorAttachments(PostProcessTargetDescriptor.ColorFormat.RGBA16F,
                                PostProcessTargetDescriptor.ColorFormat.RGBA16F,
                                PostProcessTargetDescriptor.ColorFormat.RGBA16F).build())
                .target(PostProcessTargetDescriptor.builder(REFLECTORS.id()).fixedSize(shadowSize, shadowSize).useDepth(true)
                        .colorAttachments(PostProcessTargetDescriptor.ColorFormat.RGBA16F,
                                PostProcessTargetDescriptor.ColorFormat.RGBA16F).build())
                .target(PostProcessTargetDescriptor.builder(IRRADIANCE.id()).fixedSize(6, 1)
                        .colorAttachments(PostProcessTargetDescriptor.ColorFormat.RGBA16F).build())
                .target(hdr(VOLUME, 1f))
                .target(hdr(GLOW, .25f))
                .target(hdr(HALO, .0625f))
                .prepare(prepare)
                .pass(PostProcessGraphPassDescriptor.builder(id("starship_geometry_pass"), geometry)
                        .writes(GBUFFER, REFLECTORS, IRRADIANCE).build())
                .pass(PostProcessGraphPassDescriptor.builder(id("nebula_march"), volume)
                        .reads(GBUFFER, REFLECTORS, IRRADIANCE).writes(VOLUME).build())
                .pass(PostProcessGraphPassDescriptor.builder(id("nebula_glow_pass"), glow)
                        .reads(VOLUME).writes(GLOW).build())
                .pass(PostProcessGraphPassDescriptor.builder(id("nebula_halo_pass"), halo)
                        .reads(GLOW).writes(HALO).build())
                .pass(PostProcessGraphPassDescriptor.builder(id("nebula_present"), present)
                        .reads(VOLUME, GLOW, HALO).writesMain().build())
                .build();
    }

    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath("kasuga_demo", path);
    }
}
