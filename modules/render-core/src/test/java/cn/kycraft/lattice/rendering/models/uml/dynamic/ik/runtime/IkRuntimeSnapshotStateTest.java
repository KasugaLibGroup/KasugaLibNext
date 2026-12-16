package cn.kycraft.lattice.rendering.models.uml.dynamic.ik.runtime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Map;

import org.junit.jupiter.api.Test;

import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.IkRuntime;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.IkRuntimeSnapshot;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.IkSolveStatus;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.binding.BoundIkRig;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.binding.IkBindOptions;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.binding.IkBindResult;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.binding.IkRigBinder;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.solver.IkSolverRegistry;

/** P3 slice 7: what the runtime snapshot copies and what it deliberately leaves out. */
class IkRuntimeSnapshotStateTest {

    @Test
    void coldSnapshotHasEmptyInputsAndCorrectionsButEveryChainEnabled() {
        RuntimeIkFixtures.BentRig bent = RuntimeIkFixtures.bentRig();
        BoundIkRig rig = IkRuntimeFixtures.bindExternal(bent);
        IkRuntime runtime = IkRuntime.create(rig, IkSolverRegistry.defaults());
        try {
            IkRuntimeSnapshot snapshot = runtime.snapshot();
            assertEquals(IkRuntimeSnapshot.FORMAT_VERSION, snapshot.formatVersion());
            assertTrue(snapshot.persistentTargets().isEmpty());
            assertTrue(snapshot.persistentChainOverrides().isEmpty());
            assertEquals(Map.of("support", Boolean.TRUE), snapshot.chainEnabled());
            assertTrue(snapshot.lastCommittedCorrections().isEmpty());
        } finally {
            runtime.close();
        }
    }

    @Test
    void snapshotKeepsPersistentTargetsOverridesEnablesAndCommittedRoleCorrections() {
        RuntimeIkFixtures.TwoChainRig two = RuntimeIkFixtures.twoChainRig();
        IkBindResult bound = IkRigBinder.bind(RuntimeIkFixtures.twoChainExternalAsset("lattice:caliko"),
                two.skeleton(), two.bindings());
        assertTrue(bound.isSuccess(), () -> String.valueOf(bound.diagnostics()));
        BoundIkRig rig = bound.rig().orElseThrow();
        RuntimeIkFixtures.TestPose pose = new RuntimeIkFixtures.TestPose(two.skeleton());
        IkRuntime runtime = IkRuntime.create(rig, IkSolverRegistry.defaults());
        try {
            assertTrue(runtime.setTarget("shared", RuntimeIkFixtures.input(1f, 1f, 1.5f)));
            assertTrue(runtime.setChainTarget("chainA", RuntimeIkFixtures.input(-1f, 1f, 1.5f)));
            assertTrue(runtime.setChainEnabled("chainB", false));
            cn.kycraft.lattice.rendering.models.uml.dynamic.ik.IkEvaluationResult evaluation = runtime.evaluate(pose);
            assertEquals(IkSolveStatus.SATISFIED, evaluation.results().get("chainA").status(),
                    () -> evaluation.toString());

            IkRuntimeSnapshot snapshot = runtime.snapshot();
            assertEquals(RuntimeIkFixtures.input(1f, 1f, 1.5f),
                    snapshot.persistentTargets().get("shared"));
            assertEquals(RuntimeIkFixtures.input(-1f, 1f, 1.5f),
                    snapshot.persistentChainOverrides().get("chainA"));
            assertEquals(Map.of("chainA", Boolean.TRUE, "chainB", Boolean.FALSE),
                    snapshot.chainEnabled());
            assertTrue(snapshot.lastCommittedCorrections().containsKey("aBase"), snapshot::toString);
            assertTrue(snapshot.lastCommittedCorrections().containsKey("aArm"), snapshot::toString);
            assertFalse(snapshot.lastCommittedCorrections().containsKey("bBase"),
                    "the disabled chain must not contribute committed corrections");
        } finally {
            runtime.close();
        }
    }

