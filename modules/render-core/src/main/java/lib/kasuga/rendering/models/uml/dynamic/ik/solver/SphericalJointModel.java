package lib.kasuga.rendering.models.uml.dynamic.ik.solver;

import java.util.Objects;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import lib.kasuga.rendering.models.uml.dynamic.ik.DofState;
import lib.kasuga.rendering.models.uml.dynamic.ik.JointDefinition;
import lib.kasuga.rendering.models.uml.dynamic.ik.JointReference;
import lib.kasuga.rendering.models.uml.dynamic.ik.ResolvedJointDof;
import lib.kasuga.rendering.models.uml.dynamic.ik.ResolvedJointDof.DofKind;
import lib.kasuga.rendering.models.uml.math.Transform;

/** BIND joint-frame Euler box: R_local = R_bind R_frame Rz(z) Ry(y) Rx(x) R_frame^-1. */
public final class SphericalJointModel {
    private static final double TWO_PI = 2d * Math.PI;
    private final Quaternionf bind;
    private final Quaternionf frame;
    private final ResolvedJointDof dof;

    private SphericalJointModel(Transform bindLocal, JointDefinition joint) {
        bind = new Quaternionf(bindLocal.getRotation()).normalize();
        frame = joint.frameOrientation();
        dof = joint.resolveDof();
    }

    public static SphericalJointModel from(Transform bindLocal, JointDefinition joint) {
        Objects.requireNonNull(joint, "joint");
        if (joint.resolveDof().kind() != DofKind.SPHERICAL
                || joint.reference() != JointReference.BIND
                || (joint.dof() != null && joint.dof().translation() != null)) {
            throw new IllegalArgumentException("SPHERICAL requires rotation-only BIND DOF");
        }
        if (!HingeJointModel.supportsLocalTransform(bindLocal)) {
            throw new IllegalArgumentException("SPHERICAL bind local must be finite affine positive-uniform-scale geometry");
        }
        return new SphericalJointModel(bindLocal, joint);
    }

    public int activeCount() { return dof.activeCount(); }
    public int frameAxis(int variable) { return dof.axes().get(variable).frameAxis(); }

    /** Dense XYZ radians; LOCKED components remain zero. */
    public Vector3f projectAngles(Vector3f angles, Vector3f seed) {
        if (angles == null || !angles.isFinite()) {
            throw new IllegalArgumentException("spherical angles must be finite");
        }
        Vector3f result = new Vector3f();
        for (int variable = 0; variable < activeCount(); variable++) {
            int axis = frameAxis(variable);
            result.setComponent(axis, projectAngle(variable, angles.get(axis), seed == null ? 0f : seed.get(axis)));
        }
        return result;
    }

    /** Choose an equivalent 2*pi branch before clamping each independent active variable. */
    public float projectAngle(int variable, float q, float seed) {
        if (!Float.isFinite(q)) { throw new IllegalArgumentException("spherical angle must be finite"); }
        var limit = dof.axes().get(variable);
        if (limit.state() == DofState.FREE) { return nearest(q, seed); }
        float min = limit.min(), max = limit.max();
        if (q >= min && q <= max) { return q; }
        double low = Math.ceil((min - (double) q) / TWO_PI);
        double high = Math.floor((max - (double) q) / TWO_PI);
        if (low <= high) {
            double turns = Float.isFinite(seed) ? Math.rint((seed - (double) q) / TWO_PI) : low;
            return (float) (q + Math.clamp(turns, low, high) * TWO_PI);
        }
        long base = (long) Math.floor((min - (double) q) / TWO_PI);
        float best = q;
        double distance = Double.POSITIVE_INFINITY, seedDistance = Double.POSITIVE_INFINITY;
        for (long turns = base - 1; turns <= base + 2; turns++) {
            float value = (float) (q + turns * TWO_PI);
            double d = value < min ? min - (double) value : value > max ? value - (double) max : 0d;
            double s = Float.isFinite(seed) ? Math.abs(value - (double) seed) : 0d;
            if (d < distance - 1e-9 || (Math.abs(d - distance) <= 1e-9 && s < seedDistance)) {
                best = value; distance = d; seedDistance = s;
            }
        }
        return Math.clamp(best, min, max);
    }

    public Quaternionf localRotation(Vector3f angles) {
        if (angles == null || !angles.isFinite()) { throw new IllegalArgumentException("spherical angles must be finite"); }
        return new Quaternionf(bind).mul(frame)
                .mul(new Quaternionf().rotationZYX(angles.z, angles.y, angles.x))
                .mul(new Quaternionf(frame).conjugate()).normalize();
    }

