package cn.kycraft.lattice.rendering.models.uml.dynamic.ik.runtime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import java.util.Set;

import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.IkEvaluationResult;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.IkPoseDisposition;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.IkRuntime;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.IkRuntimeSnapshot;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.IkSolveResult;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.IkSolveStatus;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.binding.BoundIkChain;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.binding.BoundIkRig;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.binding.IkBindResult;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.binding.IkRigBinder;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.solver.IkCapability;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.solver.IkPoseAccess;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.solver.IkPoseWriter;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.solver.IkSolveAttempt;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.solver.IkSolveRequest;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.solver.IkSolver;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.solver.IkSolverProvider;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.solver.IkSolverRegistry;
import cn.kycraft.lattice.rendering.models.uml.math.Transform;
import cn.kycraft.lattice.rendering.models.uml.structure.skeleton.Bone;

/** P3 slice 7: restore is atomic for validation, then necessarily re-evaluates exactly once. */
class IkRuntimeSnapshotRestoreTest {

    private static IkRuntimeSnapshot targetSnapshot() {
        return new IkRuntimeSnapshot(1,
                Map.of("goalTarget", RuntimeIkFixtures.input(1f, 1f, 1.5f)),
                Map.of(), Map.of("support", Boolean.TRUE), Map.of());
    }

    @Test
    void restoreAppliesSnapshotAndClearsBothFrameInputCategories() {
        RuntimeIkFixtures.BentRig bent = RuntimeIkFixtures.bentRig();
        BoundIkRig rig = IkRuntimeFixtures.bindExternal(bent);
        RuntimeIkFixtures.TestPose source = new RuntimeIkFixtures.TestPose(bent.skeleton());
        IkRuntime sourceRuntime = IkRuntime.create(rig, IkSolverRegistry.defaults());
        IkRuntimeSnapshot snapshot;
        try {
            assertTrue(sourceRuntime.setTarget("goalTarget", RuntimeIkFixtures.input(1f, 1f, 1.5f)));
            assertTrue(sourceRuntime.setChainTarget("support", RuntimeIkFixtures.input(0f, 2f, 1.7f)));
            assertEquals(IkSolveStatus.SATISFIED,
                    sourceRuntime.evaluate(source).results().get("support").status());
            snapshot = sourceRuntime.snapshot();
            assertEquals(RuntimeIkFixtures.input(0f, 2f, 1.7f),
                    snapshot.persistentChainOverrides().get("support"));
        } finally {
            sourceRuntime.close();
        }

        RuntimeIkFixtures.TestPose restoredPose = new RuntimeIkFixtures.TestPose(bent.skeleton());
        IkRuntime restored = IkRuntime.create(rig, IkSolverRegistry.defaults());
        try {
            assertTrue(restored.setTarget("goalTarget", RuntimeIkFixtures.input(-1f, 1f, 1.5f)));
            assertTrue(restored.setChainTarget("support", RuntimeIkFixtures.input(0f, 2f, 1.2f)));
            assertTrue(restored.setFrameTarget("goalTarget", RuntimeIkFixtures.input(0f, 1f, 2.8f)));
            assertTrue(restored.setFrameChainTarget("support", RuntimeIkFixtures.input(-1f, 3f, 0.5f)));
            assertTrue(restored.setChainEnabled("support", false));

            IkEvaluationResult evaluation = restored.restore(snapshot, restoredPose);
            IkSolveResult result = evaluation.result("support").orElseThrow();
            assertEquals(IkSolveStatus.SATISFIED, result.status(), () -> result.toString());
            assertEquals(0f, restoredPose.absolutePosition(bent.tip())
                    .distance(new Vector3f(0f, 2f, 1.7f)), 0.02f,
                    "the restored chain override must win after restore cleared the frame overrides");

            IkRuntimeSnapshot after = restored.snapshot();
            assertEquals(snapshot.persistentTargets(), after.persistentTargets());
            assertEquals(snapshot.persistentChainOverrides(), after.persistentChainOverrides());
            assertEquals(Map.of("support", Boolean.TRUE), after.chainEnabled());
        } finally {
            restored.close();
        }
    }

