package cn.kycraft.lattice.rendering.models.uml.dynamic.ik;

import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.ResolvedJointDof.DofKind;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.compat.IkCompatibilityProfile;

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.Set;

import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.binding.BoundIkChain;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.binding.BoundIkRig;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.codec.IkDiagnostic;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.solver.HingeJointModel;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.solver.IkCapability;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.solver.IkCapabilityRequirements;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.solver.IkPoseAccess;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.solver.IkPoseWriter;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.solver.IkSolveAttempt;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.solver.IkSolveRequest;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.solver.IkSolver;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.solver.IkSolverProvider;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.solver.IkSolverRegistry;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.solver.SphericalJointModel;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.solver.JointDofModel;
import cn.kycraft.lattice.rendering.models.uml.math.Transform;
import cn.kycraft.lattice.rendering.models.uml.structure.skeleton.Bone;
import cn.kycraft.lattice.rendering.models.uml.structure.skeleton.Skeleton;

/**
 * 独立于 SkeletonInstance 的纯 JVM 位置 IK runtime。每个实例独占 solver 与所有输入/历史状态，
 * 每次 {@link #evaluate} 是一批显式评估：冻结目标/enable、在候选 scratch 上求解、校验写入，
 * 只通过调用方提供的 writer 提交合法 correction。
 *
 * <p>输入优先级固定为 frame-chain → frame-target → persistent-chain → persistent-target →
 * 定义 source/fallback。target ID 使用原始 ID，chain ID 使用绑定后的有效 ID。frame 输入保留到
 * 显式 {@link #clearFrameTargets()}，runtime 不启动隐藏计时器。</p>
 *
 * <p>本切片实现 KEEP_LAST_VALID：只有实际通过容差并提交的候选成为历史解；未收敛/无效/异常时
 * 复用上次已提交且在当前 base/限位下仍合法的 correction，否则使用 base 投影。{@link #snapshot()}
 * 与 {@link #restore} 保存/恢复 persistent 输入、enable 与最近已提交 correction。legacy profile
 * 保留有限部分解与原 Euler/Caliko 投影；legacy diamond 在同一批内按中点目标交替解两支。</p>
 */
public final class IkRuntime implements AutoCloseable {

    private final BoundIkRig rig;
    private final Map<String, ChainState> chainStates;
    private final Map<String, Boolean> enabled = new LinkedHashMap<>();
    private final Map<String, IkTargetInput> persistentTargets = new LinkedHashMap<>();
    private final Map<String, IkTargetInput> persistentChainOverrides = new LinkedHashMap<>();
    private final Map<String, IkTargetInput> frameTargets = new LinkedHashMap<>();
    private final Map<String, IkTargetInput> frameChainOverrides = new LinkedHashMap<>();
    private final Map<Bone, Transform> committedCorrections = new IdentityHashMap<>();
    /**
     * Restore 带来的历史候选。它们在当前 base/bind/frame 上完成投影并通过输出后才进入已提交
     * correction 记录；未评估、早退或输出失败时直接丢弃，绝不作为已提交历史暴露。
     */
    private final Map<Bone, Transform> stagedCorrections = new IdentityHashMap<>();
    private final Map<Bone, Float> committedHingeAngles = new IdentityHashMap<>();
    private final Map<Bone, Vector3f> committedSphericalAngles = new IdentityHashMap<>();
    private final Map<Bone, float[]> committedJointVariables = new IdentityHashMap<>();
    private Map<String, IkSolveResult> lastResults = Map.of();
    private boolean closed;

    private IkRuntime(BoundIkRig rig, Map<String, ChainState> chainStates) {
        this.rig = rig;
        this.chainStates = Collections.unmodifiableMap(chainStates);
        for (BoundIkChain chain : rig.chains()) {
            enabled.put(chain.id(), Boolean.TRUE);
        }
    }

    /**
     * 单位：无。为已绑定 rig 创建 runtime。每个链通过 registry 中对应 algorithm 的 provider 创建
     * 独占 solver；任一创建失败会关闭此前已创建的 solver 并抛出带原因的异常。只实现 legacy
     * diamond 策略；新 profile 的组求解继续明确拒绝。
     */
    public static IkRuntime create(BoundIkRig rig, IkSolverRegistry solvers) {
        Objects.requireNonNull(rig, "rig");
        Objects.requireNonNull(solvers, "solvers");
        if (rig.definition().diamonds().stream().anyMatch(d -> rig.chains().stream()
                .filter(c -> c.definition().id().equals(d.firstChainId()) || c.definition().id().equals(d.secondChainId()))
                .anyMatch(c -> !IkCompatibilityProfile.isLegacy(c.definition())))) {
            throw new UnsupportedOperationException(
                    "only legacy diamond group solving is implemented in this runtime");
        }
        Map<String, ChainState> states = new LinkedHashMap<>();
        List<IkSolver> created = new ArrayList<>();
        try {
            for (BoundIkChain chain : rig.chains()) {
                if (chain.definition().failurePolicy() != FailurePolicy.KEEP_LAST_VALID
                        && !IkCompatibilityProfile.isLegacy(chain.definition())) {
                    throw new UnsupportedOperationException("failure policy "
                            + chain.definition().failurePolicy() + " is not implemented");
                }
                if (chain.definition().posePolicy() != PosePolicy.COMPOSE
                        && !(IkCompatibilityProfile.isLegacy(chain.definition())
                        && chain.definition().posePolicy() == PosePolicy.LEGACY_REPLACE_LOCAL)) {
                    throw new UnsupportedOperationException("pose policy "
                            + chain.definition().posePolicy() + " is not implemented");
                }
                for (JointDefinition link : chain.definition().links()) {
                    if (IkCompatibilityProfile.isLegacy(chain.definition()) && link.reference() == JointReference.INPUT
                            && (link.type() == JointType.LEGACY_HINGE || link.type() == JointType.LEGACY_ROTOR)) continue;
                    if (link.dof() != null) {
                        if (hasFreeTranslation(link)) {
                            throw new UnsupportedOperationException("FREE translation is unsupported until finite reachability bounds are defined");
                        }
                        if (!isDrivenJoint(link)) {
                            throw new UnsupportedOperationException("joint type " + link.resolveDof().kind()
                                    + " is not validated by the core runtime yet");
                        }
                    }
                    if (isDrivenJoint(link)) {
                        if (link.reference() != JointReference.BIND) {
                            throw new UnsupportedOperationException(
                                    "HINGE requires a BIND reference; INPUT is not supported");
                        }
                        continue;
                    }
                    if (link.type() != JointType.FREE_ROTATION && link.type() != JointType.LEGACY_EULER) {
                        throw new UnsupportedOperationException("joint type " + link.type()
                                + " is not validated by the core runtime yet");
                    }
                }
                JointDefinition terminal = chain.definition().terminalJoint();
                if (terminal != null && terminal.dof() != null) {
                    throw new UnsupportedOperationException("explicit terminal DOF is not supported");
                }
                if (terminal != null && terminal.type() != JointType.FREE_ROTATION) {
                    throw new UnsupportedOperationException("terminal joint type " + terminal.type()
                            + " is not validated by the core runtime yet");
                }
                String algorithm = chain.definition().solver().algorithm();
                IkSolverProvider provider = solvers.find(algorithm).orElseThrow(() ->
                        new IllegalArgumentException("no solver provider registered for algorithm '" + algorithm + "'"));
                Set<IkCapability> capabilities = solvers.capabilitiesOf(algorithm).orElseThrow(() ->
                        new IllegalArgumentException("no capability snapshot for algorithm '" + algorithm + "'"));
                IkSolver solver = provider.create(chain);
                if (solver == null) {
                    throw new IllegalStateException("provider '" + algorithm + "' returned a null solver");
                }
                created.add(solver);
                states.put(chain.id(), new ChainState(chain, solver, capabilities));
            }
        } catch (RuntimeException | Error failure) {
            for (IkSolver solver : created) {
                try {
                    solver.close();
                } catch (RuntimeException suppressed) {
                    failure.addSuppressed(suppressed);
                }
            }
            throw failure;
        }
        return new IkRuntime(rig, states);
    }

    // ------------------------------------------------------------------
    // Inputs
    // ------------------------------------------------------------------

    /**
     * 设置持久目标。引用同一个目标的链都必须支持请求的分量。
     *
     * @param targetId 定义中的原始目标 ID
     * @param input 可用于该目标的求解空间输入
     * @return 若接受并替换旧值则为 true；目标未知或链能力不足则为 false
     * @throws IllegalStateException 若 runtime 已关闭
     * @throws IllegalArgumentException 若 ID 已识别，但输入为空或无启用的正权重分量
     */
    public boolean setTarget(String targetId, IkTargetInput input) {
        requireOpen();
        if (targetId == null || declaredTarget(targetId) == null) {
            return false;
        }
        if (!supportedByReferencingChains(targetId, input)) {
            return false;
        }
        persistentTargets.put(targetId, input);
        return true;
    }

    /**
     * 设置单条链的持久覆盖，不改变共享目标。
     *
     * @param chainId 绑定后的有效链 ID
     * @param input 该链的求解空间输入
     * @return 若接受并替换旧值则为 true；链未知或能力不足则为 false
     * @throws IllegalStateException 若 runtime 已关闭
     * @throws IllegalArgumentException 若 ID 已识别，但输入为空或无启用的正权重分量
     */
    public boolean setChainTarget(String chainId, IkTargetInput input) {
        requireOpen();
        ChainState state = state(chainId);
        if (state == null || !supported(state, input)) {
            return false;
        }
        persistentChainOverrides.put(chainId, input);
        return true;
    }

    /**
     * 设置一批评估可见的共享目标覆盖。不会随着评估自动清除，须调用 {@link #clearFrameTargets()}。
     *
     * @param targetId 定义中的原始目标 ID
     * @param input 可用于目标的求解空间输入
     * @return 接受时为 true；目标未知或引用链能力不足则为 false
     * @throws IllegalStateException 若 runtime 已关闭
     * @throws IllegalArgumentException 若 ID 已识别，但输入为空或无启用的正权重分量
     */
    public boolean setFrameTarget(String targetId, IkTargetInput input) {
        requireOpen();
        if (targetId == null || declaredTarget(targetId) == null) {
            return false;
        }
        if (!supportedByReferencingChains(targetId, input)) {
            return false;
        }
        frameTargets.put(targetId, input);
        return true;
    }

