package cn.kycraft.lattice.rendering.models.uml.dynamic.ik.solver;

/**
 * 单条链的求解器实例。solve 只读取 {@link IkPoseAccess} 的候选 scratch，并把候选 correction 写入
 * {@link IkPoseWriter}；它不直接提交宿主姿态，也不拥有最终 IkSolveResult。
 */
public interface IkSolver extends AutoCloseable {

    /**
     * 单位：block/radian。返回后端尝试状态与预算计数；候选写入由 runtime 校验后决定是否提交。
     */
    IkSolveAttempt solve(IkSolveRequest request, IkPoseAccess pose, IkPoseWriter candidate);

    /** 关闭本实例独占的资源；必须幂等，且不得影响其它 runtime/链。 */
    @Override
    void close();
}
