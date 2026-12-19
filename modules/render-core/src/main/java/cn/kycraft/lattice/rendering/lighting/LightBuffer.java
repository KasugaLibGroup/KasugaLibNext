package cn.kycraft.lattice.rendering.lighting;

import java.nio.ByteBuffer;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.joml.Matrix4d;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.joml.Vector3d;

/**
 * Writes the shared six-vec4 light record used by the world-light shaders.
 *
 * <p>The slots contain camera-relative position/range, RGB/intensity, the first oriented
 * emitter axis/half-width, the second axis/half-height, type/flags/medium settings, and
 * spot aperture, surface lighting flag, Gaussian profile flag and rain density.
 * The aperture scales with the frame transform like the range.
 * Spots and masked volumes use the two axis slots for their oriented basis and cone slopes,
 * and the flag slot for a mask texel address. Camera subtraction precedes float conversion.</p>
 */
public final class LightBuffer {
    /** Number of bytes in one packed light record. */
    public static final int BYTES_PER_LIGHT = 6 * 4 * Float.BYTES;
    /** Number of RGBA32F texels in one packed light record. */
    public static final int RECORD_TEXELS = BYTES_PER_LIGHT / 16;

    private LightBuffer() {}

    /** Reusable record-first allocation. Shader addresses are represented as exact floats. */
    public static final class Layout {
        private final Map<LightMask, Integer> addresses = new LinkedHashMap<>();
        private int count;
        private int texels;

        /**
         * Reserves light records in input order, then admits whole mask grids in that order.
         * Reused mask instances take only one slot. A dropped mask leaves its light unmasked;
         * if the records alone exceed capacity, trailing lights are omitted.
         *
         * @param lights ordered frames to pack
         * @param maxTexels capacity in RGBA32F texels, clamped to the exact-address range
         * @return required output bytes, excluding any tile suffix
         */
        public int prepare(List<LightFrame> lights, int maxTexels) {
            addresses.clear();
            int limit = Math.clamp(maxTexels, 0, 1 << 24);
            count = Math.min(lights.size(), limit / RECORD_TEXELS);
            texels = count * RECORD_TEXELS;
            for (int i = 0; i < count; i++) {
                LightMask mask = lights.get(i).source().mask();
                if (mask == null || addresses.containsKey(mask) || mask.texels() > limit - texels) continue;
                addresses.put(mask, texels);
                texels += mask.texels();
            }
            return texels * 16;
        }

        /** Number of packed light records. */
        public int count() { return count; }

        /** Actual mask storage, excluding dropped grids and duplicate references. */
        public int maskTexels() { return texels - count * RECORD_TEXELS; }

        /**
         * Writes records followed by mask grids. Address zero retains the unmasked cone or sphere.
         *
         * @param output buffer positioned at the start of this texture-buffer slice, with enough bytes remaining
         * @param lights the same ordered light list passed to the most recent preparation
         * @param eyeX camera world-space X coordinate
         * @param eyeY camera world-space Y coordinate
         * @param eyeZ camera world-space Z coordinate
         */
        public void write(ByteBuffer output, List<LightFrame> lights, double eyeX, double eyeY, double eyeZ) {
            for (int i = 0; i < count; i++) {
                LightFrame frame = lights.get(i);
                int address = addresses.getOrDefault(frame.source().mask(), 0);
                LightBuffer.write(output, frame, eyeX, eyeY, eyeZ, address);
            }
            for (LightMask mask : addresses.keySet()) mask.write(output);
        }
    }

    /**
     * Uses the exact packed cone basis, including mirrored axes, to project camera-relative geometry.
     * The camera sits at the truncated cone's virtual apex when the record carries an aperture.
     *
     * @param data packed records from {@link #write}
     * @param index zero-based spot record index
     * @return view matrix with the light looking down negative Z
     */
    public static Matrix4f spotView(ByteBuffer data, int index) {
        int start = index * BYTES_PER_LIGHT;
        Vector3f u = new Vector3f(start + 32, data);
        Vector3f v = new Vector3f(start + 48, data);
        Vector3f z = u.cross(v, new Vector3f()).mul(-Math.signum(data.getFloat(start + 60)));
        float slope = Math.abs(data.getFloat(start + 60));
        // One aperture-radius-slope behind the emitter: the truncated cone's boundary lines
        // pass through this virtual apex, so the frustum covers the widened beam exactly.
        float aperture = slope > 1e-6f ? data.getFloat(start + 80) / slope : 0f;
        return new Matrix4f(u.x, v.x, z.x, 0, u.y, v.y, z.y, 0, u.z, v.z, z.z, 0, 0, 0, 0, 1)
                .translate(-(data.getFloat(start) + z.x * aperture),
                        -(data.getFloat(start + 4) + z.y * aperture),
                        -(data.getFloat(start + 8) + z.z * aperture));
    }