    @Test
    void restoreWorksOnAnIndependentRuntimeBoundToAnotherSyntheticSkeleton() {
        RuntimeIkFixtures.BentRig first = RuntimeIkFixtures.bentRig();
        RuntimeIkFixtures.BentRig second = RuntimeIkFixtures.bentRig();
        BoundIkRig firstRig = IkRuntimeFixtures.bindExternal(first);
        BoundIkRig secondRig = IkRuntimeFixtures.bindExternal(second);

        RuntimeIkFixtures.TestPose firstPose = new RuntimeIkFixtures.TestPose(first.skeleton());
        RuntimeIkFixtures.TestPose secondPose = new RuntimeIkFixtures.TestPose(second.skeleton());
        IkRuntime firstRuntime = IkRuntime.create(firstRig, IkSolverRegistry.defaults());
        IkRuntime secondRuntime = IkRuntime.create(secondRig, IkSolverRegistry.defaults());
        try {
            assertTrue(firstRuntime.setTarget("goalTarget", RuntimeIkFixtures.input(0f, 2f, 1.4f)));
            assertEquals(IkSolveStatus.SATISFIED,
                    firstRuntime.evaluate(firstPose).results().get("support").status());
            IkRuntimeSnapshot snapshot = firstRuntime.snapshot();
            assertNotEquals(0, snapshot.lastCommittedCorrections().size());

            IkEvaluationResult restored = secondRuntime.restore(snapshot, secondPose);
            assertEquals(IkSolveStatus.SATISFIED, restored.result("support").orElseThrow().status());
            assertEquals(0f, secondPose.absolutePosition(second.tip())
                    .distance(new Vector3f(0f, 2f, 1.4f)), 0.02f);

            assertEquals(snapshot, firstRuntime.snapshot(),
                    "restoring another runtime must not mutate the source runtime");
            assertEquals(snapshot.persistentTargets(), secondRuntime.snapshot().persistentTargets());
            assertEquals(snapshot.lastCommittedCorrections(),
                    secondRuntime.snapshot().lastCommittedCorrections());
        } finally {
            firstRuntime.close();
            secondRuntime.close();
        }
    }

    @Test
    void threeArgumentRestoreAcceptsAReadOnlyInputAndWritesToASeparateOutput() {
        RuntimeIkFixtures.BentRig bent = RuntimeIkFixtures.bentRig();
        BoundIkRig rig = IkRuntimeFixtures.bindExternal(bent);
        RuntimeIkFixtures.TestPose pose = new RuntimeIkFixtures.TestPose(bent.skeleton());
        IkPoseAccess readOnly = new ReadOnlyPose(pose);
        IkRuntime runtime = IkRuntime.create(rig, IkSolverRegistry.defaults());
        try {
            IkEvaluationResult evaluation = runtime.restore(targetSnapshot(), readOnly, pose);
            assertEquals(IkSolveStatus.SATISFIED,
                    evaluation.result("support").orElseThrow().status());
            assertEquals(0f, pose.absolutePosition(bent.tip())
                    .distance(new Vector3f(1f, 1f, 1.5f)), 0.02f);
            assertTrue(pose.correctionWrites() > 0, "the separate output must receive the correction");
        } finally {
            runtime.close();
        }
    }

    @Test
    void restoreCallsEvaluateOnceForAReachableTarget() {
        RuntimeIkFixtures.BentRig bent = RuntimeIkFixtures.bentRig();
        CountingProvider provider = new CountingProvider(IkSolveAttempt.of(IkSolveStatus.SATISFIED));
        IkSolverRegistry registry = IkSolverRegistry.empty().with(provider);
        BoundIkRig rig = bindWith(bent, provider);
        RuntimeIkFixtures.TestPose pose = new RuntimeIkFixtures.TestPose(bent.skeleton());
        IkRuntime runtime = IkRuntime.create(rig, registry);
        try {
            runtime.restore(targetSnapshot(), pose);
            assertEquals(1, provider.solveCalls, "restore must evaluate exactly once");
        } finally {
            runtime.close();
        }
    }

