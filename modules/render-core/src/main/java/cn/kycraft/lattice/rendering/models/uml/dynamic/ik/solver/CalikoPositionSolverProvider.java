package cn.kycraft.lattice.rendering.models.uml.dynamic.ik.solver;

import java.util.EnumSet;
import java.util.Set;

import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.binding.BoundIkChain;

/**
 * 默认的 {@code lattice:caliko} 位置 provider。基于 vendored Caliko 1.3.8 的 FabrikChain3D 做单链
 * 位置求解，再把解出的段方向逆映射到局部旋转 correction。它只支持完整 xyz 位置任务、
 * FREE_ROTATION/LEGACY_EULER 与 legacy profile 的 Hinge/Rotor INPUT link、legacy direction 位置目标，
 * identity joint frame/effector offset、无 terminal；
 * 其它字段在 binding 阶段因缺少能力而拒绝。
 */
public final class CalikoPositionSolverProvider implements IkSolverProvider {

    /** 单位：无。默认 provider 的稳定算法 ID。 */
    public static final String ID = "lattice:caliko";

    static final Set<IkCapability> CAPABILITIES = Set.copyOf(EnumSet.of(
            IkCapability.POSITION,
            IkCapability.FREE_ROTATION,
            IkCapability.LEGACY_EULER, IkCapability.LEGACY_HINGE, IkCapability.LEGACY_ROTOR,
            IkCapability.LEGACY_DIRECTION));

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
        return new CalikoPositionSolver(chain);
    }
}