    /**
     * 设置优先级最高的单链覆盖。不会随着评估自动清除，须调用 {@link #clearFrameTargets()}。
     *
     * @param chainId 绑定后的有效链 ID
     * @param input 该链的求解空间输入
     * @return 接受时为 true；链未知或能力不足则为 false
     * @throws IllegalStateException 若 runtime 已关闭
     * @throws IllegalArgumentException 若 ID 已识别，但输入为空或无启用的正权重分量
     */
    public boolean setFrameChainTarget(String chainId, IkTargetInput input) {
        requireOpen();
        ChainState state = state(chainId);
        if (state == null || !supported(state, input)) {
            return false;
        }
        frameChainOverrides.put(chainId, input);
        return true;
    }

    /** 单位：无。移除 persistent target 输入；不存在时 false。 */
    public boolean clearTarget(String targetId) {
        requireOpen();
        return targetId != null && persistentTargets.remove(targetId) != null;
    }

    /** 单位：无。移除 persistent 单链 override；不存在时 false。 */
    public boolean clearChainTarget(String chainId) {
        requireOpen();
        return chainId != null && persistentChainOverrides.remove(chainId) != null;
    }

    /** 单位：无。清空全部 frame target/chain 输入。 */
    public void clearFrameTargets() {
        requireOpen();
        frameTargets.clear();
        frameChainOverrides.clear();
    }

    /** 单位：无。切换链 enable；未知 chain ID 返回 false。禁用链在 evaluate 时清回 base。 */
    public boolean setChainEnabled(String chainId, boolean value) {
        requireOpen();
        if (state(chainId) == null) {
            return false;
        }
        enabled.put(chainId, value);
        return true;
    }

    /** 单位：无。最近一次 evaluate 的不可变结果；未评估时为空 map。 */
    public Map<String, IkSolveResult> results() {
        return lastResults;
    }

    // ------------------------------------------------------------------
    // Snapshot / restore
    // ------------------------------------------------------------------

    /**
     * 单位：无。复制当前 persistent target、链级 override、全链 enable 与最近一次已提交的
     * per-role correction。frame 输入、求解 scratch、provider 实例与 Bone 不进入快照；
     * correction map 在尚无已提交解时为空，而 chainEnabled 始终覆盖该 rig 的全部链。
     *
     * <p>关闭后的 runtime 明确拒绝快照，与其它实例入口一致。</p>
     */
    public IkRuntimeSnapshot snapshot() {
        requireOpen();
        Map<String, Boolean> enables = new LinkedHashMap<>();
        for (BoundIkChain chain : rig.chains()) {
            enables.put(chain.id(), enabled.getOrDefault(chain.id(), Boolean.TRUE));
        }
        Map<String, IkPose> corrections = new LinkedHashMap<>();
        for (ChainState state : chainStates.values()) {
            for (Map.Entry<Bone, JointDefinition> entry : state.joints.entrySet()) {
                if (!IkCorrectionValidation.acceptsCorrection(entry.getValue())) {
                    continue;
                }
                Transform correction = committedCorrections.get(entry.getKey());
                if (correction != null) {
                    corrections.put(entry.getValue().role(), toPose(correction));
                }
            }
        }
        return new IkRuntimeSnapshot(IkRuntimeSnapshot.FORMAT_VERSION,
                persistentTargets, persistentChainOverrides, enables, corrections);
    }

    /**
     * 单位：无。单参数便捷入口：restore 必须把 re-evaluate 的 correction 写回宿主，因此要求
     * currentBasePose 同时实现 {@link IkPoseWriter}；只读输入请用三参数重载。所有 snapshot
     * 校验都在任何状态修改之前完成。
     */
    public IkEvaluationResult restore(IkRuntimeSnapshot snapshot, IkPoseAccess currentBasePose) {
        requireOpen();
        if (snapshot == null) {
            throw new IllegalArgumentException("snapshot must not be null");
        }
        if (currentBasePose == null) {
            throw new IllegalArgumentException("currentBasePose must not be null");
        }
        if (!(currentBasePose instanceof IkPoseWriter writer)) {
            throw new IllegalArgumentException(
                    "restore requires a current pose that also implements IkPoseWriter; "
                            + "use restore(snapshot, pose, output) for a read-only input pose");
        }
        return restore(snapshot, currentBasePose, writer);
    }

    /**
     * 单位：无。先原子校验 snapshot：版本、persistent target 是否属于本 rig 的原始 target ID、
     * override/enable 是否使用本 rig 的有效 chain ID、chainEnabled 是否恰好覆盖全部链、role
     * correction 是否属于本 rig 拥有的驱动 role，以及 mask/weights 是否被对应 provider 能力
     * 快照支持。任何失败都抛 {@link IllegalArgumentException} 且不改 runtime、结果或宿主姿态。
     *
     * <p>校验成功后原子恢复 persistent 输入与 enable、清空 frame 输入，并把快照 correction 放入
     * 待验证候选区，然后必然调用一次 {@link #evaluate(IkPoseAccess, IkPoseWriter)}。候选不会直接
     * 成为已提交历史：evaluate 在当前 baseLocal/bind/frame 与硬限位上重新投影并重测残差；早退、
     * 无法投影或输出失败都会丢弃候选，只有成功输出的实际投影才刷新 snapshot 中的 per-role
     * correction。restore 返回这次 evaluate 的结果；即使结果为失败，已通过校验的目标意图仍然保留。</p>
     */
    public IkEvaluationResult restore(IkRuntimeSnapshot snapshot, IkPoseAccess currentBasePose,
            IkPoseWriter output) {
        requireOpen();
        if (snapshot == null) {
            throw new IllegalArgumentException("snapshot must not be null");
        }
        if (currentBasePose == null) {
            throw new IllegalArgumentException("currentBasePose must not be null");
        }
        if (output == null) {
            throw new IllegalArgumentException("output must not be null");
        }
        Map<String, Bone> roleBones = validateSnapshot(snapshot);

        persistentTargets.clear();
        persistentTargets.putAll(snapshot.persistentTargets());
        persistentChainOverrides.clear();
        persistentChainOverrides.putAll(snapshot.persistentChainOverrides());
        enabled.clear();
        enabled.putAll(snapshot.chainEnabled());
        frameTargets.clear();
        frameChainOverrides.clear();
        committedCorrections.clear();
        committedHingeAngles.clear();
        committedSphericalAngles.clear();
        committedJointVariables.clear();
        stagedCorrections.clear();
        for (Map.Entry<String, IkPose> entry : snapshot.lastCommittedCorrections().entrySet()) {
            stagedCorrections.put(roleBones.get(entry.getKey()), poseMatrix(entry.getValue()));
        }
        return evaluate(currentBasePose, output);
    }

    private Map<String, Bone> validateSnapshot(IkRuntimeSnapshot snapshot) {
        if (snapshot.formatVersion() != IkRuntimeSnapshot.FORMAT_VERSION) {
            throw new IllegalArgumentException(
                    "unsupported snapshot formatVersion: " + snapshot.formatVersion());
        }
        if (!snapshot.chainEnabled().keySet().equals(chainStates.keySet())) {
            throw new IllegalArgumentException("snapshot chainEnabled keys must exactly match this rig's chains "
                    + chainStates.keySet() + " but were " + snapshot.chainEnabled().keySet());
        }
        for (Map.Entry<String, IkTargetInput> entry : snapshot.persistentTargets().entrySet()) {
            String targetId = entry.getKey();
            if (declaredTarget(targetId) == null) {
                throw new IllegalArgumentException(
                        "snapshot references unknown target id '" + targetId + "'");
            }
            if (!supportedByReferencingChains(targetId, entry.getValue())) {
                throw new IllegalArgumentException("snapshot target '" + targetId
                        + "' is not supported by the bound providers' capabilities");
            }
        }
        for (Map.Entry<String, IkTargetInput> entry : snapshot.persistentChainOverrides().entrySet()) {
            String chainId = entry.getKey();
            ChainState state = state(chainId);
            if (state == null) {
                throw new IllegalArgumentException(
                        "snapshot references unknown chain id '" + chainId + "'");
            }
            if (!supported(state, entry.getValue())) {
                throw new IllegalArgumentException("snapshot chain override '" + chainId
                        + "' is not supported by the bound provider's capabilities");
            }
        }
        Map<String, Bone> roleBones = new LinkedHashMap<>();
        for (ChainState state : chainStates.values()) {
            for (Map.Entry<Bone, JointDefinition> entry : state.joints.entrySet()) {
                if (!IkCorrectionValidation.acceptsCorrection(entry.getValue())) {
                    continue;
                }
                String role = entry.getValue().role();
                Bone existing = roleBones.putIfAbsent(role, entry.getKey());
                if (existing != null && existing != entry.getKey()) {
                    throw new IllegalArgumentException(
                            "snapshot role '" + role + "' is bound to multiple Bones in this rig");
                }
            }
        }
        for (String role : snapshot.lastCommittedCorrections().keySet()) {
            if (!roleBones.containsKey(role)) {
                throw new IllegalArgumentException(
                        "snapshot references unknown driver role '" + role + "'");
            }
        }
        return roleBones;
    }

    // ------------------------------------------------------------------
    // Evaluation
    // ------------------------------------------------------------------

    /**
     * 单参数便捷入口。设计中的 {@link IkPoseAccess} 是只读的，因此“读输入 + 写回输出”必须由同一
     * 宿主对象同时实现 {@link IkPoseWriter}；这里显式检查，不做隐式反射或向只读 destination 强写。
     */
    public IkEvaluationResult evaluate(IkPoseAccess pose) {
        if (!(pose instanceof IkPoseWriter writer)) {
            throw new IllegalArgumentException(
                    "the single-argument evaluate requires a host pose that also implements IkPoseWriter; "
                            + "use evaluate(IkPoseAccess, IkPoseWriter) for a read-only input pose");
        }
        return evaluate(pose, writer);
    }

