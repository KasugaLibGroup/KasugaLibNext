package cn.kycraft.lattice.rendering.lighting;

import java.nio.ByteBuffer;
import org.joml.Matrix4d;
import org.joml.Vector3d;

/**
 * Writes the shared five-vec4 light record used by the world-light shaders.
 *
 * <p>The slots contain camera-relative position/range, RGB/intensity, the first oriented
 * emitter axis/half-width, the second axis/half-height, and type/flags/medium settings.
 * Spots and masked volumes use the two axis slots for their oriented basis and cone slopes,
 * and the flag slot for a mask texel address. Camera subtraction precedes float conversion.</p>
 */
public final class LightBuffer {
    /** Number of bytes in one packed light record. */
    public static final int BYTES_PER_LIGHT = 5 * 4 * Float.BYTES;

    private LightBuffer() {}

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
     * @param maskTexel absolute header index written by {@link LightMask#write}, zero for no mask
     */
    public static void write(ByteBuffer output, LightFrame frame, double eyeX, double eyeY, double eyeZ, int maskTexel) {
        LightSource light = frame.source();
        if (maskTexel < 0 || maskTexel > (1 << 24) || (light.mask() != null) != (maskTexel > 0)) {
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
    }
}
