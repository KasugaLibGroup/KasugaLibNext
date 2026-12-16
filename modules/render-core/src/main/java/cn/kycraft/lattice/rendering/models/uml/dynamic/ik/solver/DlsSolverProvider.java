package cn.kycraft.lattice.rendering.models.uml.dynamic.ik.solver;

import java.util.EnumSet;
import java.util.Set;

import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.ChainDefinition;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.JointDefinition;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.JointReference;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.ResolvedJointDof.DofKind;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.binding.BoundIkChain;

/**
 * {@code lattice:dls} 单链耦合位姿 provider。
 *
 * <p>支持一条串行 BIND-reference REVOLUTE/SPHERICAL/PRISMATIC/MIXED 链：无 terminal、无 diamond、无 ROTOR。
 * 它真实执行 position 与 orientation 的耦合 Jacobian 求解，因此同时声明 POSITION 与
 * COUPLED_POSE；一个完整或部分位置 mask、非零 effectorOffset、非 identity joint frame 都在
 * restore 的 FK/Jacobian 中处理，所以声明 PARTIAL_POSITION_MASK、EFFECTOR_OFFSET 与 JOINT_FRAME。
 * INPUT-reference FREE_ROTATION、LEGACY 家族与 TERMINAL_JOINT 等组合在 bind 阶段由能力检查拒绝。</p>
 *
 * <p>支持的 {@code seedStrategy}：</p>
 * <ul>
 *   <li>{@code current}（推荐）：从当前输入姿态（runtime 已提交的 correction）提取每个旋转与平移变量，
 *       投影进硬限位；</li>
 *   <li>{@code bind}：所有 q=0 并投影进硬限位；</li>
 *   <li>{@code previous}：兼容名称，与 {@code current} 同义。它不读私有失败尝试缓存；上次尝试若未
 *       被 runtime 提交，就不能成为下一帧 seed。</li>
 * </ul>
 *
 * <p>DLS 是单链算法：带 diamond 组的资产不接受它。</p>
 */
public final class DlsSolverProvider implements IkSolverProvider {

    /** 单位：无。稳定算法 ID。 */
    public static final String ID = "lattice:dls";

    /** 单位：无。当前候选姿态 seed，推荐默认。 */
    public static final String SEED_CURRENT = "current";
    /** 单位：无。绑定零位 seed。 */
    public static final String SEED_BIND = "bind";
    /** 单位：无。与 {@code current} 同义的兼容名称，始终从当前输入姿态取 seed。 */
    public static final String SEED_PREVIOUS = "previous";

    /** 单位：无。公开支持的 seed 字符串；bind/build-time 对其它值明确拒绝。 */
    public static final Set<String> SEED_STRATEGIES = Set.of(
            SEED_CURRENT, SEED_BIND, SEED_PREVIOUS);

    /** 单位：个。单链活动旋转与平移变量总数上限，用于给线性系统一个明确上界。 */
    public static final int MAX_DOF = 32;
    /** Source-compatible alias for callers of the original hinge-only provider. */
    @Deprecated
    public static final int MAX_HINGES = MAX_DOF;
    public static final int MAX_JOINTS = 32;

    static final Set<IkCapability> CAPABILITIES = Set.copyOf(EnumSet.of(
            IkCapability.POSITION,
            IkCapability.COUPLED_POSE,
            IkCapability.HINGE,
            IkCapability.SPHERICAL,
            IkCapability.FREE_ROTATION,
            IkCapability.PER_AXIS_DOF,
            IkCapability.TRANSLATION,
            IkCapability.PRISMATIC,
            IkCapability.BIND_REFERENCE,
            IkCapability.JOINT_FRAME,
            IkCapability.PARTIAL_POSITION_MASK,
            IkCapability.EFFECTOR_OFFSET));

    /** 单位：无。seed 字符串是否是本 provider 支持的策略。 */
    public static boolean supportsSeed(String strategy) {
        return strategy != null && SEED_STRATEGIES.contains(strategy);
    }

    /**
     * 单位：无。链形状与设置是否落在本 provider 的支持范围。返回 null 表示通过；否则返回面向
     * 诊断的说明，绑定和创建阶段共用同一判定。
     */
    public static String validate(ChainDefinition chain) {
        if (chain == null) {
            return "chain definition must not be null";
        }
        if (chain.terminalJoint() != null) {
            return "lattice:dls does not support a terminal joint";
        }
        int dofs = 0;
        for (JointDefinition link : chain.links()) {
            var resolved = link.resolveDof();
            if (resolved.translationAxes().stream().anyMatch(axis -> axis.state()
                    == cn.kycraft.lattice.rendering.models.uml.dynamic.ik.DofState.FREE)) {
                return "lattice:dls FREE translation is unsupported until finite reachability bounds are defined, role '"
                        + link.role() + "'";
            }
            if (resolved.kind() != DofKind.REVOLUTE && resolved.kind() != DofKind.SPHERICAL
                    && resolved.kind() != DofKind.PRISMATIC && resolved.kind() != DofKind.MIXED) {
                return "lattice:dls only drives REVOLUTE/SPHERICAL/PRISMATIC/MIXED links, found " + resolved.kind()
                        + " on role '" + link.role() + "'";
            }
            if (link.reference() != JointReference.BIND) {
                return "lattice:dls requires BIND reference joints, role '" + link.role()
                        + "' uses " + link.reference();
            }
            dofs += resolved.activeCount();
        }
        if (dofs > MAX_DOF) {
            return "lattice:dls supports at most " + MAX_DOF + " compiled DOF, chain has " + dofs;
        }
        if (chain.links().size() > MAX_JOINTS) {
            return "lattice:dls supports at most " + MAX_JOINTS + " joints, chain has " + chain.links().size();
        }
        if (!supportsSeed(chain.solver().seedStrategy())) {
            return "lattice:dls does not support seed strategy '" + chain.solver().seedStrategy()
                    + "'; use one of " + SEED_STRATEGIES;
        }
        int scales = chain.solver().variableScales().length;
        if (scales != dofs) {
            return "lattice:dls variableScales count " + scales + " must equal the "
                    + dofs + " compiled DOF count";
        }
        return null;
    }

    @Override
    public String id() {
        return ID;
    }

    @Override
    public Set<IkCapability> capabilities() {
        return CAPABILITIES;
    }

    @Override
    public IkSolver create(BoundIkChain chain) {
        String violation = validate(chain.definition());
        if (violation != null) {
            throw new IllegalArgumentException(violation);
        }
        return new DlsSolver(chain);
    }
}