    /**
     * 从只读输入冻结本批姿势和目标，并仅通过 writer 提交校验后的 correction。
     *
     * @param pose 当前基础姿势的只读访问器
     * @param output 本批校验后 correction 的写入端，不要求与 pose 是同一对象
     * @return 本批求解结果及诊断，包括输入无效或无法写回的情况
     * @throws IllegalStateException 若 runtime 已关闭
     * @throws NullPointerException 若 pose 或 output 为 null
     */
    public IkEvaluationResult evaluate(IkPoseAccess pose, IkPoseWriter output) {
        requireOpen();
        Objects.requireNonNull(pose, "pose");
        Objects.requireNonNull(output, "output");

        Freeze freeze;
        IkPoseScratch working;
        try {
            freeze = freeze(pose);
            working = new IkPoseScratch(rig.skeleton(), pose);
        } catch (RuntimeException exception) {
            return invalidEvaluation(exception);
        }
        if (!freeze.isFinite() || !working.isFinite()) {
            return invalidEvaluation(new IllegalArgumentException("input pose contains non-finite transforms"));
        }

        Map<String, IkSolveResult> results = new LinkedHashMap<>();
        List<BoundIkChain> chains = rig.chains();
        Set<String> grouped = new LinkedHashSet<>();
        for (DiamondDefinition d : rig.definition().diamonds()) {
            grouped.add(d.firstChainId()); grouped.add(d.secondChainId());
        }
        for (int index = 0; index < chains.size(); index++) {
            BoundIkChain chain = chains.get(index);
            if (grouped.contains(chain.definition().id())) continue;
            ChainState state = chainStates.get(chain.id());
            IkSolveResult result;
            try {
                result = evaluateChain(state, working, pose, output, freeze);
            } catch (RuntimeException exception) {
                result = invalidChain(state, exception);
            }
            results.put(chain.id(), result);
            if (result.poseDisposition() == IkPoseDisposition.OUTPUT_UNCERTAIN) {
                for (int remaining = index + 1; remaining < chains.size(); remaining++) {
                    BoundIkChain skipped = chains.get(remaining);
                    results.put(skipped.id(), new IkSolveResult(OptionalDouble.empty(),
                            OptionalDouble.empty(), 0, 0, IkSolveStatus.BACKEND_ERROR,
                            IkPoseDisposition.OUTPUT_UNCERTAIN,
                            List.of(diagnostic(IkDiagnostic.Code.OUTPUT_WRITE_FAILURE, skipped.id(),
                                    "chain skipped because an earlier chain's output pose is uncertain"))));
                }
                break;
            }
        }
        if (results.values().stream().noneMatch(r -> r.poseDisposition() == IkPoseDisposition.OUTPUT_UNCERTAIN))
            for (DiamondDefinition d : rig.definition().diamonds()) {
                evaluateLegacyDiamond(d,working,pose,output,freeze,results);
                if (results.values().stream().anyMatch(r -> r.poseDisposition() == IkPoseDisposition.OUTPUT_UNCERTAIN)) break;
            }
        if (results.values().stream().anyMatch(r -> r.poseDisposition() == IkPoseDisposition.OUTPUT_UNCERTAIN)) {
            for (BoundIkChain chain : chains) results.putIfAbsent(chain.id(), skippedUncertain(chain.id()));
            for (DiamondDefinition diamond : rig.definition().diamonds())
                results.putIfAbsent(diamond.id(), skippedUncertain(diamond.id()));
        }
        stagedCorrections.clear();
        lastResults = Collections.unmodifiableMap(new LinkedHashMap<>(results));
        return new IkEvaluationResult(results);
    }

    private static IkSolveResult skippedUncertain(String id) {
        return IkSolveResult.noTask(IkSolveStatus.BACKEND_ERROR,IkPoseDisposition.OUTPUT_UNCERTAIN,
                List.of(diagnostic(IkDiagnostic.Code.OUTPUT_WRITE_FAILURE,id,"skipped because an earlier output pose is uncertain")));
    }

    private IkEvaluationResult invalidEvaluation(RuntimeException exception) {
        stagedCorrections.clear();
        Map<String, IkSolveResult> results = new LinkedHashMap<>();
        for (BoundIkChain chain : rig.chains()) {
            results.put(chain.id(), invalidChain(chainStates.get(chain.id()), exception));
        }
        lastResults = Map.copyOf(results);
        return new IkEvaluationResult(results);
    }

    private IkSolveResult invalidChain(ChainState state, RuntimeException exception) {
        return IkSolveResult.noTask(IkSolveStatus.INVALID_INPUT, IkPoseDisposition.UNCHANGED,
                List.of(diagnostic(IkDiagnostic.Code.INVALID_VALUE, state.chain.id(),
                        "invalid evaluation input: " + exception.getClass().getSimpleName()
                                + (exception.getMessage() == null ? "" : ": " + exception.getMessage()))));
    }

    private IkSolveResult evaluateChain(ChainState state, IkPoseScratch working, IkPoseAccess pose,
            IkPoseWriter output, Freeze freeze) {
        try {
            if (IkCompatibilityProfile.isLegacy(state.chain.definition()))
                return evaluateLegacyChain(state,working,pose,output,freeze,null);
            return evaluateChainInternal(state, working, pose, output, freeze);
        } finally {
            discardStagedCorrections(state);
        }
    }

    private IkSolveResult evaluateLegacyChain(ChainState state, IkPoseScratch working, IkPoseAccess pose,
            IkPoseWriter output, Freeze freeze, IkTargetInput groupTarget) {
        if (!freeze.enabled.getOrDefault(state.chain.id(),true))
            return IkSolveResult.noTask(IkSolveStatus.DISABLED,IkPoseDisposition.UNCHANGED,List.of());
        IkTargetInput target = groupTarget == null ? resolve(state.chain,freeze,working).input() : groupTarget;
        if (target == null) return IkSolveResult.noTask(IkSolveStatus.NO_TARGET,IkPoseDisposition.UNCHANGED,List.of());
        IkPoseScratch candidate = new IkPoseScratch(rig.skeleton(),working);
        candidate.beginAttempt();
        IkSolveRequest request = new IkSolveRequest(state.chain,target,state.chain.definition().solver(),
                state.chain.definition().solver().totalStepBudget());
        IkSolveAttempt attempt;
        try {
            attempt = state.solver.solve(request,candidate,candidate);
        } catch (RuntimeException failure) {
            return IkSolveResult.noTask(IkSolveStatus.BACKEND_ERROR,IkPoseDisposition.UNCHANGED,
                    List.of(diagnostic(IkDiagnostic.Code.BACKEND_FAILURE,state.chain.id(),failure.toString())));
        }
        if (attempt == null || attempt.workUnitsReserved() > request.workBudget()
                || !candidate.isFinite() || !candidate.foreignWrites().isEmpty()
                || !state.allBones.containsAll(candidate.writtenBones()))
            return IkSolveResult.noTask(IkSolveStatus.BACKEND_ERROR,IkPoseDisposition.UNCHANGED,
                    List.of(diagnostic(IkDiagnostic.Code.BACKEND_FAILURE,state.chain.id(),"invalid legacy backend candidate")));
        if (attempt.status() == IkSolveStatus.BACKEND_ERROR || attempt.status() == IkSolveStatus.UNSUPPORTED
                || attempt.status() == IkSolveStatus.INVALID_INPUT)
            return IkSolveResult.noTask(attempt.status(),IkPoseDisposition.UNCHANGED,attempt.diagnostics());
        float residual = candidate.readAbsolute(state.chain.effector(),new Transform()).getPosition().distance(target.pose().position());
        IkSolveStatus status = residual <= state.chain.definition().solver().positionTolerance()
                ? IkSolveStatus.SATISFIED : attempt.status() == IkSolveStatus.SATISFIED ? IkSolveStatus.STALLED : attempt.status();
        return commitAndPublish(state,candidate,working,pose,output,new CommitPlan(status,
                candidate.writtenBones().isEmpty() ? IkPoseDisposition.UNCHANGED : IkPoseDisposition.APPLIED_CANDIDATE,
                attempt.diagnostics(),attempt.iterationsUsed(),attempt.workUnitsReserved(),
                OptionalDouble.of(residual),OptionalDouble.empty(),false),target);
    }

    private void evaluateLegacyDiamond(DiamondDefinition diamond, IkPoseScratch working, IkPoseAccess pose,
            IkPoseWriter output, Freeze freeze, Map<String,IkSolveResult> results) {
        ChainState first = chainStates.values().stream().filter(s -> s.chain.definition().id().equals(diamond.firstChainId())).findFirst().orElseThrow();
        ChainState second = chainStates.values().stream().filter(s -> s.chain.definition().id().equals(diamond.secondChainId())).findFirst().orElseThrow();
        if (!freeze.enabled.getOrDefault(first.chain.id(),true) || !freeze.enabled.getOrDefault(second.chain.id(),true)) {
            IkSolveResult disabled = IkSolveResult.noTask(IkSolveStatus.DISABLED,IkPoseDisposition.UNCHANGED,List.of());
            results.put(first.chain.id(),disabled); results.put(second.chain.id(),disabled); results.put(diamond.id(),disabled);
            return;
        }
        IkTargetInput aTarget = resolve(first.chain,freeze,working).input(), bTarget = resolve(second.chain,freeze,working).input();
        if (aTarget == null || bTarget == null) {
            results.put(diamond.id(),IkSolveResult.noTask(IkSolveStatus.NO_TARGET,IkPoseDisposition.UNCHANGED,List.of()));
            return;
        }
        Vector3f goal = aTarget.pose().position().add(bTarget.pose().position()).mul(.5f);
        float residual = Float.POSITIVE_INFINITY;
        int iterations = 0;
        for (; iterations < diamond.iterations(); iterations++) {
            IkTargetInput target = new IkTargetInput(new IkPose(goal,new Quaternionf()),IkTaskMask.forMode(TargetMode.POSITION),IkTaskWeights.forMode(TargetMode.POSITION));
            IkSolveResult firstResult = evaluateLegacyChain(first,working,pose,output,freeze,target);
            results.put(first.chain.id(),firstResult);
            if (firstResult.poseDisposition() == IkPoseDisposition.OUTPUT_UNCERTAIN) return;
            IkSolveResult secondResult = evaluateLegacyChain(second,working,pose,output,freeze,target);
            results.put(second.chain.id(),secondResult);
            if (secondResult.poseDisposition() == IkPoseDisposition.OUTPUT_UNCERTAIN) return;
            Vector3f a = working.readAbsolute(first.chain.effector(),new Transform()).getPosition();
            Vector3f b = working.readAbsolute(second.chain.effector(),new Transform()).getPosition();
            residual = Math.max(a.distance(b),working.readAbsolute(first.chain.root(),new Transform()).getPosition()
                    .distance(working.readAbsolute(second.chain.root(),new Transform()).getPosition()));
            if (residual <= diamond.tolerance()) { iterations++; break; }
            goal.set(a).add(b).mul(.5f);
        }
        results.put(diamond.id(),new IkSolveResult(OptionalDouble.of(residual),OptionalDouble.empty(),iterations,0,
                residual <= diamond.tolerance() ? IkSolveStatus.SATISFIED : IkSolveStatus.STALLED,
                IkPoseDisposition.APPLIED_CANDIDATE,List.of()));
    }

