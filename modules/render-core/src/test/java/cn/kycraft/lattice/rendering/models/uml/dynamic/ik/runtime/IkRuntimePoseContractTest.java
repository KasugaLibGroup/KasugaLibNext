package cn.kycraft.lattice.rendering.models.uml.dynamic.ik.runtime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.IkPoseDisposition;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.IkRuntime;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.IkSolveResult;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.IkSolveStatus;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.binding.IkBindResult;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.binding.IkRigBinder;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.codec.IkDiagnostic;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.solver.IkPoseAccess;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.solver.IkPoseWriter;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.solver.IkSolverRegistry;
import cn.kycraft.lattice.rendering.models.uml.math.Transform;
import cn.kycraft.lattice.rendering.models.uml.structure.skeleton.Bone;

class IkRuntimePoseContractTest {

    private static final class ReadOnlyPose implements IkPoseAccess {

        private final IkPoseAccess delegate;

        ReadOnlyPose(IkPoseAccess delegate) {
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

    private static IkRuntime runtime(RuntimeIkFixtures.BentRig bent) {
        IkBindResult bound = IkRigBinder.bind(RuntimeIkFixtures.externalAsset("lattice:caliko"),
                bent.skeleton(), bent.bindings());
        assertTrue(bound.isSuccess(), () -> String.valueOf(bound.diagnostics()));
        return IkRuntime.create(bound.rig().orElseThrow(), IkSolverRegistry.defaults());
    }

    @Test
    void singleArgumentEvaluationRequiresAWritableHostPose() {
        RuntimeIkFixtures.BentRig bent = RuntimeIkFixtures.bentRig();
        RuntimeIkFixtures.TestPose pose = new RuntimeIkFixtures.TestPose(bent.skeleton());
        IkRuntime runtime = runtime(bent);
        try {
            assertTrue(runtime.setTarget("goalTarget", RuntimeIkFixtures.input(1f, 1f, 1.5f)));
            assertThrows(IllegalArgumentException.class,
                    () -> runtime.evaluate(new ReadOnlyPose(pose)));
        } finally {
            runtime.close();
        }
    }

    @Test
    void twoArgumentEvaluationReadsOnePoseAndWritesOnlyTheOutput() {
        RuntimeIkFixtures.BentRig bent = RuntimeIkFixtures.bentRig();
        RuntimeIkFixtures.TestPose input = new RuntimeIkFixtures.TestPose(bent.skeleton());
        RuntimeIkFixtures.TestPose output = new RuntimeIkFixtures.TestPose(bent.skeleton());
        IkRuntime runtime = runtime(bent);
        try {
            assertTrue(runtime.setTarget("goalTarget", RuntimeIkFixtures.input(1f, 1f, 1.5f)));
            IkSolveResult result = runtime.evaluate(new ReadOnlyPose(input), output)
                    .results().get("support");
            assertEquals(IkSolveStatus.SATISFIED, result.status());
            assertEquals(0, input.correctionWrites(), "the read-only input pose must not be written");
            assertTrue(input.correctionCopy(bent.arm()).isIdentity());
            assertTrue(output.correctionCopy(bent.arm()).transform().isFinite());
            assertTrue(output.absolutePosition(bent.tip()).distance(
                    new org.joml.Vector3f(1f, 1f, 1.5f)) <= 0.02f);
        } finally {
            runtime.close();
        }
    }

    @Test
    void outputWriterFailureIsIsolatedWithDiagnostics() {
        RuntimeIkFixtures.BentRig bent = RuntimeIkFixtures.bentRig();
        RuntimeIkFixtures.TestPose input = new RuntimeIkFixtures.TestPose(bent.skeleton());
        IkPoseWriter failing = new IkPoseWriter() {
            @Override
            public void setCorrection(Bone bone, Transform correction) {
                throw new IllegalStateException("scripted host refusal");
            }

            @Override
            public void refreshFrom(Bone driver) {
                throw new IllegalStateException("scripted host refusal");
            }
        };
        IkRuntime runtime = runtime(bent);
        try {
            assertTrue(runtime.setTarget("goalTarget", RuntimeIkFixtures.input(1f, 1f, 1.5f)));
            IkSolveResult result = runtime.evaluate(new ReadOnlyPose(input), failing)
                    .results().get("support");
            assertEquals(IkSolveStatus.BACKEND_ERROR, result.status());
            assertEquals(IkPoseDisposition.OUTPUT_UNCERTAIN, result.poseDisposition());
            assertTrue(result.positionResidualBlocks().isEmpty());
            assertTrue(result.diagnostics().stream().anyMatch(diagnostic ->
                    diagnostic.code() == IkDiagnostic.Code.OUTPUT_WRITE_FAILURE));
        } finally {
            runtime.close();
        }
    }
}