    /**
     * Appends an unmasked world-space light record to {@code output}.
     * For masked lights use {@link #write(ByteBuffer, LightFrame, double, double, double, int)}.
     *
     * @param output destination buffer; its position advances by {@link #BYTES_PER_LIGHT}
     * @param light light settings already expressed in world coordinates
     * @param eyeX camera world-space X coordinate
     * @param eyeY camera world-space Y coordinate
     * @param eyeZ camera world-space Z coordinate
     */
    public static void write(ByteBuffer output, LightSource light, double eyeX, double eyeY, double eyeZ) {
        write(output, LightFrame.world(light), eyeX, eyeY, eyeZ);
    }

    /**
     * Appends an unmasked transformed light record to {@code output}.
     * For masked lights use {@link #write(ByteBuffer, LightFrame, double, double, double, int)}.
     *
     * @param output destination buffer; its position advances by {@link #BYTES_PER_LIGHT}
     * @param frame light settings and local-to-world transform
     * @param eyeX camera world-space X coordinate
     * @param eyeY camera world-space Y coordinate
     * @param eyeZ camera world-space Z coordinate
     */
    public static void write(ByteBuffer output, LightFrame frame, double eyeX, double eyeY, double eyeZ) {
        if (frame.source().mask() != null) throw new IllegalArgumentException("Masked lights need a layout or an explicit address");
        write(output, frame, eyeX, eyeY, eyeZ, 0);
    }

    /**
     * Appends a record referencing a shared mask in the same texture buffer.
     *
     * @param output destination for the fixed-size light record
     * @param frame light and placement
     * @param eyeX camera X
     * @param eyeY camera Y
     * @param eyeZ camera Z
     * @param maskTexel absolute header index written by {@link LightMask#write}, zero to disable the mask
     */
    public static void write(ByteBuffer output, LightFrame frame, double eyeX, double eyeY, double eyeZ, int maskTexel) {
        LightSource light = frame.source();
        if (maskTexel < 0 || maskTexel > (1 << 24) || (light.mask() == null && maskTexel > 0)) {
            throw new IllegalArgumentException("Expected an exact texel address for each masked light");
        }
        Vector3d position = frame.position();
        output.putFloat((float) (position.x - eyeX)).putFloat((float) (position.y - eyeY))
                .putFloat((float) (position.z - eyeZ)).putFloat((float) (light.range() * frame.rangeScale()));
        output.putFloat(light.color().red()).putFloat(light.color().green())
                .putFloat(light.color().blue()).putFloat(light.intensity());
        double yaw = Math.toRadians(light.yaw());
        double pitch = Math.toRadians(light.pitch());
        Matrix4d transform = frame.transform();
        Vector3d axisU = transform.transformDirection(new Vector3d(Math.cos(yaw), 0, -Math.sin(yaw)));
        Vector3d axisV = transform.transformDirection(new Vector3d(Math.sin(yaw) * Math.sin(pitch), Math.cos(pitch), Math.cos(yaw) * Math.sin(pitch)));
        float u = light.width() * .5f;
        float v = light.height() * .5f;
        int flags = light.type() == LightSource.Type.AREA && light.twoSided() ? 1 : 0;
        if (light.type() == LightSource.Type.SPOT || light.mask() != null) {
            // Keep the transformed aim under shear. The outer slope's sign preserves mirrored frames.
            Vector3d forward = transform.transformDirection(new Vector3d(Math.sin(yaw) * Math.cos(pitch),
                    -Math.sin(pitch), Math.cos(yaw) * Math.cos(pitch))).normalize();
            axisU.fma(-forward.dot(axisU), forward).normalize();
            double handedness = Math.signum(transform.determinant());
            forward.cross(axisU, axisV).mul(handedness);
            u = (float) Math.tan(Math.toRadians(light.innerAngle()));
            v = (float) (handedness * Math.tan(Math.toRadians(light.outerAngle())));
            flags = maskTexel;
        }
        output.putFloat((float) axisU.x).putFloat((float) axisU.y).putFloat((float) axisU.z).putFloat(u);
        output.putFloat((float) axisV.x).putFloat((float) axisV.y).putFloat((float) axisV.z).putFloat(v);
        output.putFloat(light.type().ordinal()).putFloat(flags)
                .putFloat(light.density()).putFloat(light.anisotropy());
        output.putFloat((float) (light.baseRadius() * frame.rangeScale()))
                .putFloat(light.surfaceLighting() ? 1f : 0f)
                .putFloat(light.gaussianBeam() ? 1f : 0f).putFloat(light.rainDensity());
    }
}