    @Test
    void frameInputsAreNeverPartOfTheSnapshot() {
        RuntimeIkFixtures.BentRig bent = RuntimeIkFixtures.bentRig();
        BoundIkRig rig = IkRuntimeFixtures.bindExternal(bent);
        IkRuntime runtime = IkRuntime.create(rig, IkSolverRegistry.defaults());
        try {
            assertTrue(runtime.setFrameTarget("goalTarget", RuntimeIkFixtures.input(0f, 1f, 2.8f)));
            assertTrue(runtime.setFrameChainTarget("support", RuntimeIkFixtures.input(-1f, 1f, 1.5f)));
            IkRuntimeSnapshot snapshot = runtime.snapshot();
            assertTrue(snapshot.persistentTargets().isEmpty());
            assertTrue(snapshot.persistentChainOverrides().isEmpty());
            assertTrue(snapshot.lastCommittedCorrections().isEmpty());
        } finally {
            runtime.close();
        }
    }

    @Test
    void snapshotIsIndependentOfLaterRuntimeMutations() {
        RuntimeIkFixtures.BentRig bent = RuntimeIkFixtures.bentRig();
        BoundIkRig rig = IkRuntimeFixtures.bindExternal(bent);
        IkRuntime runtime = IkRuntime.create(rig, IkSolverRegistry.defaults());
        try {
            assertTrue(runtime.setTarget("goalTarget", RuntimeIkFixtures.input(1f, 1f, 1.5f)));
            IkRuntimeSnapshot snapshot = runtime.snapshot();

            assertTrue(runtime.setTarget("goalTarget", RuntimeIkFixtures.input(-1f, 1f, 1.5f)));
            assertTrue(runtime.setChainEnabled("support", false));
            assertEquals(RuntimeIkFixtures.input(1f, 1f, 1.5f),
                    snapshot.persistentTargets().get("goalTarget"));
            assertEquals(Map.of("support", Boolean.TRUE), snapshot.chainEnabled());
        } finally {
            runtime.close();
        }
    }

    @Test
    void prefixedChainIdsAreSnapshottedWhileTargetIdsStayOriginal() {
        RuntimeIkFixtures.BentRig bent = RuntimeIkFixtures.bentRig();
        IkBindResult bound = IkRigBinder.bind(RuntimeIkFixtures.externalAsset("lattice:caliko"),
                bent.skeleton(), bent.bindings(), new IkBindOptions("p:"));
        assertTrue(bound.isSuccess(), () -> String.valueOf(bound.diagnostics()));
        IkRuntime runtime = IkRuntime.create(bound.rig().orElseThrow(), IkSolverRegistry.defaults());
        try {
            assertTrue(runtime.setTarget("goalTarget", RuntimeIkFixtures.input(1f, 1f, 1.5f)));
            assertTrue(runtime.setChainTarget("p:support", RuntimeIkFixtures.input(-1f, 1f, 1.5f)));
            IkRuntimeSnapshot snapshot = runtime.snapshot();
            assertEquals(Map.of("p:support", Boolean.TRUE), snapshot.chainEnabled());
            assertTrue(snapshot.persistentChainOverrides().containsKey("p:support"));
            assertFalse(snapshot.persistentChainOverrides().containsKey("support"));
            assertTrue(snapshot.persistentTargets().containsKey("goalTarget"));
        } finally {
            runtime.close();
        }
    }

    @Test
    void snapshotAndRestoreAreRejectedAfterClose() {
        RuntimeIkFixtures.BentRig bent = RuntimeIkFixtures.bentRig();
        BoundIkRig rig = IkRuntimeFixtures.bindExternal(bent);
        IkRuntime runtime = IkRuntime.create(rig, IkSolverRegistry.defaults());
        IkRuntimeSnapshot snapshot = runtime.snapshot();
        RuntimeIkFixtures.TestPose pose = new RuntimeIkFixtures.TestPose(bent.skeleton());
        runtime.close();
        assertThrows(IllegalStateException.class, runtime::snapshot);
        assertThrows(IllegalStateException.class, () -> runtime.restore(snapshot, pose));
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