    /** Read-only enable query for constructor-owned host facades. */
    public boolean isChainEnabled(String id) { return enabled.getOrDefault(id,true); }

    private IkSolveResult evaluateChainInternal(ChainState state, IkPoseScratch working, IkPoseAccess pose,
            IkPoseWriter output, Freeze freeze) {
        BoundIkChain chain = state.chain;
        IkPoseScratch candidate;
        try {
            candidate = new IkPoseScratch(rig.skeleton(), working);
        } catch (RuntimeException exception) {
            return invalidChain(state, exception);
        }
        if (!candidate.isFinite()) {
            return invalidChain(state, new IllegalArgumentException("candidate base transforms are non-finite"));
        }

        boolean chainEnabled = freeze.enabled.getOrDefault(chain.id(), Boolean.TRUE);
        if (!chainEnabled) {
            candidate.beginAttempt();
            for (Bone bone : state.allBones) {
                candidate.setCorrection(bone, new Transform());
            }
            return commitAndPublish(state, candidate, working, pose, output, new CommitPlan(
                    IkSolveStatus.DISABLED, IkPoseDisposition.PROJECTED_BASE, List.of(), 0, 0,
                    OptionalDouble.empty(), OptionalDouble.empty(), true), null);
        }

        IkDiagnostic frameViolation = rotationFrameViolation(state, candidate);
        if (frameViolation != null) {
            return IkSolveResult.noTask(IkSolveStatus.INVALID_INPUT, IkPoseDisposition.UNCHANGED,
                    List.of(frameViolation));
        }

        ResolvedTarget resolved;
        try {
            // BONE sources and their parent frames are read from the live working pose so chains
            // committed earlier in this batch are visible to downstream targets immediately.
            resolved = resolve(chain, freeze, working);
        } catch (RuntimeException exception) {
            return invalidChain(state, exception);
        }
        if (resolved.input() == null) {
            keepValidatedStagedHistory(state, candidate);
            return IkSolveResult.noTask(IkSolveStatus.NO_TARGET, IkPoseDisposition.UNCHANGED,
                    List.of(diagnostic(IkDiagnostic.Code.NO_TARGET_SOURCE, chain.id(),
                            "no runtime or definition target source is available")));
        }
        IkTargetInput input = resolved.input();
        if (!hasActiveComponent(input.mask(), input.weights())) {
            return IkSolveResult.noTask(IkSolveStatus.INVALID_INPUT, IkPoseDisposition.UNCHANGED,
                    List.of(diagnostic(IkDiagnostic.Code.INVALID_VALUE, chain.id(),
                            "target input does not activate any positive-weight component")));
        }
        Set<IkCapability> required = IkCapabilityRequirements.forChainInput(chain.definition(),
                input.mask(), input.weights());
        for (IkCapability capability : required) {
            if (!state.capabilities.contains(capability)) {
                return IkSolveResult.noTask(IkSolveStatus.UNSUPPORTED, IkPoseDisposition.UNCHANGED,
                        List.of(diagnostic(IkDiagnostic.Code.UNSUPPORTED_TASK, chain.id(),
                                "chain provider does not declare required capability " + capability)));
            }
        }

        IkSolveRequest request = new IkSolveRequest(chain, input, chain.definition().solver(),
                chain.definition().solver().totalStepBudget());
        candidate.beginAttempt();
        IkSolveAttempt attempt;
        try {
            attempt = state.solver.solve(request, candidate, candidate);
        } catch (RuntimeException exception) {
            attempt = new IkSolveAttempt(IkSolveStatus.BACKEND_ERROR, 0, 0,
                    List.of(diagnostic(IkDiagnostic.Code.BACKEND_FAILURE, chain.id(),
                            "backend threw " + exception.getClass().getSimpleName() + ": "
                                    + String.valueOf(exception.getMessage()))));
        }
        List<IkDiagnostic> diagnostics = new ArrayList<>();
        if (attempt == null) {
            diagnostics.add(diagnostic(IkDiagnostic.Code.BACKEND_FAILURE, chain.id(),
                    "backend returned a null IkSolveAttempt"));
            attempt = new IkSolveAttempt(IkSolveStatus.BACKEND_ERROR, 0, 0, List.of());
        } else if (attempt.workUnitsReserved() > request.workBudget()) {
            diagnostics.add(diagnostic(IkDiagnostic.Code.BACKEND_FAILURE, chain.id(),
                    "backend reserved " + attempt.workUnitsReserved()
                            + " work units, exceeding the request budget " + request.workBudget()));
            attempt = new IkSolveAttempt(IkSolveStatus.BACKEND_ERROR, attempt.iterationsUsed(),
                    attempt.workUnitsReserved(), attempt.diagnostics());
        }
        diagnostics.addAll(attempt.diagnostics());
        if (attempt.status() == IkSolveStatus.UNSUPPORTED) {
            return IkSolveResult.noTask(IkSolveStatus.UNSUPPORTED, IkPoseDisposition.UNCHANGED, diagnostics);
        }
        if (attempt.status() == IkSolveStatus.INVALID_INPUT) {
            return IkSolveResult.noTask(IkSolveStatus.INVALID_INPUT, IkPoseDisposition.UNCHANGED, diagnostics);
        }

        IkDiagnostic violation = validateCandidate(state, candidate);
        boolean candidateValid = violation == null && attempt.status() != IkSolveStatus.BACKEND_ERROR;
        if (violation != null) {
            diagnostics.add(violation);
        } else if (candidateValid) {
            IkDiagnostic finalViolation = validateOwnedFinalCorrections(state, candidate);
            if (finalViolation != null) {
                candidateValid = false;
                violation = finalViolation;
                diagnostics.add(finalViolation);
            }
        }
        if (candidateValid) {
            Residual candidateResidual;
            try {
                normalizeJointCorrections(state, candidate);
                candidateResidual = measure(chain, input, candidate);
            } catch (RuntimeException exception) {
                return invalidChain(state, exception);
            }
            if (!candidateResidual.finite()) {
                return invalidChain(state, new IllegalArgumentException("candidate residual is non-finite"));
            }
            if (candidateResidual.satisfied(chain.definition().solver())) {
                return commitAndPublish(state, candidate, working, pose, output, new CommitPlan(
                        IkSolveStatus.SATISFIED, IkPoseDisposition.APPLIED_CANDIDATE, diagnostics,
                        attempt.iterationsUsed(), attempt.workUnitsReserved(),
                        candidateResidual.position(), candidateResidual.orientation(), false), input);
            }
        }

        // KEEP_LAST_VALID: rebuild from the last accepted working state so every rejected
        // candidate write (including unowned ancestors) is discarded before fallback.
        candidate = new IkPoseScratch(rig.skeleton(), working);
        candidate.beginAttempt();
        boolean historyValid = applyCommitted(state, candidate);
        if (!historyValid) {
            if (!applyProjectedBase(state, candidate)) {
                return IkSolveResult.noTask(IkSolveStatus.NO_VALID_POSE, IkPoseDisposition.UNCHANGED,
                        List.of(diagnostic(IkDiagnostic.Code.NO_VALID_POSE, chain.id(),
                                "no legal historical or projected base pose is available")));
            }
        } else {
            IkDiagnostic historyViolation = validateOwnedFinalCorrections(state, candidate);
            if (historyViolation != null) {
                diagnostics.add(historyViolation);
                if (!applyProjectedBase(state, candidate)) {
                    return IkSolveResult.noTask(IkSolveStatus.NO_VALID_POSE,
                            IkPoseDisposition.UNCHANGED,
                            List.of(diagnostic(IkDiagnostic.Code.NO_VALID_POSE, chain.id(),
                                    "no legal historical or projected base pose is available")));
                }
                historyValid = false;
            }
        }
        Residual fallbackResidual;
        try {
            fallbackResidual = measure(chain, input, candidate);
        } catch (RuntimeException exception) {
            return invalidChain(state, exception);
        }
        if (!fallbackResidual.finite()) {
            return IkSolveResult.noTask(IkSolveStatus.NO_VALID_POSE, IkPoseDisposition.UNCHANGED,
                    List.of(diagnostic(IkDiagnostic.Code.NO_VALID_POSE, chain.id(),
                            "fallback pose produced a non-finite residual")));
        }
        IkSolveStatus status = violation != null
                ? IkSolveStatus.BACKEND_ERROR
                : fallbackStatus(attempt);
        if (status != IkSolveStatus.BACKEND_ERROR && fallbackResidual.satisfied(chain.definition().solver())) {
            status = IkSolveStatus.SATISFIED;
        }
        return commitAndPublish(state, candidate, working, pose, output, new CommitPlan(
                status,
                historyValid ? IkPoseDisposition.REUSED_PREVIOUS : IkPoseDisposition.PROJECTED_BASE,
                diagnostics, attempt.iterationsUsed(), attempt.workUnitsReserved(),
                fallbackResidual.position(), fallbackResidual.orientation(), !historyValid), input);
    }

