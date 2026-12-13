package lib.kasuga.rendering.models.uml.dynamic.ik;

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

import lib.kasuga.rendering.models.uml.dynamic.ik.binding.BoundIkChain;
import lib.kasuga.rendering.models.uml.dynamic.ik.binding.BoundIkRig;
import lib.kasuga.rendering.models.uml.dynamic.ik.codec.IkDiagnostic;
import lib.kasuga.rendering.models.uml.dynamic.ik.solver.HingeJointModel;
import lib.kasuga.rendering.models.uml.dynamic.ik.solver.IkCapability;
import lib.kasuga.rendering.models.uml.dynamic.ik.solver.IkCapabilityRequirements;
import lib.kasuga.rendering.models.uml.dynamic.ik.solver.IkPoseAccess;
import lib.kasuga.rendering.models.uml.dynamic.ik.solver.IkPoseWriter;
import lib.kasuga.rendering.models.uml.dynamic.ik.solver.IkSolveAttempt;
import lib.kasuga.rendering.models.uml.dynamic.ik.solver.IkSolveRequest;
import lib.kasuga.rendering.models.uml.dynamic.ik.solver.IkSolver;
import lib.kasuga.rendering.models.uml.dynamic.ik.solver.IkSolverProvider;
import lib.kasuga.rendering.models.uml.dynamic.ik.solver.IkSolverRegistry;
import lib.kasuga.rendering.models.uml.math.Transform;
import lib.kasuga.rendering.models.uml.structure.skeleton.Bone;
import lib.kasuga.rendering.models.uml.structure.skeleton.Skeleton;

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
 * 复用上次已提交且在当前 base/限位下仍合法的 correction，否则使用 base 投影。diamond 组和
 * snapshot/restore 尚未实现，不做假接口。</p>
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
    private final Map<Bone, Float> committedHingeAngles = new IdentityHashMap<>();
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
     * 独占 solver；任一创建失败会关闭此前已创建的 solver 并抛出带原因的异常。diamond 组已能绑定，
     * 但当前 runtime 不实现组求解，因此明确拒绝而不是独立求解两支。
     */
    public static IkRuntime create(BoundIkRig rig, IkSolverRegistry solvers) {
        Objects.requireNonNull(rig, "rig");
        Objects.requireNonNull(solvers, "solvers");
        if (!rig.definition().diamonds().isEmpty()) {
            throw new UnsupportedOperationException(
                    "diamond groups are bound but group solving is not implemented in this runtime");
        }
        Map<String, ChainState> states = new LinkedHashMap<>();
        List<IkSolver> created = new ArrayList<>();
        try {
            for (BoundIkChain chain : rig.chains()) {
                if (chain.definition().failurePolicy() != FailurePolicy.KEEP_LAST_VALID) {
                    throw new UnsupportedOperationException("failure policy "
                            + chain.definition().failurePolicy() + " is not implemented");
                }
                if (chain.definition().posePolicy() != PosePolicy.COMPOSE) {
                    throw new UnsupportedOperationException("pose policy "
                            + chain.definition().posePolicy() + " is not implemented");
                }
                for (JointDefinition link : chain.definition().links()) {
                    if (link.type() == JointType.HINGE) {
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

    /** 单位：solve space。写 persistent target 输入；未知 target ID 或不被任何链 provider 支持时返回 false。 */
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

    /** 单位：solve space。写只作用于单链的 persistent override；未知 chain ID 或能力不支持时 false。 */
    public boolean setChainTarget(String chainId, IkTargetInput input) {
        requireOpen();
        ChainState state = state(chainId);
        if (state == null || !supported(state, input)) {
            return false;
        }
        persistentChainOverrides.put(chainId, input);
        return true;
    }

    /** 单位：solve space。写本帧 target 输入；不自动清除，直到 {@link #clearFrameTargets()}。 */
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

    /** 单位：solve space。写本帧单链 override；不自动清除，直到 {@link #clearFrameTargets()}。 */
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

    /** 单位：无。读取只读输入并只通过 output 提交 correction 的显式两参数入口。 */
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
        for (int index = 0; index < chains.size(); index++) {
            BoundIkChain chain = chains.get(index);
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
        lastResults = Map.copyOf(results);
        return new IkEvaluationResult(results);
    }

    private IkEvaluationResult invalidEvaluation(RuntimeException exception) {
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

        IkDiagnostic frameViolation = hingeFrameViolation(state, freeze, candidate);
        if (frameViolation != null) {
            return IkSolveResult.noTask(IkSolveStatus.INVALID_INPUT, IkPoseDisposition.UNCHANGED,
                    List.of(frameViolation));
        }

        ResolvedTarget resolved;
        try {
            resolved = resolve(chain, freeze);
        } catch (RuntimeException exception) {
            return invalidChain(state, exception);
        }
        if (resolved.input() == null) {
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
                normalizeHingeCorrections(state, candidate);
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
            for (Bone bone : state.allBones) {
                working.setCorrection(bone, chosen.correctionCopy(bone));
            }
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
                if (!chosen.equals(prior.get(bone))) {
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
                committedHingeAngles.remove(bone);
            }
        } else if (plan.status() == IkSolveStatus.SATISFIED) {
            for (Bone bone : state.allBones) {
                JointDefinition joint = state.joints.get(bone);
                if (!IkCorrectionValidation.acceptsCorrection(joint)) {
                    continue;
                }
                committedCorrections.put(bone, scratch.correctionCopy(bone));
                if (joint.type() == JointType.HINGE) {
                    rememberHingeAngle(state, bone, scratch);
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
        return new Freeze(
                Map.copyOf(enabled),
                Map.copyOf(frameTargets),
                Map.copyOf(frameChainOverrides),
                Map.copyOf(persistentTargets),
                Map.copyOf(persistentChainOverrides),
                preAbsolute,
                rigToSolve);
    }

    private ResolvedTarget resolve(BoundIkChain chain, Freeze freeze) {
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
        return new ResolvedTarget(definitionTarget(chain, definition, freeze));
    }

    private IkTargetInput definitionTarget(BoundIkChain chain, TargetDefinition definition, Freeze freeze) {
        switch (definition.sourceKind()) {
            case BONE -> {
                Bone source = chain.targetSource().orElse(null);
                if (source == null) {
                    return null;
                }
                Transform pose = freeze.preAbsolute.get(source).copy();
                pose.mul(poseMatrix(definition.sourceOffset()));
                return new IkTargetInput(toPose(pose), definition.mask(), definition.weights());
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
            if (!IkCorrectionValidation.isRotationOnlyFinite(correction)) {
                return diagnostic(IkDiagnostic.Code.INVALID_CORRECTION, state.chain.id(),
                        "owned correction for '" + bone.getName()
                                + "' is non-finite or not a pure rotation");
            }
            if (joint.type() == JointType.HINGE) {
                IkDiagnostic hinge = hingeViolation(state, bone, scratch, "owned correction for '"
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
            if (joint.type() == JointType.HINGE) {
                if (!applyProjectedHinge(state, bone, scratch, 0f)) {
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

    private void rememberHingeAngle(ChainState state, Bone bone, IkPoseScratch scratch) {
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
     * 单位：无。候选合法后把 HINGE correction 统一写成 inverse(R_baseLocal) * R_desiredLocal：
     * 最终局部旋转只含单轴 hinge 姿态，authors 的平移与正统一 scale 仍由 base 保留。
     */
    private void normalizeHingeCorrections(ChainState state, IkPoseScratch scratch) {
        for (Bone bone : state.allBones) {
            JointDefinition joint = state.joints.get(bone);
            if (joint == null || joint.type() != JointType.HINGE
                    || !IkCorrectionValidation.acceptsCorrection(joint)) {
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
            if (!IkCorrectionValidation.isRotationOnlyFinite(correction)) {
                return diagnostic(IkDiagnostic.Code.INVALID_CORRECTION, state.chain.id(),
                        "correction for '" + bone.getName()
                                + "' is non-finite or not a pure rotation");
            }
            if (joint.type() == JointType.HINGE) {
                IkDiagnostic hinge = hingeViolation(state, bone, scratch,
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
     * 单位：无。含 HINGE 的链在求解前校验冻结的当前绝对帧与当前 base 祖先帧：Skeleton transform、
     * root 到每个 HINGE Bone 的完整祖先链都必须是有限仿射正统一 scale 且无 shear/reflection。
     * 否则整条链返回 INVALID_INPUT 且不写宿主，避免在不支持的几何下提交单轴旋转。
     */
    private IkDiagnostic hingeFrameViolation(ChainState state, Freeze freeze, IkPoseAccess currentBase) {
        Set<Bone> checked = Collections.newSetFromMap(new IdentityHashMap<>());
        for (Bone bone : state.allBones) {
            JointDefinition joint = state.joints.get(bone);
            if (joint == null || joint.type() != JointType.HINGE) {
                continue;
            }
            for (Bone current = bone; current != null; current = current.getParent()) {
                if (!checked.add(current)) {
                    continue;
                }
                Transform absolute = freeze.preAbsolute.get(current);
                if (absolute == null || !HingeJointModel.supportsLocalTransform(absolute)) {
                    return diagnostic(IkDiagnostic.Code.INVALID_VALUE, state.chain.id(),
                            "HINGE chain frozen absolute frame for '" + current.getName()
                                    + "' is not finite affine positive-uniform-scale geometry");
                }
                Transform baseLocal;
                try {
                    baseLocal = currentBase.readBaseLocal(current, new Transform());
                } catch (RuntimeException exception) {
                    return diagnostic(IkDiagnostic.Code.INVALID_VALUE, state.chain.id(),
                            "HINGE chain has no readable current base frame for '"
                                    + current.getName() + "'");
                }
                if (!HingeJointModel.supportsLocalTransform(baseLocal)) {
                    return diagnostic(IkDiagnostic.Code.INVALID_VALUE, state.chain.id(),
                            "HINGE chain current base frame for '" + current.getName()
                                    + "' is not finite affine positive-uniform-scale geometry");
                }
            }
        }
        return null;
    }

    /**
     * 单位：无。HINGE 候选/历史的最终局部旋转校验：模型几何、当前 base 几何、轴纯度与硬限位。
     * 只测量 baseLocal*correction 的旋转部分，因此 provider 不能靠 authored Euler 偏移绕过限位。
     */
    private IkDiagnostic hingeViolation(ChainState state, Bone bone, IkPoseAccess scratch, String subject) {
        JointDefinition joint = state.joints.get(bone);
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
     * 单位：无。历史 correction 不能盲拷：HINGE 必须在当前 base/bind 上重新提取 q 并投影，
     * 因此动画参考或 authored base 改变后仍得到合法单轴姿态。其它类型沿用原有合法性判断。
     */
    private boolean applyCommitted(ChainState state, IkPoseScratch scratch) {
        boolean any = false;
        for (Bone bone : state.allBones) {
            JointDefinition joint = state.joints.get(bone);
            if (!IkCorrectionValidation.acceptsCorrection(joint)) {
                continue;
            }
            Transform correction = committedCorrections.get(bone);
            if (correction == null) {
                continue;
            }
            if (joint.type() == JointType.HINGE) {
                if (!applyHistoricalHinge(state, bone, correction, scratch)) {
                    return false;
                }
            } else if (!IkCorrectionValidation.isRotationOnlyFinite(correction)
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
            if (joint.type() == JointType.HINGE) {
                if (committedCorrections.get(bone) == null
                        && !applyProjectedHinge(state, bone, scratch, 0f)) {
                    return false;
                }
                continue;
            }
            Transform correction = committedCorrections.get(bone);
            scratch.setCorrection(bone, correction == null ? new Transform() : correction);
        }
        return true;
    }

    private boolean applyHistoricalHinge(ChainState state, Bone bone, Transform correction,
            IkPoseScratch scratch) {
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

    /** 单位：无。无历史解时把当前 authored base 的轴向分量投影进合法 hinge 姿态。 */
    private boolean applyProjectedHinge(ChainState state, Bone bone, IkPoseScratch scratch, float seed) {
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
            Quaternionf relative = new Quaternionf(input.pose().orientation())
                    .mul(effector.getRotation().conjugate());
            relative.normalize();
            if (relative.w < 0f) {
                relative.set(-relative.x, -relative.y, -relative.z, -relative.w);
            }
            float angle = 2f * (float) Math.acos(Math.clamp(relative.w, 0f, 1f));
            Vector3f axis = new Vector3f(relative.x, relative.y, relative.z);
            double sinHalf = Math.sqrt(Math.max(0d, 1d - (double) relative.w * relative.w));
            Vector3f rotationVector = sinHalf < 1.0e-9
                    ? new Vector3f()
                    : axis.div((float) sinHalf).mul(angle);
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

    /** 关闭本实例独占的 solver；幂等，且不影响其它 runtime。 */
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
            Transform rigToSolve) {

        boolean isFinite() {
            if (!IkCorrectionValidation.isFinite(rigToSolve)) {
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
