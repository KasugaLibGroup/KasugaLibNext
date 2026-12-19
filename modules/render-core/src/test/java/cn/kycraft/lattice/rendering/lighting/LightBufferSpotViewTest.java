package cn.kycraft.lattice.rendering.lighting;

import org.joml.Matrix4d;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

import static org.junit.jupiter.api.Assertions.assertEquals;

class LightBufferSpotViewTest {
    private static ByteBuffer pack(LightSource light) {
        // Direct buffers match the production TBO backing that spotView reads through JOML's
        // native-address fast path; heap buffers would crash it in this JDK.
        ByteBuffer data = ByteBuffer.allocateDirect(LightBuffer.BYTES_PER_LIGHT).order(ByteOrder.nativeOrder());
        LightBuffer.write(data, light, 0, 0, 0);
        assertEquals(LightBuffer.BYTES_PER_LIGHT, data.position());
        return (ByteBuffer) data.flip();
    }

    @Test void viewSitsAtTheTruncatedConesVirtualApex() {
        // A 45 degree outer slope of 1 with a 1-block aperture puts the virtual apex 1 block behind.
        ByteBuffer data = pack(LightSource.spot(1, 2, 3).cone(25, 45).baseRadius(1).build());
        Matrix4f view = LightBuffer.spotView(data, 0);
        assertPosition(view, 1, 2, 2, 0, 0, 0);
        // The emitter sits one unit in front of the apex camera.
        assertPosition(view, 1, 2, 3, 0, 0, -1);
    }

    @Test void zeroApertureKeepsTheCameraAtTheEmitter() {
        ByteBuffer data = pack(LightSource.spot(1, 2, 3).cone(25, 45).build());
        Matrix4f view = LightBuffer.spotView(data, 0);
        assertPosition(view, 1, 2, 3, 0, 0, 0);
        // Behind the light maps to positive view-space z.
        assertPosition(view, 1, 2, 2, 0, 0, 1);
    }

    @Test void apertureScalesWithTheFrameTransformLikeRange() {
        LightSource spot = LightSource.spot(0, 0, 0).baseRadius(1.25f).build();
        ByteBuffer data = ByteBuffer.allocateDirect(LightBuffer.BYTES_PER_LIGHT).order(ByteOrder.nativeOrder());
        LightBuffer.write(data, new LightFrame(spot, new Matrix4d().scaling(2)), 0, 0, 0);
        assertEquals(2.5f, data.getFloat(80), 1e-6f);
        assertEquals(32f, data.getFloat(12), 1e-6f);
    }

    private static void assertPosition(Matrix4f view, float x, float y, float z, float ex, float ey, float ez) {
        Vector3f actual = view.transformPosition(new Vector3f(x, y, z));
        assertEquals(ex, actual.x, 1e-6f);
        assertEquals(ey, actual.y, 1e-6f);
        assertEquals(ez, actual.z, 1e-6f);
    }
}
