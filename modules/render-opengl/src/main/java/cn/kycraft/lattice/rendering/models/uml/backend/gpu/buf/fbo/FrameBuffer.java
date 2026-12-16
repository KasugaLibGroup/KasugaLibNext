package cn.kycraft.lattice.rendering.models.uml.backend.gpu.buf.fbo;

import cn.kycraft.lattice.rendering.models.uml.backend.gpu.buf.GpuBuffer;
import lombok.Getter;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;
import org.lwjgl.opengl.GL30;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;

public class FrameBuffer extends GpuBuffer<FrameBuffer> {

    public static final String
            TYPE = "FrameBuffer",
            CLOSE_MSG = "Cannot operate on a closed FrameBuffer.";

    @Getter
    private int fboId, width, height;

    private final int[] colorAttachments;

    private final int[] internalFormats;

    private final int[] formats;

    private final int[] types;

    @Getter
    private int depthAttachment;

    @Getter
    private final boolean hasDepth;

    @Getter
    private final boolean depthTexture;

    public FrameBuffer(int width, int height, int numColorAttach, int[] formats, int[] internalFormats, int[] type, boolean hasDepth) {
        this(width, height, numColorAttach, formats, internalFormats, type, hasDepth, false);
    }

    public FrameBuffer(int width, int height, int numColorAttach, int[] formats, int[] internalFormats,
                       int[] type, boolean hasDepth, boolean depthTexture) {
        super(0, 0, TYPE, new FrameBufferContext());
        if (width <= 0 || height <= 0) throw new IllegalArgumentException("Framebuffer dimensions must be positive.");
        this.width = width;
        this.height = height;
        if (formats.length != numColorAttach || internalFormats.length != numColorAttach || type.length != numColorAttach) {
            throw new IllegalArgumentException("Length of formats, internalFormats, and types arrays must match numColorAttach.");
        }
        this.formats = formats;
        this.internalFormats = internalFormats;
        this.types = type;
        this.hasDepth = hasDepth;
        this.depthTexture = hasDepth && depthTexture;

        this.fboId = GL30.glGenFramebuffers();
        this.depthAttachment = -1;
        bind(0);

        colorAttachments = new int[numColorAttach];
        try {
            for (int i = 0; i < numColorAttach; i++) {
                colorAttachments[i] = createColorTexture(width, height, i);
                GL30.glFramebufferTexture2D(GL30.GL_FRAMEBUFFER,
                        GL30.GL_COLOR_ATTACHMENT0 + i,
                        GL11.GL_TEXTURE_2D,
                        colorAttachments[i], 0);
            }

            if (hasDepth) {
                if (this.depthTexture) {
                    depthAttachment = createDepthTexture(width, height);
                    GL30.glFramebufferTexture2D(GL30.GL_FRAMEBUFFER, GL30.GL_DEPTH_ATTACHMENT,
                            GL11.GL_TEXTURE_2D, depthAttachment, 0);
                } else {
                    depthAttachment = createDepthRendererBuffer(width, height);
                    GL30.glFramebufferRenderbuffer(GL30.GL_FRAMEBUFFER,
                            GL30.GL_DEPTH_ATTACHMENT,
                            GL30.GL_RENDERBUFFER,
                            depthAttachment);
                }
            }

            setDrawBuffers();
            checkComplete();

        } catch (RuntimeException | Error failure) {
            try { close(); } catch (Exception cleanup) { failure.addSuppressed(cleanup); }
            throw failure;
        } finally {
            if (!context.isEmpty()) unbind();
        }
    }

    public void resize(int newWidth, int newHeight) {
        checkOpen(CLOSE_MSG);
        if (newWidth <= 0 || newHeight <= 0) throw new IllegalArgumentException("Framebuffer dimensions must be positive.");
        if (newWidth == width && newHeight == height) return;
        this.width = newWidth;
        this.height = newHeight;

        bind(0);
        try {
            for (int i = 0; i < colorAttachments.length; i++) {
                if (colorAttachments[i] != 0) GL11.glDeleteTextures(colorAttachments[i]);
                colorAttachments[i] = createColorTexture(newWidth, newHeight, i);
                GL30.glFramebufferTexture2D(GL30.GL_FRAMEBUFFER,
                        GL30.GL_COLOR_ATTACHMENT0 + i,
                        GL11.GL_TEXTURE_2D,
                        colorAttachments[i], 0);
            }

            if (hasDepth) {
                if (depthAttachment >= 0) {
                    if (depthTexture) GL11.glDeleteTextures(depthAttachment);
                    else GL30.glDeleteRenderbuffers(depthAttachment);
                }
                if (depthTexture) {
                    depthAttachment = createDepthTexture(newWidth, newHeight);
                    GL30.glFramebufferTexture2D(GL30.GL_FRAMEBUFFER, GL30.GL_DEPTH_ATTACHMENT,
                            GL11.GL_TEXTURE_2D, depthAttachment, 0);
                } else {
                    depthAttachment = createDepthRendererBuffer(newWidth, newHeight);
                    GL30.glFramebufferRenderbuffer(GL30.GL_FRAMEBUFFER,
                            GL30.GL_DEPTH_ATTACHMENT,
                            GL30.GL_RENDERBUFFER,
                            depthAttachment);
                }
            }

            setDrawBuffers();
            checkComplete();
        } finally {
            unbind();
        }
    }

