package cn.kycraft.lattice.rendering.models.uml.dynamic.ik.runtime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.IkPoseDisposition;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.IkRuntime;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.IkSolveResult;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.IkSolveStatus;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.binding.BoundIkRig;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.binding.IkBindOptions;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.binding.IkBindResult;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.binding.IkRigBinder;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.codec.IkDiagnostic;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.solver.IkPoseWriter;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.solver.IkSolverRegistry;
import cn.kycraft.lattice.rendering.models.uml.math.Transform;
import cn.kycraft.lattice.rendering.models.uml.structure.skeleton.Bone;

class IkRuntimeOutputFailureTest {

    @Test
    void successfulRollbackReportsResidualOfRestoredHostPose() {
        RuntimeIkFixtures.OneLinkRig one = RuntimeIkFixtures.oneLinkRig();
        ScriptedSolvers.Provider provider = new ScriptedSolvers.Provider("test:scripted",
                ScriptedSolvers.POSITION_CAPS, () -> ScriptedSolvers.Mode.WRITE_VALID);
        IkBindResult bound = IkRigBinder.bind(RuntimeIkFixtures.oneLinkAsset(provider.id()),
                one.skeleton(), one.bindings(), IkBindOptions.defaults(),
                IkSolverRegistry.empty().with(provider));
        assertTrue(bound.isSuccess(), () -> String.valueOf(bound.diagnostics()));
        BoundIkRig rig = bound.rig().orElseThrow();
        RuntimeIkFixtures.TestPose pose = new RuntimeIkFixtures.TestPose(one.skeleton());
        IkRuntimeCrossChainIsolationTest.FailOnceWriter writer =
                new IkRuntimeCrossChainIsolationTest.FailOnceWriter(pose);
        IkRuntime runtime = IkRuntime.create(rig, IkSolverRegistry.empty().with(provider));
        try {
            assertTrue(runtime.setTarget("goalTarget", RuntimeIkFixtures.input(2f, 0f, 0f)));
            IkSolveResult result = runtime.evaluate(writer, writer).results().get("support");
            assertEquals(IkSolveStatus.BACKEND_ERROR, result.status());
            assertEquals(IkPoseDisposition.UNCHANGED, result.poseDisposition());
            assertTrue(pose.correctionCopy(one.base()).isIdentity());

            float actual = pose.absolutePosition(one.tip())
                    .distance(new org.joml.Vector3f(2f, 0f, 0f));
            assertTrue(result.positionResidualBlocks().isPresent());
            assertEquals(actual, result.positionResidualBlocks().getAsDouble(), 1.0e-3,
                    "the reported residual must describe the restored host pose, not the discarded candidate");
        } finally {
            runtime.close();
        }
    }

    @Test
    void refusedRollbackIsReportedAsOutputUncertainWithEmptyResiduals() {
        RuntimeIkFixtures.OneLinkRig one = RuntimeIkFixtures.oneLinkRig();
        ScriptedSolvers.Provider provider = new ScriptedSolvers.Provider("test:scripted",
                ScriptedSolvers.POSITION_CAPS, () -> ScriptedSolvers.Mode.WRITE_VALID);
        IkBindResult bound = IkRigBinder.bind(RuntimeIkFixtures.oneLinkAsset(provider.id()),
                one.skeleton(), one.bindings(), IkBindOptions.defaults(),
                IkSolverRegistry.empty().with(provider));
        assertTrue(bound.isSuccess(), () -> String.valueOf(bound.diagnostics()));
        RuntimeIkFixtures.TestPose input = new RuntimeIkFixtures.TestPose(one.skeleton());
        RefusingWriter failing = new RefusingWriter();
        IkRuntime runtime = IkRuntime.create(bound.rig().orElseThrow(),
                IkSolverRegistry.empty().with(provider));
        try {
            assertTrue(runtime.setTarget("goalTarget", RuntimeIkFixtures.input(2f, 0f, 0f)));
            IkSolveResult result = runtime.evaluate(input, failing).results().get("support");
            assertEquals(IkSolveStatus.BACKEND_ERROR, result.status());
            assertEquals(IkPoseDisposition.OUTPUT_UNCERTAIN, result.poseDisposition());
            assertTrue(result.positionResidualBlocks().isEmpty());
            assertTrue(result.orientationResidualRadians().isEmpty());
            assertTrue(result.diagnostics().stream().anyMatch(diagnostic ->
                    diagnostic.code() == IkDiagnostic.Code.OUTPUT_WRITE_FAILURE));
        } finally {
            runtime.close();
        }
    }

    private static final class RefusingWriter implements IkPoseWriter {
        @Override
        public void setCorrection(Bone bone, Transform correction) {
            throw new IllegalStateException("scripted refusal");
        }

        @Override
        public void refreshFrom(Bone driver) {
            throw new IllegalStateException("scripted refusal");
        }
    }
}
