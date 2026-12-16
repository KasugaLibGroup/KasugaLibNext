package cn.kycraft.lattice.rendering.models.uml.dynamic.ik.solver;

import java.util.List;

import org.joml.Vector3f;

import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.IkPose;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.IkSo3;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.IkSolveStatus;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.IkTaskMask;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.IkTaskWeights;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.SolverSettings;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.codec.IkDiagnostic;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.binding.BoundIkChain;
import cn.kycraft.lattice.rendering.models.uml.structure.skeleton.Bone;

/**
 * 单链 REVOLUTE/SPHERICAL 的耦合 DLS 求解器。
 *
 * <p>每一步在 solve-space 同时处理位置与朝向误差：</p>
 * <pre>
 * e_p = p_goal - p_effectorFrame
 * e_R = Log(R_goal * inverse(R_effectorFrame))
 * </pre>
 *
 * <p>位置行按 block、朝向行乘以 characteristicLength 化为 block 量纲，任务 mask && weight&gt;0
 * 决定实际行；variableScales 缩放参数列。阻尼通过正规方程对角加载
 * {@code (damping * characteristicLength)^2} 实现，不做显式矩阵求逆。解出增量后统一按
 * maxRotationStep 限制每关节旋转变量增量的 L2 模长；maxTranslationStep 独立限制平移变量的 L2 模长与 effector 步长，
 * 再做有界回溯线搜索，只在加权误差单调下降时接受。</p>
 *
 * <p>工作量单位：一次完整链 FK 为 1 个 work unit。每次 DLS 迭代的线性化预留 1 个，每个线搜索
 * 候选求值在计算前再预留 1 个；预留超过请求预算时不开始新工作。iterationsUsed 只统计被接受的
 * DLS 步，workUnitsReserved 统计全部预留，两者不混用。</p>
 *
 * <p>{@code previous} 不是私有失败尝试缓存：它始终从本次输入姿态（含 runtime 已提交的 correction）
 * 提取 seed，因此 restore/动画换帧后不会拿到过期 backend 状态。本类型不保存跨调用角状态，不共享
 * 任何 backend 或 Skeleton 状态，不修改 Bone。</p>
 */
final class DlsSolver implements IkSolver {

    private static final int MAX_LINE_SEARCH_HALVINGS = 8;
    private static final double MIN_STEP_RADIANS = 1.0e-9;
    private static final double SINGULAR_PIVOT = 1.0e-12;
    private static final double IMPROVEMENT_EPSILON = 1.0e-12;

    private final BoundIkChain chain;
    private boolean closed;

    DlsSolver(BoundIkChain chain) {
        this.chain = chain;
    }