    protected int createColorTexture(int w, int h, int index) {
        int previous = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
        int texId = GL11.glGenTextures();
        try {
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, texId);
            GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, internalFormats[index], w, h, 0, formats[index], types[index], (ByteBuffer) null);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_LINEAR);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_LINEAR);
            return texId;
        } finally {
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, previous);
        }
    }

    protected int createDepthRendererBuffer(int w, int h) {
        int previous = GL11.glGetInteger(GL30.GL_RENDERBUFFER_BINDING);
        int rboId = GL30.glGenRenderbuffers();
        try {
            GL30.glBindRenderbuffer(GL30.GL_RENDERBUFFER, rboId);
            GL30.glRenderbufferStorage(GL30.GL_RENDERBUFFER, GL30.GL_DEPTH_COMPONENT24, w, h);
            return rboId;
        } finally {
            GL30.glBindRenderbuffer(GL30.GL_RENDERBUFFER, previous);
        }
    }

    protected int createDepthTexture(int w, int h) {
        int previous = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
        int texture = GL11.glGenTextures();
        try {
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, texture);
            GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, GL30.GL_DEPTH_COMPONENT24, w, h, 0,
                    GL11.GL_DEPTH_COMPONENT, GL11.GL_UNSIGNED_INT, (ByteBuffer) null);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_NEAREST);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_NEAREST);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, GL12.GL_CLAMP_TO_EDGE);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, GL12.GL_CLAMP_TO_EDGE);
            return texture;
        } finally {
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, previous);
        }
    }

    protected void setDrawBuffers() {
        int[] attachments = new int[colorAttachments.length];
        for (int i = 0; i < attachments.length; i++) attachments[i] = GL30.GL_COLOR_ATTACHMENT0 + i;
        GL30.glDrawBuffers(attachments);
    }

    protected void checkComplete() {
        int status = GL30.glCheckFramebufferStatus(GL30.GL_FRAMEBUFFER);
        if (status != GL30.GL_FRAMEBUFFER_COMPLETE) {
            throw new IllegalStateException("Framebuffer is incomplete: " + status);
        }
    }

    @Override
    public void bind(int index) {
        checkOpen(CLOSE_MSG);
        context.enter(this);
        GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, fboId);
    }

    @Override
    public void unbind() {
        checkOpen(CLOSE_MSG);
        context.exit(this);
    }

    public int getColorTextureId(int index) {
        if (index < 0 || index >= colorAttachments.length) {
            throw new IllegalArgumentException("Invalid color attachment index.");
        }
        return colorAttachments[index];
    }

    public int getColorTextureCount() {
        return colorAttachments.length;
    }

    @Override
    @Deprecated
    public int getUsage() {
        throw new UnsupportedOperationException("FrameBuffer does not have a usage pattern.");
    }

    @Override
    @Deprecated
    public long getSize() {
        throw new UnsupportedOperationException("FrameBuffer does not have a defined size.");
    }

    @Override
    @Deprecated
    public void updateAll(ByteBuffer data) {
        throw new UnsupportedOperationException("FrameBuffer does not support data updates.");
    }

    @Override
    @Deprecated
    public void updateRange(ByteBuffer data, long offset) {
        throw new UnsupportedOperationException("FrameBuffer does not support data updates.");
    }

    @Override
    public void resize(long newSize, boolean copyDataToNewBuffer) {
        throw new UnsupportedOperationException("FrameBuffer does not support resizing by size. Use resize(int newWidth, int newHeight) instead.");
    }

    @Override
    public void close() throws Exception {
        if (isClosed) return;
        if (!context.isEmpty()) context.exit(this);
        for (int texture : colorAttachments) if (texture != 0) GL11.glDeleteTextures(texture);
        if (depthAttachment >= 0) {
            if (depthTexture) GL11.glDeleteTextures(depthAttachment);
            else GL30.glDeleteRenderbuffers(depthAttachment);
        }
        GL30.glDeleteFramebuffers(fboId);
        super.close();
    }

    public static class Builder {

        private final int width, height;

        private final List<Integer> formats, internalFormats, textureTypes;

        private boolean hasDepth;
        private boolean depthTexture;

        public Builder(int width, int height) {
            this.hasDepth = false;
            this.width = width;
            this.height = height;
            this.formats = new ArrayList<>();
            this.internalFormats = new ArrayList<>();
            this.textureTypes = new ArrayList<>();
        }

        public Builder addColorAttachment(int format, int internalFormat, int textureType) {
            formats.add(format);
            internalFormats.add(internalFormat);
            textureTypes.add(textureType);
            return this;
        }

        public Builder setHasDepth(boolean hasDepth) {
            this.hasDepth = hasDepth;
            return this;
        }

        public Builder setDepthTexture(boolean depthTexture) {
            this.depthTexture = depthTexture;
            if (depthTexture) this.hasDepth = true;
            return this;
        }

        public FrameBuffer build() {
            if (formats.isEmpty()) {
                throw new IllegalStateException("At least one color attachment must be added.");
            }

            int numColorAttach = formats.size();
            int[] formatArray = formats.stream().mapToInt(Integer::intValue).toArray();
            int[] internalFormatArray = internalFormats.stream().mapToInt(Integer::intValue).toArray();
            int[] textureTypeArray = textureTypes.stream().mapToInt(Integer::intValue).toArray();

            formats.clear();
            internalFormats.clear();
            textureTypes.clear();

            return new FrameBuffer(width, height, numColorAttach, formatArray, internalFormatArray,
                    textureTypeArray, hasDepth, depthTexture);
        }
    }
}
