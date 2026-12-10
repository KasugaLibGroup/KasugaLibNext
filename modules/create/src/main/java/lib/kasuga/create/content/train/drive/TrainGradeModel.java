package lib.kasuga.create.content.train.drive;

import java.util.Objects;

/** Explicitly selected display policy, never an automatic backend detector or physics replacement.
 * Input grades are rise/horizontal-run permille in the declared forward direction. Output is
 * m/s², positive helping deceleration. Native physics remains fixed; external gravity must be supplied explicitly.
 */
public record TrainGradeModel(Backend backend, double downwardGravityMps2) {
    public enum Backend { CREATE, KASUGA, SIMURAIL, LOCONAUTICS, UNSUPPORTED }
    public TrainGradeModel {
        Objects.requireNonNull(backend);
        if (!Double.isFinite(downwardGravityMps2) || downwardGravityMps2 < 0
                || (backend == Backend.KASUGA || backend == Backend.CREATE || backend == Backend.UNSUPPORTED)
                && downwardGravityMps2 != 0) throw new IllegalArgumentException("gravity snapshot");
    }
    public static TrainGradeModel create() { return new TrainGradeModel(Backend.CREATE, 0); }
    public static TrainGradeModel kasuga() { return new TrainGradeModel(Backend.KASUGA, 0); }
    public static TrainGradeModel unsupported() { return new TrainGradeModel(Backend.UNSUPPORTED, 0); }
    public boolean supported() { return backend != Backend.UNSUPPORTED; }

    /** Grade-only route data has no azimuth: horizontal or upward gravity is unsupported. */
    public static TrainGradeModel vertical(Backend backend, double x, double y, double z) {
        if (backend != Backend.SIMURAIL && backend != Backend.LOCONAUTICS)
            throw new IllegalArgumentException("external backend");
        return !Double.isFinite(x) || !Double.isFinite(y) || !Double.isFinite(z) || x != 0 || z != 0 || y > 0
                ? unsupported() : new TrainGradeModel(backend, -y);
    }

    public double contribution(double uphillGradePermille) {
        if (!Double.isFinite(uphillGradePermille)) throw new IllegalArgumentException("grade");
        if (!supported()) throw new IllegalStateException("unsupported grade backend");
        if (backend == Backend.CREATE) return 0;
        if (backend == Backend.KASUGA) return TrainDynamicsSystem.gradeDecelerationMps2(uphillGradePermille);
        double ratio = uphillGradePermille / 1000;
        double value = downwardGravityMps2 * (ratio / Math.hypot(1, ratio));
        return backend == Backend.LOCONAUTICS ? Math.min(0, value) : value;
    }

}