    @Override
    public IkSolveAttempt solve(IkSolveRequest request, IkPoseAccess pose, IkPoseWriter candidate) {
        if (closed) {
            throw new IllegalStateException("solver is closed");
        }
        if (request.chain() != chain) {
            throw new IllegalArgumentException("request does not belong to this solver's bound chain");
        }
        SolverSettings settings = request.settings();
        IkPose goal = request.target().pose();
        IkTaskMask mask = request.target().mask();
        IkTaskWeights weights = request.target().weights();

        boolean positionActive = weights.position() > 0f && (mask.px() || mask.py() || mask.pz());
        boolean orientationActive = weights.orientation() > 0f && (mask.rx() || mask.ry() || mask.rz());
        if (!positionActive && !orientationActive) {
            return failure(IkSolveStatus.INVALID_INPUT, IkDiagnostic.Code.INVALID_VALUE,
                    "DLS requires at least one active positive-weight task component");
        }
        String seedStrategy = settings.seedStrategy();
        if (!DlsSolverProvider.supportsSeed(seedStrategy)) {
            return failure(IkSolveStatus.UNSUPPORTED, IkDiagnostic.Code.UNSUPPORTED_TASK,
                    "unsupported DLS seed strategy '" + seedStrategy + "'");
        }

        DlsChainKinematics kinematics;
        try {
            kinematics = DlsChainKinematics.capture(chain, pose);
        } catch (IllegalArgumentException exception) {
            return failure(IkSolveStatus.INVALID_INPUT, IkDiagnostic.Code.INVALID_VALUE,
                    "DLS chain geometry is not supported: " + exception.getMessage());
        }
        int dofCount = kinematics.dofCount();
        if (settings.variableScales().length != dofCount) {
            return failure(IkSolveStatus.UNSUPPORTED, IkDiagnostic.Code.UNSUPPORTED_TASK,
                    "DLS variableScales count " + settings.variableScales().length
                            + " does not match the " + dofCount + " compiled DOF");
        }

        float[] seeds = new float[dofCount];
        float[] angles = seedAngles(kinematics, pose, seedStrategy, seeds);
        angles = kinematics.project(angles, seeds);

        int budget = request.workBudget();
        int work = 0;
        int iterations = 0;

        DlsChainKinematics.Sample sample = new DlsChainKinematics.Sample(dofCount);
        DlsChainKinematics.Sample probe = new DlsChainKinematics.Sample(dofCount);
        LinearScratch linear = new LinearScratch(dofCount);
        if (!reserve(work, budget)) {
            return new IkSolveAttempt(IkSolveStatus.BUDGET_EXHAUSTED, 0, 0, List.of());
        }
        work++;
        kinematics.evaluate(angles, sample);
        if (!finite(sample)) {
            return failure(IkSolveStatus.INVALID_INPUT, IkDiagnostic.Code.INVALID_VALUE,
                    "DLS seed pose produced non-finite geometry");
        }
        Residual residual = residual(kinematics, sample, goal, mask, weights);
        if (residual == null) {
            return failure(IkSolveStatus.INVALID_INPUT, IkDiagnostic.Code.INVALID_VALUE,
                    "DLS residual is non-finite");
        }
        if (residual.satisfied(settings)) {
            write(candidate, kinematics, angles);
            return new IkSolveAttempt(IkSolveStatus.SATISFIED, 0, work, List.of());
        }

        IkSolveStatus status = IkSolveStatus.STALLED;
        while (iterations < settings.iterations()) {
            if (!reserve(work, budget)) {
                status = IkSolveStatus.BUDGET_EXHAUSTED;
                break;
            }
            double[] delta = solveStep(kinematics, sample, goal, mask, weights, settings, linear);
            work++;
            if (delta == null) {
                status = IkSolveStatus.STALLED;
                break;
            }
            double factor = stepFactor(kinematics, sample, delta, settings, positionActive);
            if (!(factor > 0d) || !Double.isFinite(factor)) {
                status = IkSolveStatus.STALLED;
                break;
            }
            if (factor < 1d) {
                for (int index = 0; index < delta.length; index++) {
                    delta[index] *= factor;
                }
            }
            if (maxAbs(delta) < MIN_STEP_RADIANS) {
                status = IkSolveStatus.STALLED;
                break;
            }

            double currentError = residual.weighted(weights, settings.characteristicLength());
            boolean accepted = false;
            boolean exhausted = false;
            float[] trial = new float[dofCount];
            for (int attempt = 0; attempt <= MAX_LINE_SEARCH_HALVINGS; attempt++) {
                if (attempt > 0) {
                    for (int index = 0; index < delta.length; index++) {
                        delta[index] *= 0.5d;
                    }
                    if (maxAbs(delta) < MIN_STEP_RADIANS) {
                        break;
                    }
                }
                for (int index = 0; index < dofCount; index++) {
                    trial[index] = angles[index] + (float) delta[index];
                }
                trial = kinematics.project(trial, angles);
                if (!reserve(work, budget)) {
                    exhausted = true;
                    break;
                }
                work++;
                kinematics.evaluate(trial, probe);
                if (!finite(probe)) {
                    continue;
                }
                if (positionActive && settings.maxTranslationStep() > 0f
                        && actualDisplacement(sample, probe) > settings.maxTranslationStep() * 1.0001d) {
                    continue;
                }
                Residual trialResidual = residual(kinematics, probe, goal, mask, weights);
                if (trialResidual == null) {
                    continue;
                }
                double trialError = trialResidual.weighted(weights, settings.characteristicLength());
                double required = Math.max(IMPROVEMENT_EPSILON, currentError * 1.0e-10d);
                if (!(trialError <= currentError - required)) {
                    continue;
                }
                angles = trial;
                DlsChainKinematics.Sample swap = sample;
                sample = probe;
                probe = swap;
                residual = trialResidual;
                iterations++;
                accepted = true;
                break;
            }
            if (exhausted) {
                status = IkSolveStatus.BUDGET_EXHAUSTED;
                break;
            }
            if (!accepted) {
                status = IkSolveStatus.STALLED;
                break;
            }
            if (residual.satisfied(settings)) {
                status = IkSolveStatus.SATISFIED;
                break;
            }
        }

        write(candidate, kinematics, angles);
        return new IkSolveAttempt(status, iterations, work, List.of());
    }

