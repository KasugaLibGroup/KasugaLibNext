package cn.kycraft.lattice.rendering.output;

/**
 * Owns destination storage and renders the final presentation into it, resizing
 * to the requested pixel dimensions. Must restore the backend's render target
 * and viewport on success and failure. Closing retires storage; callers never close
 * the returned resource. The router shares it read-only between view consumers,
 * which must restore any other backend state they change.
 */
public interface FrameOutputTarget<T> extends AutoCloseable {
    T capture(FrameBlitter blitter, int width, int height);
}