    private IkSolveResult commitAndPublish(ChainState state, IkPoseScratch chosen, IkPoseScratch working,
            IkPoseAccess pose, IkPoseWriter output, CommitPlan plan, IkTargetInput target) {
        CommitOutcome outcome = commitWithRollback(state, chosen, pose, output, plan, target);
        if (outcome.appliedToHost()) {
            // Publish the committed chain into the live working pose so later chains in the same
            // batch resolve BONE targets and parent frames against what was actually committed.
            // Failed/rolled-back/uncertain commits leave working untouched.
            for (Bone bone : state.allBones) {
                working.setCorrection(bone, chosen.correctionCopy(bone));
            }
            working.refreshFrom(state.chain.root());
        }
        return outcome.result();
    }

    private CommitOutcome commitWithRollback(ChainState state, IkPoseScratch scratch, IkPoseAccess pose,
            IkPoseWriter output, CommitPlan plan, IkTargetInput target) {
        Map<Bone, Transform> prior = new IdentityHashMap<>();
        for (Bone bone : state.allBones) {
            prior.put(bone, pose.readCorrection(bone, new Transform()));
        }
        try {
            boolean changed = false;
            for (Bone bone : state.allBones) {
                Transform chosen = scratch.correctionCopy(bone);
                if (!chosen.equals(prior.get(bone)) || IkCompatibilityProfile.isLegacy(state.chain.definition())
                        && scratch.writtenBones().contains(bone)) {
                    output.setCorrection(bone, chosen);
                    changed = true;
                }
            }
            if (changed) {
                output.refreshFrom(state.chain.root());
            }
        } catch (RuntimeException exception) {
            boolean rolledBack = true;
            try {
                for (Bone bone : state.allBones) {
                    output.setCorrection(bone, prior.get(bone));
                }
                output.refreshFrom(state.chain.root());
            } catch (RuntimeException rollbackFailure) {
                rolledBack = false;
                exception.addSuppressed(rollbackFailure);
            }
            List<IkDiagnostic> diagnostics = new ArrayList<>(plan.diagnostics());
            diagnostics.add(new IkDiagnostic(IkDiagnostic.Severity.ERROR,
                    IkDiagnostic.Code.OUTPUT_WRITE_FAILURE, state.chain.id(),
                    "host pose writer failed" + (rolledBack ? " (prior corrections restored)" : "")
                            + ": " + exception.getClass().getSimpleName()));
            if (!rolledBack || output != pose || target == null) {
                return new CommitOutcome(uncertainResult(plan, diagnostics), false);
            }
            Residual restored;
            try {
                restored = measure(state.chain, target, pose);
            } catch (RuntimeException measurementFailure) {
                diagnostics.add(new IkDiagnostic(IkDiagnostic.Severity.ERROR,
                        IkDiagnostic.Code.OUTPUT_WRITE_FAILURE, state.chain.id(),
                        "restored pose cannot be measured: "
                                + measurementFailure.getClass().getSimpleName()));
                return new CommitOutcome(uncertainResult(plan, diagnostics), false);
            }
            if (!restored.finite()) {
                diagnostics.add(new IkDiagnostic(IkDiagnostic.Severity.ERROR,
                        IkDiagnostic.Code.OUTPUT_WRITE_FAILURE, state.chain.id(),
                        "restored pose produced a non-finite residual"));
                return new CommitOutcome(uncertainResult(plan, diagnostics), false);
            }
            return new CommitOutcome(new IkSolveResult(restored.position(), restored.orientation(),
                    plan.iterationsUsed(), plan.workUnitsReserved(), IkSolveStatus.BACKEND_ERROR,
                    IkPoseDisposition.UNCHANGED, diagnostics), false);
        }

        if (plan.clearHistory()) {
            for (Bone bone : state.allBones) {
                committedCorrections.remove(bone);
                stagedCorrections.remove(bone);
                committedHingeAngles.remove(bone);
                committedSphericalAngles.remove(bone);
                committedJointVariables.remove(bone);
            }
        } else {
            // SATISFIED 新候选与成功输出的 KEEP_LAST_VALID 历史都记录“实际提交的 correction”。
            // 投影失败/投影 base 的路径使用 clearHistory=true，不会把不可用历史留作已提交记录。
            for (Bone bone : state.allBones) {
                JointDefinition joint = state.joints.get(bone);
                if (!IkCorrectionValidation.acceptsCorrection(joint)) {
                    continue;
                }
                committedCorrections.put(bone, scratch.correctionCopy(bone));
                stagedCorrections.remove(bone);
                if (isDrivenJoint(joint)) {
                    rememberJointAngles(state, bone, scratch);
                }
            }
        }
        return new CommitOutcome(new IkSolveResult(plan.position(), plan.orientation(),
                plan.iterationsUsed(), plan.workUnitsReserved(), plan.status(), plan.disposition(),
                plan.diagnostics()), true);
    }

    private static IkSolveResult uncertainResult(CommitPlan plan, List<IkDiagnostic> diagnostics) {
        return new IkSolveResult(OptionalDouble.empty(), OptionalDouble.empty(),
                plan.iterationsUsed(), plan.workUnitsReserved(), IkSolveStatus.BACKEND_ERROR,
                IkPoseDisposition.OUTPUT_UNCERTAIN, diagnostics);
    }

    // ------------------------------------------------------------------
    // Target resolution / capability
    // ------------------------------------------------------------------

    private Freeze freeze(IkPoseAccess pose) {
        Skeleton skeleton = rig.skeleton();
        Bone root = skeleton.getRoot();
        Map<Bone, Transform> preAbsolute = new IdentityHashMap<>();
        for (Bone bone : skeleton.getBones()) {
            preAbsolute.put(bone, pose.readAbsolute(bone, new Transform()));
        }
        Transform rigToSolve = preAbsolute.get(root).copy()
                .mul(pose.readBindLocal(root, new Transform()).invert());
        Transform rootLocal = pose.readBaseLocal(root, new Transform())
                .mul(pose.readCorrection(root, new Transform()));
        Transform rootParentFrame = preAbsolute.get(root).copy().mul(rootLocal.invert());
        return new Freeze(
                Map.copyOf(enabled),
                Map.copyOf(frameTargets),
                Map.copyOf(frameChainOverrides),
                Map.copyOf(persistentTargets),
                Map.copyOf(persistentChainOverrides),
                preAbsolute,
                rigToSolve,
                rootParentFrame);
    }

    private ResolvedTarget resolve(BoundIkChain chain, Freeze freeze, IkPoseScratch working) {
        String chainId = chain.id();
        String targetId = chain.definition().targetId();
        IkTargetInput input = freeze.frameChainTargets.get(chainId);
        if (input == null) {
            input = freeze.frameTargets.get(targetId);
        }
        if (input == null) {
            input = freeze.persistentChainTargets.get(chainId);
        }
        if (input == null) {
            input = freeze.persistentTargets.get(targetId);
        }
        if (input != null) {
            return new ResolvedTarget(input);
        }
        TargetDefinition definition = declaredTarget(targetId);
        if (definition == null) {
            return new ResolvedTarget(null);
        }
        return new ResolvedTarget(definitionTarget(chain, definition, freeze, working));
    }

    private IkTargetInput definitionTarget(BoundIkChain chain, TargetDefinition definition, Freeze freeze,
            IkPoseScratch working) {
        switch (definition.sourceKind()) {
            case BONE -> {
                Bone source = chain.targetSource().orElse(null);
                if (source == null) {
                    return null;
                }
                if (definition.mode() == TargetMode.LEGACY_DIRECTION) {
                    Vector3f direction = rig.skeleton().getBindingAbsolute(chain.effector()).getPosition()
                            .sub(rig.skeleton().getBindingAbsolute(chain.root()).getPosition());
                    Transform sourceAbsolute = working.readAbsolute(source, new Transform());
                    Quaternionf rotation = sourceAbsolute.getRotation()
                            .mul(rig.skeleton().getBindingAbsolute(source).getRotation().invert());
                    rotation.transform(direction);
                    float length = working.readAbsolute(chain.effector(), new Transform()).getPosition()
                            .distance(working.readAbsolute(chain.root(), new Transform()).getPosition());
                    if (direction.lengthSquared() > 1e-12f) direction.normalize().mul(length);
                    return new IkTargetInput(new IkPose(
                            working.readAbsolute(chain.root(), new Transform()).getPosition().add(direction),
                            new Quaternionf()),definition.mask(),definition.weights());
                }
                Transform pose = working.readAbsolute(source, new Transform());
                pose.mul(poseMatrix(definition.sourceOffset()));
                IkTaskMask constant = definition.constantChannels();
                if (constant == null) {
                    return new IkTargetInput(toPose(pose), definition.mask(), definition.weights());
                }
                // constant_pose shares the target bone's parent frame: the frame in which the goal bone's
                // own position/rotation are defined (current committed absolute[parent], or the
                // reconstructed skeleton-root parent frame when the goal bone is the root).
                Bone parent = source.getParent();
                Transform goalParentFrame = parent == null
                        ? working.readRootParentFrame(new Transform())
                        : working.readAbsolute(parent, new Transform());
                Transform constPose = goalParentFrame.copy().mul(poseMatrix(definition.constantPose()));
                Vector3f bonePosition = pose.getPosition();
                Vector3f constPosition = constPose.getPosition();
                Vector3f mixedPosition = new Vector3f(
                        constant.px() ? constPosition.x : bonePosition.x,
                        constant.py() ? constPosition.y : bonePosition.y,
                        constant.pz() ? constPosition.z : bonePosition.z);
                Quaternionf mixedOrientation = constant.rx() ? constPose.getRotation() : pose.getRotation();
                return new IkTargetInput(new IkPose(mixedPosition, mixedOrientation),
                        definition.mask(), definition.weights());
            }
            case CONSTANT -> {
                Transform pose = freeze.rigToSolve.copy().mul(poseMatrix(definition.constantPose()));
                return new IkTargetInput(toPose(pose), definition.mask(), definition.weights());
            }
            case EXTERNAL -> {
                if (definition.fallbackPose() == null) {
                    return null;
                }
                Transform pose = freeze.rigToSolve.copy().mul(poseMatrix(definition.fallbackPose()));
                return new IkTargetInput(toPose(pose), definition.mask(), definition.weights());
            }
        }
        return null;
    }