    // ------------------------------------------------------------------
    // Seeding / residuals
    // ------------------------------------------------------------------

    private static float[] seedAngles(DlsChainKinematics kinematics, IkPoseAccess pose,
            String strategy, float[] seeds) {
        int count = kinematics.dofCount();
        if (strategy.equals(DlsSolverProvider.SEED_BIND)) {
            return new float[count];
        }
        // current and previous both read the frozen input pose; previous used to keep a private
        // per-solver cache, but a failed, non-committed attempt must never become the next seed.
        return kinematics.currentAngles(pose, seeds);
    }

    private static Residual residual(DlsChainKinematics kinematics, DlsChainKinematics.Sample sample,
            IkPose goal, IkTaskMask mask, IkTaskWeights weights) {
        Vector3f positionError = goal.position().sub(sample.framePosition(new Vector3f()));
        Vector3f rotation = IkSo3.rotationVector(goal.orientation(), sample.frameRotation(), new Vector3f());
        if (!positionError.isFinite() || !rotation.isFinite()) {
            return null;
        }
        boolean positionActive = weights.position() > 0f && (mask.px() || mask.py() || mask.pz());
        boolean orientationActive = weights.orientation() > 0f && (mask.rx() || mask.ry() || mask.rz());
        double positionSquared = 0d;
        if (positionActive) {
            if (mask.px()) {
                positionSquared += (double) positionError.x * positionError.x;
            }
            if (mask.py()) {
                positionSquared += (double) positionError.y * positionError.y;
            }
            if (mask.pz()) {
                positionSquared += (double) positionError.z * positionError.z;
            }
        }
        double orientationSquared = 0d;
        if (orientationActive) {
            if (mask.rx()) {
                orientationSquared += (double) rotation.x * rotation.x;
            }
            if (mask.ry()) {
                orientationSquared += (double) rotation.y * rotation.y;
            }
            if (mask.rz()) {
                orientationSquared += (double) rotation.z * rotation.z;
            }
        }
        return new Residual(positionActive, Math.sqrt(positionSquared),
                orientationActive, Math.sqrt(orientationSquared));
    }

    // ------------------------------------------------------------------
    // Damped least squares step
    // ------------------------------------------------------------------

    /** Returns the parameter-space increment (unscaled by variableScales) or null when singular. */
    private static double[] solveStep(DlsChainKinematics kinematics, DlsChainKinematics.Sample sample,
            IkPose goal, IkTaskMask mask, IkTaskWeights weights, SolverSettings settings, LinearScratch scratch) {
        int count = kinematics.dofCount();
        float[] scales = settings.variableScales();
        Vector3f effector = sample.framePosition(new Vector3f());
        float[] positionRows = scratch.positionRows;
        float[] orientationRows = scratch.orientationRows;
        Vector3f lever = new Vector3f();
        for (int index = 0; index < count; index++) {
            Vector3f axis = sample.axis(index);
            lever.set(effector).sub(sample.pivot(index));
            Vector3f column = (kinematics.isTranslation(index) ? new Vector3f(axis)
                    : axis.cross(lever, new Vector3f())).mul(scales[index]);
            positionRows[index] = column.x;
            positionRows[count + index] = column.y;
            positionRows[2 * count + index] = column.z;
            orientationRows[index] = kinematics.isTranslation(index) ? 0f : axis.x * scales[index];
            orientationRows[count + index] = kinematics.isTranslation(index) ? 0f : axis.y * scales[index];
            orientationRows[2 * count + index] = kinematics.isTranslation(index) ? 0f : axis.z * scales[index];
        }

        Vector3f positionError = goal.position().sub(effector);
        Vector3f rotationError = IkSo3.rotationVector(goal.orientation(), sample.frameRotation(), new Vector3f());
        if (!rotationError.isFinite() || !positionError.isFinite()) {
            return null;
        }
        double positionWeight = Math.sqrt(Math.max(0f, weights.position()));
        double orientationWeight = Math.sqrt(Math.max(0f, weights.orientation()))
                * settings.characteristicLength();

        int rows = 0;
        for (int component = 0; component < 3; component++) {
            if (componentActive(mask, weights, component, true)) {
                rows++;
            }
        }
        for (int component = 0; component < 3; component++) {
            if (componentActive(mask, weights, component, false)) {
                rows++;
            }
        }
        if (rows == 0) {
            return null;
        }
        double[][] a = scratch.taskRows;
        double[] e = scratch.error;
        int row = 0;
        for (int component = 0; component < 3; component++) {
            if (!componentActive(mask, weights, component, true)) {
                continue;
            }
            double sign = positionWeight;
            for (int index = 0; index < count; index++) {
                a[row][index] = positionRows[component * count + index] * sign;
            }
            e[row] = component(positionError, component) * sign;
            row++;
        }
        for (int component = 0; component < 3; component++) {
            if (!componentActive(mask, weights, component, false)) {
                continue;
            }
            for (int index = 0; index < count; index++) {
                a[row][index] = orientationRows[component * count + index] * orientationWeight;
            }
            e[row] = component(rotationError, component) * orientationWeight;
            row++;
        }

        double[][] normal = scratch.normal;
        double[] gradient = scratch.gradient;
        java.util.Arrays.fill(gradient, 0d);
        for (double[] normalRow : normal) {
            java.util.Arrays.fill(normalRow, 0d);
        }
        for (int r = 0; r < rows; r++) {
            for (int j = 0; j < count; j++) {
                if (a[r][j] == 0d) {
                    continue;
                }
                gradient[j] += a[r][j] * e[r];
                for (int k = 0; k < count; k++) {
                    normal[j][k] += a[r][j] * a[r][k];
                }
            }
        }
        double lambda = diagonalLoad(settings.damping(), settings.characteristicLength());
        if (!(lambda > 0d)) {
            lambda = 1.0e-6d;
        }
        double diagonalLoad = lambda * lambda;
        for (int j = 0; j < count; j++) {
            normal[j][j] += diagonalLoad;
        }
        double[] solution = cholesky(normal, gradient, count);
        if (solution == null) {
            return null;
        }
        for (int index = 0; index < count; index++) {
            solution[index] *= scales[index];
        }
        return solution;
    }

