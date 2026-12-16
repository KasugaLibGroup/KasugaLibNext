package cn.kycraft.lattice.rendering.output.mc;

import org.joml.Matrix4d;
import org.joml.Matrix4fc;
import org.joml.Vector3d;

/** The visible part of a cursor ray, in camera-relative world coordinates. */
record CameraPickRay(Vector3d start, Vector3d end) {
    // Bound DDA work even if a projection modifier places the far plane arbitrarily far away.
    private static final double MAX_LENGTH = 2048;

    static CameraPickRay unproject(Matrix4fc projection, Matrix4fc modelView,
                                    double x, double y, double width, double height) {
        if (!(x >= 0 && x < width && y >= 0 && y < height)
                || !Double.isFinite(width) || !Double.isFinite(height)) return null;
        double nx = x / width * 2 - 1, ny = 1 - y / height * 2;
        // MC's model-view is relative to the camera. Do not round large world coordinates to floats.
        var inverse = new Matrix4d(projection).mul(new Matrix4d(modelView)).invert();
        var start = inverse.transformProject(new Vector3d(nx, ny, -1));
        var end = inverse.transformProject(new Vector3d(nx, ny, 1));
        if (!start.isFinite() || !end.isFinite()) return null;
        double length = start.distance(end);
        if (!Double.isFinite(length) || length < 1e-7) return null;
        if (length > MAX_LENGTH) end.sub(start).mul(MAX_LENGTH / length).add(start);
        return new CameraPickRay(start, end);
    }
}