    @Test
    void restoreCallsEvaluateOnceWhenTheBackendExhaustsItsBudget() {
        RuntimeIkFixtures.BentRig bent = RuntimeIkFixtures.bentRig();
        CountingProvider provider = new CountingProvider(
                new IkSolveAttempt(IkSolveStatus.BUDGET_EXHAUSTED, 0, 1, List.of()));
        IkSolverRegistry registry = IkSolverRegistry.empty().with(provider);
        BoundIkRig rig = bindWith(bent, provider);
        RuntimeIkFixtures.TestPose pose = new RuntimeIkFixtures.TestPose(bent.skeleton());
        IkRuntime runtime = IkRuntime.create(rig, registry);
        try {
            IkEvaluationResult evaluation = runtime.restore(targetSnapshot(), pose);
            assertEquals(1, provider.solveCalls, "a budget failure must still re-evaluate exactly once");
            assertEquals(IkSolveStatus.BUDGET_EXHAUSTED,
                    evaluation.result("support").orElseThrow().status());
        } finally {
            runtime.close();
        }
    }

    @Test
    void restoreCallsEvaluateOnceForNoTargetAndForDisabledChains() {
        RuntimeIkFixtures.BentRig bent = RuntimeIkFixtures.bentRig();
        BoundIkRig rig = IkRuntimeFixtures.bindExternal(bent);
        IkRuntimeSnapshot noTargets = new IkRuntimeSnapshot(1, Map.of(), Map.of(),
                Map.of("support", Boolean.TRUE), Map.of());
        RuntimeIkFixtures.TestPose directPose = new RuntimeIkFixtures.TestPose(bent.skeleton());
        CountingPose direct = new CountingPose(directPose);
        IkRuntime directRuntime = IkRuntime.create(rig, IkSolverRegistry.defaults());
        int directReads;
        try {
            assertEquals(IkSolveStatus.NO_TARGET,
                    directRuntime.evaluate(direct).result("support").orElseThrow().status());
            directReads = direct.absoluteReads();
            assertTrue(directReads > 0, "one evaluate must read the host pose");
        } finally {
            directRuntime.close();
        }

        RuntimeIkFixtures.TestPose restoredPose = new RuntimeIkFixtures.TestPose(bent.skeleton());
        CountingPose restored = new CountingPose(restoredPose);
        IkRuntime runtime = IkRuntime.create(rig, IkSolverRegistry.defaults());
        try {
            IkEvaluationResult evaluation = runtime.restore(noTargets, restored);
            assertEquals(IkSolveStatus.NO_TARGET, evaluation.result("support").orElseThrow().status());
            assertEquals(directReads, restored.absoluteReads(),
                    "restore must not evaluate twice for a no-target chain");
        } finally {
            runtime.close();
        }

        IkRuntimeSnapshot disabled = new IkRuntimeSnapshot(1,
                Map.of("goalTarget", RuntimeIkFixtures.input(1f, 1f, 1.5f)), Map.of(),
                Map.of("support", Boolean.FALSE), Map.of());
        RuntimeIkFixtures.TestPose directDisabledPose = new RuntimeIkFixtures.TestPose(bent.skeleton());
        CountingPose directDisabled = new CountingPose(directDisabledPose);
        IkRuntime directDisabledRuntime = IkRuntime.create(rig, IkSolverRegistry.defaults());
        int disabledReads;
        try {
            assertTrue(directDisabledRuntime.setChainEnabled("support", false));
            assertEquals(IkSolveStatus.DISABLED,
                    directDisabledRuntime.evaluate(directDisabled).result("support").orElseThrow().status());
            disabledReads = directDisabled.absoluteReads();
        } finally {
            directDisabledRuntime.close();
        }

        RuntimeIkFixtures.TestPose restoredDisabledPose = new RuntimeIkFixtures.TestPose(bent.skeleton());
        CountingPose restoredDisabled = new CountingPose(restoredDisabledPose);
        IkRuntime disabledRuntime = IkRuntime.create(rig, IkSolverRegistry.defaults());
        try {
            IkEvaluationResult evaluation = disabledRuntime.restore(disabled, restoredDisabled);
            assertEquals(IkSolveStatus.DISABLED,
                    evaluation.result("support").orElseThrow().status());
            assertEquals(IkPoseDisposition.PROJECTED_BASE,
                    evaluation.result("support").orElseThrow().poseDisposition());
            assertEquals(disabledReads, restoredDisabled.absoluteReads(),
                    "restore must not evaluate twice for a disabled chain");
        } finally {
            disabledRuntime.close();
        }
    }

