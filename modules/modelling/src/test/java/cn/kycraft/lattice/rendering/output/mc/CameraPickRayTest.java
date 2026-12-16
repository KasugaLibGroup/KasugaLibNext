package cn.kycraft.lattice.rendering.output.mc;

import org.joml.Matrix4d;
import org.joml.Matrix4f;
import org.joml.Vector3d;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class CameraPickRayTest {
    private static Matrix4f perspective() {
        return new Matrix4f().perspective((float) Math.toRadians(48), 16f / 9f, .05f, 128);
    }

    @Test void straightDownIsWellDefinedAtThePole() {
        // Camera looks down -Y. No forward cross up / lookAt singularity.
        var down = new Matrix4f().rotationX((float) Math.PI / 2);
        var ray = CameraPickRay.unproject(perspective(), down, 480, 270, 960, 540);
        assertNotNull(ray);
        assertEquals(-.05, ray.start().y, 1e-6);
        assertEquals(-128, ray.end().y, .02);
        assertEquals(0, ray.end().x, .0001);
        assertEquals(0, ray.end().z, .0001);
    }

    @Test void topLeftInputAndHiDpiScaling() {
        var a = CameraPickRay.unproject(perspective(), new Matrix4f(), 120, 54, 480, 270);
        var b = CameraPickRay.unproject(perspective(), new Matrix4f(), 240, 108, 960, 540);
        assertEquals(a, b);
        assertTrue(a.start().x < 0 && a.start().y > 0 && a.start().z < 0);
    }

    @Test void offAxisProjectionWithRollRoundTripsAtMultipleDepths() {
        var projection = new Matrix4f().frustum(-.035f, .051f, -.025f, .019f, .05f, 168);
        var view = new Matrix4f().rotateZ(.43f).rotateX(1.05f).rotateY(-2.35f);
        var project = new Matrix4d(projection).mul(new Matrix4d(view));
        for (int x : new int[]{0, 255, 480, 959}) for (int y : new int[]{0, 164, 270, 539}) {
            var ray = CameraPickRay.unproject(projection, view, x + .5, y + .5, 960, 540);
            for (double t : new double[]{0, .01, .5, 1}) {
                var ndc = project.transformProject(new Vector3d(ray.start()).lerp(ray.end(), t));
                assertEquals(x + .5, (ndc.x + 1) * 480, 1e-6);
                assertEquals(y + .5, (1 - ndc.y) * 270, 1e-6);
                assertTrue(ndc.z >= -1.0001 && ndc.z <= 1.0001);
            }
        }
    }

    @Test void parallelProjectionUsesPerPixelOrigins() {
        var ortho = new Matrix4f().ortho(-8, 8, -4, 4, .1f, 70);
        var a = CameraPickRay.unproject(ortho, new Matrix4f(), 100, 100, 400, 200);
        var b = CameraPickRay.unproject(ortho, new Matrix4f(), 300, 100, 400, 200);
        assertEquals(-4, a.start().x, 1e-6);
        assertEquals(4, b.start().x, 1e-6);
        assertEquals(b.start().x, b.end().x, 1e-6);
    }

    @Test void unavailableAndOffImageInputsNeverProduceRays() {
        var p = perspective();
        var v = new Matrix4f();
        for (double[] input : new double[][]{
                {-1, 0, 100, 100}, {0, -1, 100, 100}, {100, 0, 100, 100}, {0, 100, 100, 100},
                {0, 0, 0, 100}, {0, 0, 100, -1}, {Double.NaN, 0, 100, 100}, {0, 0, Double.POSITIVE_INFINITY, 100}})
            assertNull(CameraPickRay.unproject(p, v, input[0], input[1], input[2], input[3]));
        assertNull(CameraPickRay.unproject(new Matrix4f().zero(), v, 0, 0, 1, 1));
    }

    @Test void hugeFarPlaneCannotCreateUnboundedTraversal() {
        var projection = new Matrix4f().perspective(.7f, 1, .05f, 32768);
        var ray = CameraPickRay.unproject(projection, new Matrix4f(), 0, 0, 1, 1);
        assertEquals(2048, ray.start().distance(ray.end()), 1e-6);
    }
}
