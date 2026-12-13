package lib.kasuga.rendering.models.uml.dynamic.ik;

/**
 * 每算法分支的完整配置；字段构造后不变、可跨模型共享、不含 Bone，绑定后不得回改；
 * parser 已把输入单位转成 block/radian。已知算法分支的字段组合必须完整，不得创建部分配置。
 */
public record SolverSettings(
        /** 单位：无。provider ID，例如 kasuga:caliko；是否注册由 binder 检查。 */
        String algorithm,
        /** 单位：block。位置容差有限且大于零。 */
        float positionTolerance,
        /** 单位：radian。朝向容差有限且大于零。 */
        float orientationTolerance,
        /** 单位：radian。旋转步长有限且非负。 */
        float maxRotationStep,
        /** 单位：work unit。必须为正且不因 runtime 剩余预算变化。 */
        int totalStepBudget,
        /** 单位：次。Caliko 外循环；DLS 分支为 0。 */
        int outerPasses,
        /** 单位：次。Caliko FABRIK 次数；DLS 分支为 0。 */
        int fabrikIterations,
        /** 单位：次。DLS 次数；Caliko 分支为 0。 */
        int iterations,
        /** 单位：无量纲算法阻尼。仅 DLS 使用有限正值。 */
        float damping,
        /** 单位：block。DLS 平移步长有限正值，其他分支为 0。 */
        float maxTranslationStep,
        /** 单位：block。DLS 特征长度有限正值，其他分支为 0。 */
        float characteristicLength,
        /** 单位：无量纲。DLS 每个变量的正尺度；构造与访问均复制，其他分支为空。 */
        float[] variableScales,
        /** 单位：无。DLS seed 策略；不存 runtime 历史解，其他分支为空串。 */
        String seedStrategy) {

    public SolverSettings {
        algorithm = IkValidation.requireIdentifier(algorithm, "solver.algorithm");
        variableScales = variableScales == null ? new float[0] : variableScales.clone();
        seedStrategy = seedStrategy == null ? "" : seedStrategy;
        /** 单位：block/radian。公共容差有限正值，旋转步长有限非负。 */
        if (!Float.isFinite(positionTolerance) || positionTolerance <= 0f
                || !Float.isFinite(orientationTolerance) || orientationTolerance <= 0f
                || !Float.isFinite(maxRotationStep) || maxRotationStep < 0f) {
            throw new IllegalArgumentException("solver tolerances and maxRotationStep are invalid");
        }
        /** 单位：work unit。预算必须为正，不能用零表示无界。 */
        if (totalStepBudget <= 0) {
            throw new IllegalArgumentException("solver totalStepBudget must be positive");
        }
        /** 单位：次。迭代次数不得为负。 */
        if (outerPasses < 0 || fabrikIterations < 0 || iterations < 0) {
            throw new IllegalArgumentException("solver iteration counts must be non-negative");
        }
        /** 单位：算法参数。DLS 数值有限非负，变量尺度有限正值。 */
        if (!Float.isFinite(damping) || !Float.isFinite(maxTranslationStep) || !Float.isFinite(characteristicLength)
                || damping < 0f || maxTranslationStep < 0f || characteristicLength < 0f
                || !IkValidation.allPositiveFinite(variableScales)) {
            throw new IllegalArgumentException("solver DLS settings are invalid");
        }
        /** 单位：无。已知 Caliko 分支需要两级预算，禁止混入 DLS 字段。 */
        if (algorithm.equals("kasuga:caliko") || algorithm.equals("kasuga:caliko_terminal")) {
            if (outerPasses <= 0 || fabrikIterations <= 0 || iterations != 0 || damping != 0f
                    || maxTranslationStep != 0f || characteristicLength != 0f
                    || variableScales.length != 0 || !seedStrategy.isEmpty()) {
                throw new IllegalArgumentException("Caliko settings require outerPasses/fabrikIterations only");
            }
        }
        /** 单位：block/radian。已知 DLS 分支需要完整参数，不得混入 Caliko 两级迭代。 */
        if (algorithm.equals("kasuga:dls") && (iterations <= 0 || damping <= 0f || maxTranslationStep <= 0f
                || characteristicLength <= 0f || variableScales.length == 0 || seedStrategy.isBlank()
                || outerPasses != 0 || fabrikIterations != 0)) {
            throw new IllegalArgumentException("DLS settings are incomplete or contain Caliko fields");
        }
    }

    @Override
    public float[] variableScales() {
        return variableScales.clone();
    }

    /**
     * 单位：block/radian。新格式 Caliko 默认：0.000625 block、0.1°、45°、预算 256、8×16。
     */
    public static SolverSettings calikoDefaults() {
        return new SolverSettings("kasuga:caliko", 0.000625f, (float) Math.toRadians(0.1),
                (float) Math.toRadians(45), 256, 8, 16, 0, 0f, 0f, 0f, new float[0], "");
    }
}