    private boolean supportedByReferencingChains(String targetId, IkTargetInput input) {
        if (input == null || !hasActiveComponent(input.mask(), input.weights())) {
            throw invalidInput();
        }
        for (ChainState state : chainStates.values()) {
            if (state.chain.definition().targetId().equals(targetId) && !supported(state, input)) {
                return false;
            }
        }
        return true;
    }

    private boolean supported(ChainState state, IkTargetInput input) {
        if (input == null || !hasActiveComponent(input.mask(), input.weights())) {
            throw invalidInput();
        }
        Set<IkCapability> required = IkCapabilityRequirements.forChainInput(state.chain.definition(),
                input.mask(), input.weights());
        return state.capabilities.containsAll(required);
    }

    private static IllegalArgumentException invalidInput() {
        return new IllegalArgumentException("target input must activate at least one positive-weight component");
    }

    // ------------------------------------------------------------------
    // Candidate validation / residual
    // ------------------------------------------------------------------

    /**
     * 单位：无。校验链拥有的全部最终 correction（包括 solver 未写的继承 host correction），
     * 防止把 authored/base 中已有的非法数据提交出去。
     */
    private IkDiagnostic validateOwnedFinalCorrections(ChainState state, IkPoseScratch scratch) {
        for (Bone bone : state.allBones) {
            JointDefinition joint = state.joints.get(bone);
            if (!IkCorrectionValidation.acceptsCorrection(joint)) {
                continue;
            }
            Transform correction = scratch.correctionCopy(bone);
            if (!validCorrectionShape(joint, correction)) {
                return diagnostic(IkDiagnostic.Code.INVALID_CORRECTION, state.chain.id(),
                        "owned correction for '" + bone.getName()
                                + "' is non-finite or not an authorized rigid correction");
            }
            if (isDrivenJoint(joint)) {
                IkDiagnostic hinge = jointRotationViolation(state, bone, scratch, "owned correction for '"
                        + bone.getName() + "'");
                if (hinge != null) {
                    return hinge;
                }
                continue;
            }
            if (!IkCorrectionValidation.withinLegacyEuler(correction, joint)) {
                return diagnostic(IkDiagnostic.Code.LIMIT_VIOLATION, state.chain.id(),
                        "owned correction for '" + bone.getName() + "' exceeds its legacy Euler limits");
            }
        }
        return null;
    }

    /**
     * 无历史解时的合法 base 投影：自由旋转回到 identity；LEGACY_EULER 把零角投影进声明盒。
     * 任一 owned final correction 非法时返回 false，由调用方报 NO_VALID_POSE 且不写宿主。
     */
    private boolean applyProjectedBase(ChainState state, IkPoseScratch scratch) {
        for (Bone bone : state.allBones) {
            JointDefinition joint = state.joints.get(bone);
            if (!IkCorrectionValidation.acceptsCorrection(joint)) {
                scratch.setCorrection(bone, new Transform());
                continue;
            }
            if (isDrivenJoint(joint)) {
                if (!applyProjectedRotation(state, bone, scratch, 0f)) {
                    return false;
                }
                continue;
            }
            Transform projected = projectBase(joint);
            if (projected == null) {
                return false;
            }
            scratch.setCorrection(bone, projected);
        }
        return validateOwnedFinalCorrections(state, scratch) == null;
    }

    private void rememberJointAngles(ChainState state, Bone bone, IkPoseScratch scratch) {
        if (isTranslationJoint(state.joints.get(bone))) {
            JointDofModel model = jointModel(state, bone, scratch);
            committedJointVariables.put(bone, model.extractSeed(scratch.readBaseLocal(bone, new Transform()),
                    scratch.correctionCopy(bone), committedJointVariables.get(bone)));
            return;
        }
        if (isSpherical(state.joints.get(bone))) {
            SphericalJointModel model = sphericalModel(state, bone, scratch);
            Transform base = scratch.readBaseLocal(bone, new Transform());
            committedSphericalAngles.put(bone, model.projectRotation(
                    IkCorrectionValidation.finalLocalRotation(base, scratch.correctionCopy(bone)), sphericalSeed(bone)));
            return;
        }
        try {
            HingeJointModel model = HingeJointModel.from(
                    scratch.readBindLocal(bone, new Transform()), state.joints.get(bone));
            Transform baseLocal = scratch.readBaseLocal(bone, new Transform());
            Quaternionf finalLocal = IkCorrectionValidation.finalLocalRotation(baseLocal,
                    scratch.correctionCopy(bone));
            float seed = committedHingeAngles.getOrDefault(bone, 0f);
            committedHingeAngles.put(bone, model.projectRotation(finalLocal, seed));
        } catch (IllegalArgumentException ignored) {
            // Prediction already validated; a missing cached seed only loses branch continuity.
        }
    }

    /**
     * 单位：无。候选合法后把旋转关节 correction 统一写成 inverse(R_baseLocal) * R_desiredLocal：
     * 最终局部旋转满足关节轴授权与限位，authors 的平移与正统一 scale 仍由 base 保留。
     */
    private void normalizeJointCorrections(ChainState state, IkPoseScratch scratch) {
        for (Bone bone : state.allBones) {
            JointDefinition joint = state.joints.get(bone);
            if (joint == null || !isDrivenJoint(joint)
                    || !IkCorrectionValidation.acceptsCorrection(joint)) {
                continue;
            }
            if (isTranslationJoint(joint)) {
                applyGeneralJoint(state, bone, scratch, scratch.correctionCopy(bone));
                continue;
            }
            if (isSpherical(joint)) {
                Transform base = scratch.readBaseLocal(bone, new Transform());
                SphericalJointModel model = sphericalModel(state, bone, scratch);
                scratch.setCorrection(bone, model.correction(base, model.projectRotation(
                        IkCorrectionValidation.finalLocalRotation(base, scratch.correctionCopy(bone)), sphericalSeed(bone))));
                continue;
            }
            HingeJointModel model = HingeJointModel.from(
                    scratch.readBindLocal(bone, new Transform()), joint);
            Transform baseLocal = scratch.readBaseLocal(bone, new Transform());
            Quaternionf finalLocal = IkCorrectionValidation.finalLocalRotation(baseLocal,
                    scratch.correctionCopy(bone));
            float seed = committedHingeAngles.getOrDefault(bone, 0f);
            scratch.setCorrection(bone, model.correction(baseLocal, model.projectRotation(finalLocal, seed)));
        }
    }

    private static Transform projectBase(JointDefinition joint) {
        if (joint.type() != JointType.LEGACY_EULER) {
            return new Transform();
        }
        float[] min = joint.legacyEulerMin();
        float[] max = joint.legacyEulerMax();
        if (min == null || max == null || min.length != 3 || max.length != 3) {
            return new Transform();
        }
        Vector3f euler = new Vector3f(
                Math.clamp(0f, min[0], max[0]),
                Math.clamp(0f, min[1], max[1]),
                Math.clamp(0f, min[2], max[2]));
        Transform projected = new Transform()
                .set(new Matrix4f().rotationXYZ(euler.x, euler.y, euler.z));
        if (!IkCorrectionValidation.isRotationOnlyFinite(projected)
                || !IkCorrectionValidation.withinLegacyEuler(projected, joint)) {
            return null;
        }
        return projected;
    }

    private IkDiagnostic validateCandidate(ChainState state, IkPoseScratch scratch) {
        for (Bone foreign : scratch.foreignWrites()) {
            return diagnostic(IkDiagnostic.Code.FOREIGN_CORRECTION_BONE, state.chain.id(),
                    "backend wrote a Bone outside the bound skeleton: " + foreign.getName());
        }
        for (Bone bone : scratch.writtenBones()) {
            JointDefinition joint = state.joints.get(bone);
            if (!IkCorrectionValidation.acceptsCorrection(joint)) {
                return diagnostic(IkDiagnostic.Code.FOREIGN_CORRECTION_BONE, state.chain.id(),
                        "backend wrote an unowned or fixed Bone: " + bone.getName());
            }
            Transform correction = scratch.correctionCopy(bone);
            if (!validCorrectionShape(joint, correction)) {
                return diagnostic(IkDiagnostic.Code.INVALID_CORRECTION, state.chain.id(),
                        "correction for '" + bone.getName()
                                + "' is non-finite or not an authorized rigid correction");
            }
            if (isDrivenJoint(joint)) {
                IkDiagnostic hinge = jointRotationViolation(state, bone, scratch,
                        "correction for '" + bone.getName() + "'");
                if (hinge != null) {
                    return hinge;
                }
                continue;
            }
            if (!IkCorrectionValidation.withinLegacyEuler(correction, joint)) {
                return diagnostic(IkDiagnostic.Code.LIMIT_VIOLATION, state.chain.id(),
                        "correction for '" + bone.getName() + "' exceeds its legacy Euler limits");
            }
        }
        return null;
    }

    /**
     * BIND-reference 旋转/平移关节的冻结绝对帧与完整 base 祖先链必须有限、仿射、
     * 正统一 scale 且无 shear/reflection；否则返回 INVALID_INPUT 且不写宿主。
     */
    private IkDiagnostic rotationFrameViolation(ChainState state, IkPoseAccess currentBase) {
        Set<Bone> checked = Collections.newSetFromMap(new IdentityHashMap<>());
        for (Bone bone : state.allBones) {
            JointDefinition joint = state.joints.get(bone);
            if (joint == null || !isDrivenJoint(joint)) {
                continue;
            }
            for (Bone current = bone; current != null; current = current.getParent()) {
                if (!checked.add(current)) {
                    continue;
                }
                // Validate the live committed working frame (which already includes earlier chains in
                // this batch) instead of the batch-start snapshot.
                Transform absolute = currentBase.readAbsolute(current, new Transform());
                if (!HingeJointModel.supportsLocalTransform(absolute)) {
                    return diagnostic(IkDiagnostic.Code.INVALID_VALUE, state.chain.id(),
                            "IK chain absolute frame for '" + current.getName()
                                    + "' is not finite affine positive-uniform-scale geometry");
                }
                Transform baseLocal;
                try {
                    baseLocal = currentBase.readBaseLocal(current, new Transform());
                } catch (RuntimeException exception) {
                    return diagnostic(IkDiagnostic.Code.INVALID_VALUE, state.chain.id(),
                            "IK chain has no readable current base frame for '"
                                    + current.getName() + "'");
                }
                if (!HingeJointModel.supportsLocalTransform(baseLocal)) {
                    return diagnostic(IkDiagnostic.Code.INVALID_VALUE, state.chain.id(),
                            "IK chain current base frame for '" + current.getName()
                                    + "' is not finite affine positive-uniform-scale geometry");
                }
            }
        }
        return null;
    }