    /**
     * 单位：block。正规方程的对角加载系数 λ = damping * characteristicLength。
     * 两个 float 先在 double 中相乘：极小的正有限值不能在 float 下溢成 0 后被兜底值替换。
     */
    static double diagonalLoad(float damping, float characteristicLength) {
        return (double) damping * (double) characteristicLength;
    }

    /** Per-solve buffers; rows are rebuilt and accumulators reset without changing arithmetic order. */
    private static final class LinearScratch {
        final float[] positionRows;
        final float[] orientationRows;
        final double[][] taskRows;
        final double[] error;
        final double[][] normal;
        final double[] gradient;

        LinearScratch(int dofs) {
            positionRows = new float[3 * dofs];
            orientationRows = new float[3 * dofs];
            taskRows = new double[6][dofs];
            error = new double[6];
            normal = new double[dofs][dofs];
            gradient = new double[dofs];
        }
    }

    /** Independent rotation/translation caps followed by uniform predicted TCP displacement scaling. */
    private static double stepFactor(DlsChainKinematics kinematics, DlsChainKinematics.Sample sample,
            double[] delta, SolverSettings settings, boolean positionActive) {
        double factor = 1d;
        double largest = kinematics.maxRotationIncrement(delta);
        if (kinematics.translationCount() == 0) {
            // Preserve the original rotation-only arithmetic, including a zero step limit.
            if (largest > settings.maxRotationStep()) {
                factor = settings.maxRotationStep() / largest;
            }
        } else {
            double rotationFactor = largest > settings.maxRotationStep() ? settings.maxRotationStep() / largest : 1d;
            double translation = kinematics.maxTranslationIncrement(delta);
            double translationFactor = translation > settings.maxTranslationStep()
                    ? settings.maxTranslationStep() / translation : 1d;
            for (int index = 0; index < delta.length; index++) {
                double channelFactor = kinematics.isTranslation(index) ? translationFactor : rotationFactor;
                if (channelFactor < 1d) { delta[index] *= channelFactor; }
            }
        }
        if (positionActive && settings.maxTranslationStep() > 0f) {
            int count = kinematics.dofCount();
            Vector3f effector = sample.framePosition(new Vector3f());
            Vector3f predicted = new Vector3f();
            Vector3f lever = new Vector3f();
            for (int index = 0; index < count; index++) {
                lever.set(effector).sub(sample.pivot(index));
                Vector3f column = (kinematics.isTranslation(index) ? new Vector3f(sample.axis(index))
                        : sample.axis(index).cross(lever, new Vector3f())).mul((float) delta[index]);
                predicted.add(column);
            }
            double length = predicted.length();
            if (length > settings.maxTranslationStep()) {
                factor = Math.min(factor, settings.maxTranslationStep() / length);
            }
        }
        return factor;
    }