    /** Extract both Euler branches, selecting the closest legal representation, then closest seed. */
    public Vector3f extractAngles(Quaternionf localRotation, Vector3f seed) {
        if (localRotation == null || !localRotation.isFinite()
                || !Float.isFinite(localRotation.lengthSquared()) || localRotation.lengthSquared() <= 1e-12f) {
            throw new IllegalArgumentException("localRotation must be finite and normalizable");
        }
        Vector3f reference = seed != null && seed.isFinite() ? seed : new Vector3f();
        Quaternionf r = new Quaternionf(frame).conjugate().mul(new Quaternionf(bind).conjugate())
                .mul(new Quaternionf(localRotation).normalize()).mul(frame).normalize();
        double xx = r.x, yy = r.y, zz = r.z, ww = r.w;
        // Matrix identities must share a double-precision norm near cos(y)=0. A rounded float
        // norm introduces inconsistent diagonals, amplified by 1/cos(y) in the atan2 branches.
        double norm = xx * xx + yy * yy + zz * zz + ww * ww;
        double m00 = 1d - 2d * (yy * yy + zz * zz) / norm;
        double m10 = 2d * (xx * yy + ww * zz) / norm;
        double sinY = Math.clamp(2d * (ww * yy - zz * xx) / norm, -1d, 1d);
        float y = (float) Math.atan2(sinY, Math.hypot(m00, m10));
        Vector3f[] branches;
        if (Math.hypot(m00, m10) <= 1e-6) {
            // At the singularity x/z share one rotation. Retain seed x and try box boundaries.
            double m01 = 2d * (xx * yy - ww * zz) / norm;
            double m11 = 1d - 2d * (xx * xx + zz * zz) / norm;
            float coupled = (float) Math.atan2(-m01, m11);
            float sign = sinY >= 0d ? 1f : -1f;
            Vector3f low = projectAngles(new Vector3f(-(float) Math.PI), reference);
            Vector3f high = projectAngles(new Vector3f((float) Math.PI), reference);
            float[] xs = { reference.x, 0f, low.x, high.x,
                    sign * (reference.z - coupled), sign * (low.z - coupled), sign * (high.z - coupled) };
            branches = new Vector3f[xs.length];
            for (int i = 0; i < xs.length; i++) { branches[i] = new Vector3f(xs[i], y, coupled + sign * xs[i]); }
        } else {
            float x = (float) Math.atan2(2d * (ww * xx + yy * zz) / norm,
                    1d - 2d * (xx * xx + yy * yy) / norm);
            float z = (float) Math.atan2(m10, m00);
            branches = new Vector3f[] { new Vector3f(x, y, z),
                    new Vector3f(x + (float) Math.PI, (float) Math.PI - y, z + (float) Math.PI) };
        }
        Vector3f best = null;
        double bestError = Double.POSITIVE_INFINITY, bestDistance = Double.POSITIVE_INFINITY;
        for (Vector3f branch : branches) {
            Vector3f equivalent = new Vector3f(nearest(branch.x, reference.x), nearest(branch.y, reference.y),
                    nearest(branch.z, reference.z));
            Vector3f projected = projectAngles(equivalent, reference);
            double error = quaternionError(localRotation, localRotation(projected));
            double distance = projected.distanceSquared(reference);
            if (error < bestError - 1e-10 || (Math.abs(error - bestError) <= 1e-10 && distance < bestDistance)) {
                best = equivalent; bestError = error; bestDistance = distance;
            }
        }
        return best;
    }

    public Vector3f projectRotation(Quaternionf rotation, Vector3f seed) {
        return projectAngles(extractAngles(rotation, seed), seed);
    }

    public boolean isLegalLocalRotation(Quaternionf rotation, Vector3f seed) {
        return quaternionError(rotation, localRotation(projectRotation(rotation, seed))) <= 2.5e-7;
    }

    public Transform correction(Transform baseLocal, Vector3f angles) {
        if (!HingeJointModel.supportsLocalTransform(baseLocal)) {
            throw new IllegalArgumentException("SPHERICAL base local must be finite affine positive-uniform-scale geometry");
        }
        return new Transform().mul(new Quaternionf(baseLocal.getRotation()).conjugate()
                .mul(localRotation(angles)).normalize());
    }

    /** Spatial Euler axes in the parent frame: R_bind R_frame {Rz Ry X, Rz Y, Z}. */
    Vector3f parentAxis(int variable, Vector3f angles) {
        int axis = frameAxis(variable);
        Vector3f result = new Vector3f().setComponent(axis, 1f);
        if (axis == 0) { new Quaternionf().rotationY(angles.y).transform(result); }
        if (axis < 2) { new Quaternionf().rotationZ(angles.z).transform(result); }
        return new Quaternionf(bind).mul(frame).transform(result).normalize();
    }

    private static float nearest(float q, float seed) {
        return Float.isFinite(seed) ? (float) (q + Math.rint((seed - (double) q) / TWO_PI) * TWO_PI) : q;
    }

    private static double quaternionError(Quaternionf a, Quaternionf b) {
        Quaternionf first = new Quaternionf(a).normalize(), second = new Quaternionf(b).normalize();
        double minus = 0d, plus = 0d;
        for (int i = 0; i < 4; i++) {
            double av = i == 0 ? first.x : i == 1 ? first.y : i == 2 ? first.z : first.w;
            double bv = i == 0 ? second.x : i == 1 ? second.y : i == 2 ? second.z : second.w;
            minus += (av - bv) * (av - bv); plus += (av + bv) * (av + bv);
        }
        return Math.min(minus, plus);
    }
}