    private static BoundIkRig bindWith(RuntimeIkFixtures.BentRig bent, CountingProvider provider) {
        IkBindResult result = IkRigBinder.bind(RuntimeIkFixtures.externalAsset(provider.id()),
                bent.skeleton(), bent.bindings(),
                cn.kycraft.lattice.rendering.models.uml.dynamic.ik.binding.IkBindOptions.defaults(),
                IkSolverRegistry.empty().with(provider));
        assertTrue(result.isSuccess(), () -> String.valueOf(result.diagnostics()));
        return result.rig().orElseThrow();
    }

    private static final class CountingProvider implements IkSolverProvider {
        private final IkSolveAttempt attempt;
        int solveCalls;

        CountingProvider(IkSolveAttempt attempt) {
            this.attempt = attempt;
        }

        @Override
        public String id() {
            return "test:counting";
        }

        @Override
        public Set<IkCapability> capabilities() {
            return Set.of(IkCapability.POSITION, IkCapability.FREE_ROTATION);
        }

        @Override
        public IkSolver create(BoundIkChain chain) {
            return new IkSolver() {
                @Override
                public IkSolveAttempt solve(IkSolveRequest request, IkPoseAccess pose, IkPoseWriter candidate) {
                    solveCalls++;
                    return attempt;
                }

                @Override
                public void close() {
                }
            };
        }
    }

    /** Counts absolute reads; each evaluate freezes the pose and copies two scratch views. */
    private static final class CountingPose implements IkPoseAccess, IkPoseWriter {
        private final RuntimeIkFixtures.TestPose delegate;
        private int absoluteReads;

        CountingPose(RuntimeIkFixtures.TestPose delegate) {
            this.delegate = delegate;
        }

        int absoluteReads() {
            return absoluteReads;
        }

        @Override
        public Transform readAbsolute(Bone bone, Transform destination) {
            absoluteReads++;
            return delegate.readAbsolute(bone, destination);
        }

        @Override
        public Transform readBaseLocal(Bone bone, Transform destination) {
            return delegate.readBaseLocal(bone, destination);
        }

        @Override
        public Transform readBindLocal(Bone bone, Transform destination) {
            return delegate.readBindLocal(bone, destination);
        }

        @Override
        public Transform readCorrection(Bone bone, Transform destination) {
            return delegate.readCorrection(bone, destination);
        }

        @Override
        public void setCorrection(Bone bone, Transform correction) {
            delegate.setCorrection(bone, correction);
        }

        @Override
        public void refreshFrom(Bone driver) {
            delegate.refreshFrom(driver);
        }
    }

    private static final class ReadOnlyPose implements IkPoseAccess {
        private final RuntimeIkFixtures.TestPose delegate;

        ReadOnlyPose(RuntimeIkFixtures.TestPose delegate) {
            this.delegate = delegate;
        }

        @Override
        public Transform readAbsolute(Bone bone, Transform destination) {
            return delegate.readAbsolute(bone, destination);
        }

        @Override
        public Transform readBaseLocal(Bone bone, Transform destination) {
            return delegate.readBaseLocal(bone, destination);
        }

        @Override
        public Transform readBindLocal(Bone bone, Transform destination) {
            return delegate.readBindLocal(bone, destination);
        }

        @Override
        public Transform readCorrection(Bone bone, Transform destination) {
            return delegate.readCorrection(bone, destination);
        }
    }

    private static final class IkRuntimeFixtures {
        private IkRuntimeFixtures() {
        }

        static BoundIkRig bindExternal(RuntimeIkFixtures.BentRig bent) {
            IkBindResult result = IkRigBinder.bind(RuntimeIkFixtures.externalAsset("lattice:caliko"),
                    bent.skeleton(), bent.bindings());
            assertTrue(result.isSuccess(), () -> String.valueOf(result.diagnostics()));
            return result.rig().orElseThrow();
        }
    }
}