    private static boolean componentActive(IkTaskMask mask, IkTaskWeights weights, int component,
            boolean position) {
        if (position) {
            if (weights.position() <= 0f) {
                return false;
            }
            return component == 0 ? mask.px() : component == 1 ? mask.py() : mask.pz();
        }
        if (weights.orientation() <= 0f) {
            return false;
        }
        return component == 0 ? mask.rx() : component == 1 ? mask.ry() : mask.rz();
    }

    private static float component(Vector3f vector, int component) {
        return component == 0 ? vector.x : component == 1 ? vector.y : vector.z;
    }

    /** Cholesky solve of {@code (J^T J + lambda^2 I) x = J^T e}; null when not positive definite. */
    private static double[] cholesky(double[][] normal, double[] gradient, int count) {
        double[][] lower = new double[count][count];
        for (int i = 0; i < count; i++) {
            for (int j = 0; j <= i; j++) {
                double sum = normal[i][j];
                for (int k = 0; k < j; k++) {
                    sum -= lower[i][k] * lower[j][k];
                }
                if (i == j) {
                    if (!(sum > SINGULAR_PIVOT) || !Double.isFinite(sum)) {
                        return null;
                    }
                    lower[i][j] = Math.sqrt(sum);
                } else {
                    lower[i][j] = sum / lower[j][j];
                    if (!Double.isFinite(lower[i][j])) {
                        return null;
                    }
                }
            }
        }
        double[] y = new double[count];
        for (int i = 0; i < count; i++) {
            double sum = gradient[i];
            for (int k = 0; k < i; k++) {
                sum -= lower[i][k] * y[k];
            }
            y[i] = sum / lower[i][i];
        }
        double[] x = new double[count];
        for (int i = count - 1; i >= 0; i--) {
            double sum = y[i];
            for (int k = i + 1; k < count; k++) {
                sum -= lower[k][i] * x[k];
            }
            x[i] = sum / lower[i][i];
        }
        for (double value : x) {
            if (!Double.isFinite(value)) {
                return null;
            }
        }
        return x;
    }

    // ------------------------------------------------------------------
    // Commit / helpers
    // ------------------------------------------------------------------

    private void write(IkPoseWriter candidate, DlsChainKinematics kinematics, float[] angles) {
        for (int index = 0; index < kinematics.jointCount(); index++) {
            Bone bone = chain.links().get(index);
            candidate.setCorrection(bone,
                    kinematics.model(index).correction(kinematics.baseLocal(index), angles, kinematics.dofOffset(index)));
        }
        candidate.refreshFrom(chain.root());
    }

    private static double actualDisplacement(DlsChainKinematics.Sample from, DlsChainKinematics.Sample to) {
        return from.framePosition(new Vector3f()).distance(to.framePosition(new Vector3f()));
    }

    private static double maxAbs(double[] values) {
        double largest = 0d;
        for (double value : values) {
            if (!Double.isFinite(value)) {
                return Double.POSITIVE_INFINITY;
            }
            largest = Math.max(largest, Math.abs(value));
        }
        return largest;
    }

    private static boolean reserve(int work, int budget) {
        return (long) work + 1L <= budget;
    }

    private static boolean finite(DlsChainKinematics.Sample sample) {
        if (!sample.framePosition(new Vector3f()).isFinite() || !sample.frameRotation().isFinite()) {
            return false;
        }
        for (int index = 0; index < sample.pivotCount(); index++) {
            if (!sample.pivot(index).isFinite() || !sample.axis(index).isFinite()) {
                return false;
            }
        }
        return true;
    }

    private IkSolveAttempt failure(IkSolveStatus status, IkDiagnostic.Code code, String message) {
        return new IkSolveAttempt(status, 0, 0, List.of(
                new IkDiagnostic(IkDiagnostic.Severity.ERROR, code, "$.chains[" + chain.id() + "]", message)));
    }

    @Override
    public void close() {
        closed = true;
    }

    private record Residual(boolean positionActive, double position, boolean orientationActive,
            double orientation) {

        boolean satisfied(SolverSettings settings) {
            if (positionActive && !(position <= settings.positionTolerance())) {
                return false;
            }
            return !orientationActive || orientation <= settings.orientationTolerance();
        }

        double weighted(IkTaskWeights weights, float characteristicLength) {
            double sum = 0d;
            if (positionActive) {
                sum += (double) weights.position() * position * position;
            }
            if (orientationActive) {
                double scaled = (double) characteristicLength * orientation;
                sum += (double) weights.orientation() * scaled * scaled;
            }
            return sum;
        }
    }
}