    /**
     * 旋转关节候选/历史的最终局部旋转校验：模型几何、当前 base 几何、轴授权与硬限位。
     * 只测量 baseLocal*correction 的旋转部分，因此 provider 不能靠 authored Euler 偏移绕过限位。
     */
    private IkDiagnostic jointRotationViolation(ChainState state, Bone bone, IkPoseAccess scratch, String subject) {
        JointDefinition joint = state.joints.get(bone);
        if (isTranslationJoint(joint)) {
            try {
                Transform base = scratch.readBaseLocal(bone, new Transform());
                if (!HingeJointModel.supportsLocalTransform(base)) {
                    return diagnostic(IkDiagnostic.Code.INVALID_CORRECTION, state.chain.id(), subject
                            + " has unsupported joint base geometry");
                }
                if (!jointModel(state, bone, scratch).isLegalCorrection(base,
                        scratch.readCorrection(bone, new Transform()), committedJointVariables.get(bone))) {
                    return diagnostic(IkDiagnostic.Code.LIMIT_VIOLATION, state.chain.id(), subject
                            + " exceeds joint limits or moves a LOCKED axis");
                }
                return null;
            } catch (IllegalArgumentException exception) {
                return diagnostic(IkDiagnostic.Code.INVALID_CORRECTION, state.chain.id(), subject
                        + " cannot form a joint model: " + exception.getMessage());
            }
        }
        if (isSpherical(joint)) {
            try {
                Transform base = scratch.readBaseLocal(bone, new Transform());
                SphericalJointModel model = sphericalModel(state, bone, scratch);
                if (!HingeJointModel.supportsLocalTransform(base)) {
                    return diagnostic(IkDiagnostic.Code.INVALID_CORRECTION, state.chain.id(), subject
                            + " has unsupported SPHERICAL base geometry");
                }
                if (!model.isLegalLocalRotation(IkCorrectionValidation.finalLocalRotation(base,
                        scratch.readCorrection(bone, new Transform())), sphericalSeed(bone))) {
                    return diagnostic(IkDiagnostic.Code.LIMIT_VIOLATION, state.chain.id(), subject
                            + " exceeds the SPHERICAL Euler box or rotates a LOCKED axis");
                }
                return null;
            } catch (IllegalArgumentException exception) {
                return diagnostic(IkDiagnostic.Code.INVALID_CORRECTION, state.chain.id(), subject
                        + " cannot form a SPHERICAL model: " + exception.getMessage());
            }
        }
        HingeJointModel model;
        try {
            model = HingeJointModel.from(scratch.readBindLocal(bone, new Transform()), joint);
        } catch (IllegalArgumentException exception) {
            return diagnostic(IkDiagnostic.Code.INVALID_CORRECTION, state.chain.id(), subject
                    + " cannot form a HINGE model: " + exception.getMessage());
        }
        Transform baseLocal = scratch.readBaseLocal(bone, new Transform());
        if (!HingeJointModel.supportsLocalTransform(baseLocal)) {
            return diagnostic(IkDiagnostic.Code.INVALID_CORRECTION, state.chain.id(), subject
                    + " has a base local that is not finite affine positive-uniform-scale geometry");
        }
        Quaternionf finalLocal = IkCorrectionValidation.finalLocalRotation(baseLocal,
                scratch.readCorrection(bone, new Transform()));
        float seed = committedHingeAngles.getOrDefault(bone, 0f);
        if (!IkCorrectionValidation.isPureHingeRotation(model, finalLocal, seed)) {
            return diagnostic(IkDiagnostic.Code.INVALID_CORRECTION, state.chain.id(), subject
                    + " rotates outside the declared HINGE axis");
        }
        if (!IkCorrectionValidation.withinHingeLimits(model, finalLocal, seed)) {
            return diagnostic(IkDiagnostic.Code.LIMIT_VIOLATION, state.chain.id(), subject
                    + " exceeds the declared HINGE min/max");
        }
        return null;
    }

    /**
     * 单位：无。restore 候选优先于已提交历史，只有本次 evaluate 成功提交后才会替换为实际输出。
     */
    private Transform historyCorrection(Bone bone) {
        Transform staged = stagedCorrections.get(bone);
        return staged != null ? staged : committedCorrections.get(bone);
    }

    /** 单位：无。丢弃本链尚未验证/提交的 restore 历史候选。 */
    private void discardStagedCorrections(ChainState state) {
        for (Bone bone : state.allBones) {
            stagedCorrections.remove(bone);
        }
    }

    /**
     * 单位：无。NO_TARGET 不代表丢弃最近合法姿态：在支持的当前 base/bind 上重新投影 restore
     * 候选，合法则写入已提交记录供后续 fallback/snapshot 使用。只操作 scratch，不写宿主，也不
     * 改变本次 NO_TARGET 结果；无法投影的候选留给 finally 丢弃。
     */
    private void keepValidatedStagedHistory(ChainState state, IkPoseScratch scratch) {
        boolean anyStaged = false;
        for (Bone bone : state.allBones) {
            if (stagedCorrections.containsKey(bone)) {
                anyStaged = true;
                break;
            }
        }
        if (!anyStaged) {
            return;
        }
        if (!applyCommitted(state, scratch) || validateOwnedFinalCorrections(state, scratch) != null) {
            return;
        }
        for (Bone bone : state.allBones) {
            JointDefinition joint = state.joints.get(bone);
            if (!IkCorrectionValidation.acceptsCorrection(joint)) {
                continue;
            }
            committedCorrections.put(bone, scratch.correctionCopy(bone));
            stagedCorrections.remove(bone);
            if (isDrivenJoint(joint)) {
                rememberJointAngles(state, bone, scratch);
            }
        }
    }

    /**
     * 单位：无。历史 correction 不能盲拷：旋转关节必须在当前 base/bind 上重新提取 q 并投影，
     * 因此 authored base 改变后仍得到合法关节姿态。其它类型沿用原有合法性判断。
     */
    private boolean applyCommitted(ChainState state, IkPoseScratch scratch) {
        boolean any = false;
        for (Bone bone : state.allBones) {
            JointDefinition joint = state.joints.get(bone);
            if (!IkCorrectionValidation.acceptsCorrection(joint)) {
                continue;
            }
            Transform correction = stagedCorrections.get(bone);
            if (correction == null) {
                correction = committedCorrections.get(bone);
            }
            if (correction == null) {
                continue;
            }
            if (isDrivenJoint(joint)) {
                if (!applyHistoricalRotation(state, bone, correction, scratch)) {
                    return false;
                }
            } else if (!validCorrectionShape(joint, correction)
                    || !IkCorrectionValidation.withinLegacyEuler(correction, joint)) {
                return false;
            }
            any = true;
        }
        if (!any) {
            return false;
        }
        for (Bone bone : state.allBones) {
            JointDefinition joint = state.joints.get(bone);
            if (!IkCorrectionValidation.acceptsCorrection(joint)) {
                continue;
            }
            if (isDrivenJoint(joint)) {
                if (historyCorrection(bone) == null
                        && !applyProjectedRotation(state, bone, scratch, 0f)) {
                    return false;
                }
                continue;
            }
            Transform correction = historyCorrection(bone);
            scratch.setCorrection(bone, correction == null ? new Transform() : correction);
        }
        return true;
    }

    private boolean applyHistoricalRotation(ChainState state, Bone bone, Transform correction,
            IkPoseScratch scratch) {
        if (isTranslationJoint(state.joints.get(bone))) {
            return applyGeneralJoint(state, bone, scratch, correction);
        }
        if (isSpherical(state.joints.get(bone))) {
            return applySpherical(state, bone, scratch, correction);
        }
        HingeJointModel model;
        try {
            model = HingeJointModel.from(scratch.readBindLocal(bone, new Transform()), state.joints.get(bone));
        } catch (IllegalArgumentException exception) {
            return false;
        }
        Transform baseLocal = scratch.readBaseLocal(bone, new Transform());
        if (!HingeJointModel.supportsLocalTransform(baseLocal)) {
            return false;
        }
        Quaternionf finalLocal = IkCorrectionValidation.finalLocalRotation(baseLocal, correction);
        float seed = committedHingeAngles.getOrDefault(bone, 0f);
        scratch.setCorrection(bone, model.correction(baseLocal, model.projectRotation(finalLocal, seed)));
        return true;
    }

    /** 单位：无。无历史解时把当前 authored base 投影进合法关节姿态。 */
    private boolean applyProjectedRotation(ChainState state, Bone bone, IkPoseScratch scratch, float seed) {
        if (isTranslationJoint(state.joints.get(bone))) {
            return applyGeneralJoint(state, bone, scratch, new Transform());
        }
        if (isSpherical(state.joints.get(bone))) {
            return applySpherical(state, bone, scratch, new Transform());
        }
        HingeJointModel model;
        try {
            model = HingeJointModel.from(scratch.readBindLocal(bone, new Transform()), state.joints.get(bone));
        } catch (IllegalArgumentException exception) {
            return false;
        }
        Transform baseLocal = scratch.readBaseLocal(bone, new Transform());
        if (!HingeJointModel.supportsLocalTransform(baseLocal)) {
            return false;
        }
        float q = model.projectRotation(baseLocal.getRotation(), seed);
        scratch.setCorrection(bone, model.correction(baseLocal, q));
        return true;
    }

