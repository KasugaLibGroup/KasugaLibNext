package cn.kycraft.lattice.rendering.models.mc.backend;

import cn.kycraft.lattice.rendering.models.uml.backend.gpu.buf.fbo.FrameBuffer;
import cn.kycraft.lattice.rendering.models.uml.backend.gpu.texture.GpuTexture2D;
import org.lwjgl.opengl.EXTTextureFilterAnisotropic;
import org.lwjgl.opengl.GL;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;
import org.lwjgl.opengl.GL30;
import org.lwjgl.system.MemoryStack;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;

import static cn.kycraft.lattice.rendering.models.mc.backend.GlFixture.expect;

/** GL readbacks for framebuffer depth attachments and texture bindings. */
final class GpuResourceRegression {
    static void mrtDepthTexture() throws Exception {
        int previousTexture = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
        int sentinel = GL11.glGenTextures();
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, sentinel);
        try (var fbo = new FrameBuffer.Builder(8, 8)
                .addColorAttachment(GL11.GL_RGBA, GL30.GL_RGBA16F, GL11.GL_FLOAT)
                .addColorAttachment(GL11.GL_RGBA, GL30.GL_RGBA16F, GL11.GL_FLOAT)
                .addColorAttachment(GL11.GL_RGBA, GL30.GL_RGBA16F, GL11.GL_FLOAT)
                .setDepthTexture(true).build(); var stack = MemoryStack.stackPush()) {
            expect(GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D), sentinel, 0, "MRT allocation restores texture");
            fbo.resize(16, 12);
            expect(GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D), sentinel, 0, "MRT resize restores texture");
            check(fbo.isDepthTexture(), "MRT depth must be a sampleable texture");
            int depth = fbo.getDepthAttachment();
            check(GL11.glIsTexture(depth), "MRT depth texture exists");
            fbo.bind(0);
            for (int i = 0; i < 3; i++) {
                GL30.glClearBufferfv(GL11.GL_COLOR, i, new float[]{.125f * (i + 1), .5f, .75f, 1f});
                GL11.glReadBuffer(GL30.GL_COLOR_ATTACHMENT0 + i);
                var pixel = stack.mallocFloat(4);
                GL11.glReadPixels(0, 0, 1, 1, GL11.GL_RGBA, GL11.GL_FLOAT, pixel);
                expect(pixel.get(0), .125f * (i + 1), .001f, "MRT independent color " + i);
                GL11.glBindTexture(GL11.GL_TEXTURE_2D, fbo.getColorTextureId(i));
                expect(GL11.glGetTexLevelParameteri(GL11.GL_TEXTURE_2D, 0, GL11.GL_TEXTURE_INTERNAL_FORMAT),
                        GL30.GL_RGBA16F, 0, "MRT half-float format");
                expect(GL11.glGetTexLevelParameteri(GL11.GL_TEXTURE_2D, 0, GL11.GL_TEXTURE_WIDTH), 16, 0, "MRT resized width");
            }
            GL30.glClearBufferfv(GL11.GL_DEPTH, 0, new float[]{.375f});
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, depth);
            var depths = stack.mallocFloat(16 * 12);
            GL11.glGetTexImage(GL11.GL_TEXTURE_2D, 0, GL11.GL_DEPTH_COMPONENT, GL11.GL_FLOAT, depths);
            expect(depths.get(0), .375f, .00001f, "MRT sampleable depth contents");
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, sentinel);
            int[] colors = {fbo.getColorTextureId(0), fbo.getColorTextureId(1), fbo.getColorTextureId(2)};
            int id = fbo.getFboId();
            fbo.close();
            check(!GL30.glIsFramebuffer(id) && !GL11.glIsTexture(depth), "MRT framebuffer and depth deleted");
            for (int color : colors) check(!GL11.glIsTexture(color), "MRT color deleted");
        } finally {
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, previousTexture);
            GL11.glDeleteTextures(sentinel);
        }
    }

    static void textureBinding() throws Exception {
        int previous = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
        int sentinel = GL11.glGenTextures();
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, sentinel);
        try (var stack = MemoryStack.stackPush()) {
            try (var rgba = GpuTexture2D.rgba8(2, 2, GL12.GL_CLAMP_TO_EDGE, stack.calloc(16))) {
                expect(GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D), sentinel, 0, "RGBA8 upload restores texture");
                int id = rgba.id();
                rgba.close();
                check(!GL11.glIsTexture(id), "RGBA8 deletion is immediate");
            }
            var values = stack.malloc(16).putFloat(.25f).putFloat(.5f).putFloat(.75f).putFloat(1f).flip();
            try (var data = GpuTexture2D.rgba32f(1, 1, values)) {
                expect(GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D), sentinel, 0, "RGBA32F upload restores texture");
                values.putFloat(0, .625f);
                GpuTexture2D.updateRgba32f(data.id(), 1, 1, values);
                expect(GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D), sentinel, 0, "texture update restores binding");
                GL11.glBindTexture(GL11.GL_TEXTURE_2D, data.id());
                var actual = stack.mallocFloat(4);
                GL11.glGetTexImage(GL11.GL_TEXTURE_2D, 0, GL11.GL_RGBA, GL11.GL_FLOAT, actual);
                expect(actual.get(0), .625f, .00001f, "texture update contents");
                GL11.glBindTexture(GL11.GL_TEXTURE_2D, sentinel);
            }
            var bytes = new ByteArrayOutputStream();
            ImageIO.write(new BufferedImage(4, 4, BufferedImage.TYPE_INT_ARGB), "PNG", bytes);
            try (var png = GpuTexture2D.png(new ByteArrayInputStream(bytes.toByteArray()), true)) {
                expect(GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D), sentinel, 0, "PNG upload restores texture");
                GL11.glBindTexture(GL11.GL_TEXTURE_2D, png.id());
                expect(GL11.glGetTexLevelParameteri(GL11.GL_TEXTURE_2D, 0, GL11.GL_TEXTURE_INTERNAL_FORMAT),
                        GL30.GL_SRGB8_ALPHA8, 0, "PNG sRGB storage");
                expect(GL11.glGetTexLevelParameteri(GL11.GL_TEXTURE_2D, 1, GL11.GL_TEXTURE_WIDTH), 2, 0, "PNG mipmap generated");
                GL11.glBindTexture(GL11.GL_TEXTURE_2D, sentinel);
            }
            try (GpuTexture2D png = GpuTexture2D.png(new ByteArrayInputStream(bytes.toByteArray()), true, 4)) {
                expect(GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D), sentinel, 0, "Filtered PNG restores texture");
                GL11.glBindTexture(GL11.GL_TEXTURE_2D, png.id());
                expect(GL11.glGetTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER),
                        GL11.GL_LINEAR_MIPMAP_LINEAR, 0, "Trilinear fallback");
                if (GL.getCapabilities().GL_EXT_texture_filter_anisotropic) {
                    float max = GL11.glGetFloat(EXTTextureFilterAnisotropic.GL_MAX_TEXTURE_MAX_ANISOTROPY_EXT);
                    expect(GL11.glGetTexParameterf(GL11.GL_TEXTURE_2D, EXTTextureFilterAnisotropic.GL_TEXTURE_MAX_ANISOTROPY_EXT),
                            Math.min(4f, max), .01f, "Anisotropy clamped to device support");
                }
                GL11.glBindTexture(GL11.GL_TEXTURE_2D, sentinel);
            }
            uploadWithAtlasUnpackState(sentinel, stack);
        } finally {
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, previous);
            GL11.glDeleteTextures(sentinel);
        }
    }

    private static void uploadWithAtlasUnpackState(int sentinel, MemoryStack stack) {
        int rowLength = GL11.glGetInteger(GL11.GL_UNPACK_ROW_LENGTH);
        int skipRows = GL11.glGetInteger(GL11.GL_UNPACK_SKIP_ROWS);
        int alignment = GL11.glGetInteger(GL11.GL_UNPACK_ALIGNMENT);
        GL11.glPixelStorei(GL11.GL_UNPACK_ROW_LENGTH, 4);
        GL11.glPixelStorei(GL11.GL_UNPACK_SKIP_ROWS, 1);
        GL11.glPixelStorei(GL11.GL_UNPACK_ALIGNMENT, 8);
        // Backing padding makes even the surrounding 4-pixel stride valid.
        var pixels = stack.calloc(192).putFloat(0, .375f);
        try (var texture = GpuTexture2D.rgba32f(1, 2, pixels)) {
            expect(GL11.glGetInteger(GL11.GL_UNPACK_ROW_LENGTH), 4, 0, "Atlas row stride restored");
            expect(GL11.glGetInteger(GL11.GL_UNPACK_SKIP_ROWS), 1, 0, "Atlas row skip restored");
            expect(GL11.glGetInteger(GL11.GL_UNPACK_ALIGNMENT), 8, 0, "Atlas alignment restored");
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, texture.id());
            var actual = stack.mallocFloat(8);
            GL11.glGetTexImage(GL11.GL_TEXTURE_2D, 0, GL11.GL_RGBA, GL11.GL_FLOAT, actual);
            expect(actual.get(0), .375f, .00001f, "Tight RGBA input ignored atlas stride");
            pixels.putFloat(0, .625f);
            GpuTexture2D.updateRgba32f(texture.id(), 1, 2, pixels);
            GL11.glGetTexImage(GL11.GL_TEXTURE_2D, 0, GL11.GL_RGBA, GL11.GL_FLOAT, actual);
            expect(actual.get(0), .625f, .00001f, "Tight RGBA update ignored atlas stride");
        } finally {
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, sentinel);
            GL11.glPixelStorei(GL11.GL_UNPACK_ROW_LENGTH, rowLength);
            GL11.glPixelStorei(GL11.GL_UNPACK_SKIP_ROWS, skipRows);
            GL11.glPixelStorei(GL11.GL_UNPACK_ALIGNMENT, alignment);
        }
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
