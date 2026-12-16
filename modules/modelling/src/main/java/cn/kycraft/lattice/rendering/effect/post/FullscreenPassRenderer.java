package cn.kycraft.lattice.rendering.effect.post;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.shaders.Uniform;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexFormat;
import cn.kycraft.lattice.mixins.modelling.ShaderSamplerAccessor;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.ShaderInstance;
import cn.kycraft.lattice.rendering.effect.shader.ShaderParameterBlock;
import cn.kycraft.lattice.rendering.models.uml.backend.gpu.buf.tbo.TBOBuffer;
import net.neoforged.neoforge.client.GlStateBackup;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL20;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Objects;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/** Draws the standard 0..1 fullscreen quad using a BLIT_SCREEN ShaderInstance. */
public final class FullscreenPassRenderer {
    // ShaderInstance assigns its 2D sampler slots by index in Minecraft's texture state table.
    public static final int MINECRAFT_TEXTURE_UNITS = 12;

    private FullscreenPassRenderer() {}

    /** Validate the indices used by Minecraft after inactive shader samplers have been removed. */
    public static void validateTextureSamplers(ShaderInstance shader, Collection<String> names) {
        List<String> shaderSamplers = ((ShaderSamplerAccessor) shader).lattice$getSamplerNames();
        for (String name : names) {
            if (shaderSamplers.indexOf(name) >= MINECRAFT_TEXTURE_UNITS) {
                throw new IllegalArgumentException("Shader " + shader.getName()
                        + " assigns 2D sampler " + name + " outside Minecraft's texture units");
            }
        }
    }

    public static void draw(RenderTarget output, ShaderInstance shader,
                            boolean clearOutput, Consumer<ShaderInstance> configureShader) {
        draw(output, shader, clearOutput, null,
                Objects.requireNonNull(configureShader, "configureShader"), null);
    }

    static void draw(RenderTarget output, ShaderInstance shader, boolean clearOutput,
                     Map<String, Object> samplers, Consumer<ShaderInstance> uniformSetup,
                     ShaderParameterBlock parameters) {
        RenderSystem.assertOnRenderThread();
        Objects.requireNonNull(output, "output");
        Objects.requireNonNull(shader, "shader");
        Objects.requireNonNull(uniformSetup, "uniformSetup");
        if (shader.getVertexFormat() != DefaultVertexFormat.BLIT_SCREEN) {
            throw new IllegalArgumentException("Fullscreen shaders must use DefaultVertexFormat.BLIT_SCREEN");
        }

        GlStateBackup backup = new GlStateBackup();
        RenderSystem.backupGlState(backup);
        LinkedHashMap<TBOBuffer, Integer> boundBuffers = new LinkedHashMap<>();
        try {
            if (clearOutput) output.clear(Minecraft.ON_OSX);
            output.bindWrite(true);
            RenderSystem.disableDepthTest();
            RenderSystem.depthMask(false);
            RenderSystem.disableCull();
            if (samplers != null) {
                for (Map.Entry<String, Object> sampler : samplers.entrySet()) {
                    // ShaderInstance owns 2D samplers only. Buffer samplers are
                    // bound below, after apply() has selected the program.
                    if (!(sampler.getValue() instanceof TBOBuffer)) {
                        shader.setSampler(sampler.getKey(), sampler.getValue());
                    }
                }
            }
            uniformSetup.accept(shader);
            if (parameters != null) parameters.apply(shader);
            shader.apply();
            if (samplers != null) {
                int textureUnitLimit = 0;
                for (Map.Entry<String, Object> sampler : samplers.entrySet()) {
                    if (sampler.getValue() instanceof TBOBuffer buffer) {
                        int location = Uniform.glGetUniformLocation(shader.getId(), sampler.getKey());
                        if (location < 0) continue;
                        Integer unit = boundBuffers.get(buffer);
                        if (unit == null) {
                            if (textureUnitLimit == 0) textureUnitLimit = GL11.glGetInteger(GL20.GL_MAX_COMBINED_TEXTURE_IMAGE_UNITS);
                            unit = MINECRAFT_TEXTURE_UNITS + boundBuffers.size();
                            if (unit >= textureUnitLimit) throw new IllegalArgumentException("Not enough texture units for " + shader.getName());
                            buffer.bindAtTextureUnit(unit);
                            boundBuffers.put(buffer, unit);
                        }
                        Uniform.uploadInteger(location, unit);
                    }
                }
            }

            BufferBuilder builder = RenderSystem.renderThreadTesselator().begin(
                    VertexFormat.Mode.QUADS, DefaultVertexFormat.BLIT_SCREEN
            );
            builder.addVertex(0.0f, 0.0f, 0.0f);
            builder.addVertex(1.0f, 0.0f, 0.0f);
            builder.addVertex(1.0f, 1.0f, 0.0f);
            builder.addVertex(0.0f, 1.0f, 0.0f);
            BufferUploader.draw(builder.buildOrThrow());
        } finally {
            try {
                for (TBOBuffer buffer : boundBuffers.sequencedKeySet().reversed()) buffer.unbind();
                shader.clear();
            } finally {
                RenderSystem.restoreGlState(backup);
            }
        }
    }
}