    private static boolean isTranslationJoint(JointDefinition joint) {
        return joint.resolveDof().translationCount() > 0
                || joint.dof() != null && joint.dof().translation() != null;
    }

    private static boolean isDrivenJoint(JointDefinition joint) {
        return joint.resolveDof().kind() == DofKind.REVOLUTE || isSpherical(joint)
                || isTranslationJoint(joint) && joint.resolveDof().activeCount() > 0;
    }

    private static boolean hasFreeTranslation(JointDefinition joint) {
        return joint.resolveDof().translationAxes().stream().anyMatch(axis -> axis.state() == DofState.FREE);
    }

    private static boolean validCorrectionShape(JointDefinition joint, Transform correction) {
        return isTranslationJoint(joint) ? IkCorrectionValidation.isRigidFinite(correction)
                : IkCorrectionValidation.isRotationOnlyFinite(correction);
    }

    private static JointDofModel jointModel(ChainState state, Bone bone, IkPoseAccess pose) {
        return new JointDofModel(pose.readBindLocal(bone, new Transform()), state.joints.get(bone));
    }

    private boolean applyGeneralJoint(ChainState state, Bone bone, IkPoseScratch scratch, Transform correction) {
        try {
            if (!IkCorrectionValidation.isRigidFinite(correction)) { return false; }
            Transform base = scratch.readBaseLocal(bone, new Transform());
            if (!HingeJointModel.supportsLocalTransform(base)) { return false; }
            scratch.setCorrection(bone, jointModel(state, bone, scratch).projectCorrection(base, correction,
                    committedJointVariables.get(bone)));
            return true;
        } catch (IllegalArgumentException exception) {
            return false;
        }
    }

    private static boolean isSpherical(JointDefinition joint) {
        return joint.resolveDof().rotationCount() > 1 && joint.reference() == JointReference.BIND;
    }

    private Vector3f sphericalSeed(Bone bone) {
        return new Vector3f(committedSphericalAngles.getOrDefault(bone, new Vector3f()));
    }

    private static SphericalJointModel sphericalModel(ChainState state, Bone bone, IkPoseAccess pose) {
        return SphericalJointModel.from(pose.readBindLocal(bone, new Transform()), state.joints.get(bone));
    }

    private boolean applySpherical(ChainState state, Bone bone, IkPoseScratch scratch, Transform correction) {
        try {
            if (!IkCorrectionValidation.isRotationOnlyFinite(correction)) { return false; }
            Transform base = scratch.readBaseLocal(bone, new Transform());
            SphericalJointModel model = sphericalModel(state, bone, scratch);
            Vector3f angles = model.projectRotation(IkCorrectionValidation.finalLocalRotation(base, correction),
                    sphericalSeed(bone));
            scratch.setCorrection(bone, model.correction(base, angles));
            return true;
        } catch (IllegalArgumentException exception) {
            return false;
        }
    }

    private Residual measure(BoundIkChain chain, IkTargetInput input, IkPoseAccess pose) {
        Transform effector = pose.readAbsolute(chain.effector(), new Transform());
        effector.mul(poseMatrix(chain.definition().effectorOffset()));
        Vector3f error = input.pose().position().sub(effector.getPosition());
        IkTaskMask mask = input.mask();
        IkTaskWeights weights = input.weights();
        boolean positionActive = weights.position() > 0f && (mask.px() || mask.py() || mask.pz());
        boolean orientationActive = weights.orientation() > 0f && (mask.rx() || mask.ry() || mask.rz());

        OptionalDouble position = OptionalDouble.empty();
        if (positionActive) {
            double sum = 0d;
            if (mask.px()) {
                sum += (double) error.x * error.x;
            }
            if (mask.py()) {
                sum += (double) error.y * error.y;
            }
            if (mask.pz()) {
                sum += (double) error.z * error.z;
            }
            position = OptionalDouble.of(Math.sqrt(sum));
        }

        OptionalDouble orientation = OptionalDouble.empty();
        if (orientationActive) {
            Vector3f rotationVector = IkSo3.rotationVector(input.pose().orientation(),
                    effector.getRotation(), new Vector3f());
            double sum = 0d;
            if (mask.rx()) {
                sum += (double) rotationVector.x * rotationVector.x;
            }
            if (mask.ry()) {
                sum += (double) rotationVector.y * rotationVector.y;
            }
            if (mask.rz()) {
                sum += (double) rotationVector.z * rotationVector.z;
            }
            orientation = OptionalDouble.of(Math.sqrt(sum));
        }
        return new Residual(position, orientation);
    }

    // ------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------

    private TargetDefinition declaredTarget(String targetId) {
        if (targetId == null) {
            return null;
        }
        for (TargetDefinition target : rig.definition().targets()) {
            if (target.id().equals(targetId)) {
                return target;
            }
        }
        return null;
    }

    private ChainState state(String chainId) {
        return chainId == null ? null : chainStates.get(chainId);
    }

    private static boolean hasActiveComponent(IkTaskMask mask, IkTaskWeights weights) {
        return ((mask.px() || mask.py() || mask.pz()) && weights.position() > 0f)
                || ((mask.rx() || mask.ry() || mask.rz()) && weights.orientation() > 0f);
    }

    private static IkSolveStatus fallbackStatus(IkSolveAttempt attempt) {
        return switch (attempt.status()) {
            case BUDGET_EXHAUSTED -> IkSolveStatus.BUDGET_EXHAUSTED;
            case BACKEND_ERROR -> IkSolveStatus.BACKEND_ERROR;
            case UNSUPPORTED -> IkSolveStatus.UNSUPPORTED;
            case INVALID_INPUT -> IkSolveStatus.INVALID_INPUT;
            default -> IkSolveStatus.STALLED;
        };
    }

    private static Transform poseMatrix(IkPose pose) {
        Matrix4f matrix = new Matrix4f().translation(pose.position()).rotate(pose.orientation());
        return new Transform().set(matrix);
    }

    private static IkPose toPose(Transform transform) {
        return new IkPose(transform.getPosition(), transform.getRotation());
    }

    private static IkDiagnostic diagnostic(IkDiagnostic.Code code, String chainId, String message) {
        return new IkDiagnostic(IkDiagnostic.Severity.ERROR, code, "$.chains[" + chainId + "]", message);
    }

    private void requireOpen() {
        if (closed) {
            throw new IllegalStateException("IK runtime is closed");
        }
    }

    /**
     * 关闭本实例独占的所有 solver。重复调用无效，不影响其它 runtime。
     * 若某个 solver 关闭失败，仍会尝试关闭剩余实例，再抛出第一个异常；后续异常附在其上。
     */
    @Override
    public void close() {
        if (closed) {
            return;
        }
        closed = true;
        RuntimeException failure = null;
        for (ChainState state : chainStates.values()) {
            try {
                state.solver.close();
            } catch (RuntimeException exception) {
                if (failure == null) {
                    failure = exception;
                } else {
                    failure.addSuppressed(exception);
                }
            }
        }
        if (failure != null) {
            throw failure;
        }
    }

    // ------------------------------------------------------------------
    // Internal value types
    // ------------------------------------------------------------------

    private record ChainState(BoundIkChain chain, IkSolver solver, Set<IkCapability> capabilities,
            List<Bone> allBones, Map<Bone, JointDefinition> joints, Transform effectorOffset) {

        ChainState {
            List<Bone> bones = new ArrayList<>(chain.links());
            Set<Bone> seen = Collections.newSetFromMap(new IdentityHashMap<>());
            seen.addAll(bones);
            JointDefinition terminal = chain.definition().terminalJoint();
            if (terminal != null) {
                Bone terminalBone = chain.effector();
                if (seen.add(terminalBone)) {
                    bones.add(terminalBone);
                }
            }
            allBones = List.copyOf(bones);
            Map<Bone, JointDefinition> byBone = new IdentityHashMap<>();
            for (int index = 0; index < chain.links().size(); index++) {
                byBone.put(chain.links().get(index), chain.definition().links().get(index));
            }
            if (terminal != null) {
                byBone.put(chain.effector(), terminal);
            }
            joints = byBone;
            effectorOffset = poseMatrix(chain.definition().effectorOffset());
        }

        ChainState(BoundIkChain chain, IkSolver solver, Set<IkCapability> capabilities) {
            this(chain, solver, capabilities, null, null, null);
        }
    }

    private record Freeze(Map<String, Boolean> enabled,
            Map<String, IkTargetInput> frameTargets,
            Map<String, IkTargetInput> frameChainTargets,
            Map<String, IkTargetInput> persistentTargets,
            Map<String, IkTargetInput> persistentChainTargets,
            Map<Bone, Transform> preAbsolute,
            Transform rigToSolve,
            Transform rootParentFrame) {

        boolean isFinite() {
            if (!IkCorrectionValidation.isFinite(rigToSolve)
                    || !IkCorrectionValidation.isFinite(rootParentFrame)) {
                return false;
            }
            for (Transform transform : preAbsolute.values()) {
                if (!IkCorrectionValidation.isFinite(transform)) {
                    return false;
                }
            }
            return true;
        }
    }

    private record ResolvedTarget(IkTargetInput input) {
    }

    private record Residual(OptionalDouble position, OptionalDouble orientation) {

        boolean finite() {
            return finite(position) && finite(orientation);
        }

        boolean satisfied(SolverSettings settings) {
            if (!finite()) {
                return false;
            }
            if (position.isPresent() && position.getAsDouble() > settings.positionTolerance()) {
                return false;
            }
            return orientation.isEmpty() || orientation.getAsDouble() <= settings.orientationTolerance();
        }

        private static boolean finite(OptionalDouble value) {
            return value.isEmpty()
                    || (Double.isFinite(value.getAsDouble()) && value.getAsDouble() >= 0d);
        }
    }

    private record CommitPlan(IkSolveStatus status, IkPoseDisposition disposition,
            List<IkDiagnostic> diagnostics, int iterationsUsed, int workUnitsReserved,
            OptionalDouble position, OptionalDouble orientation, boolean clearHistory) {
    }

    private record CommitOutcome(IkSolveResult result, boolean appliedToHost) {
    }
}
