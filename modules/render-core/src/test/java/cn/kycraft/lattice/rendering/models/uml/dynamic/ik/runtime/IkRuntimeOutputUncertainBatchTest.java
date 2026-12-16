package cn.kycraft.lattice.rendering.models.uml.dynamic.ik.runtime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

import org.joml.Quaternionf;
import org.junit.jupiter.api.Test;

import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.IkPoseDisposition;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.IkRuntime;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.IkSolveResult;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.IkSolveStatus;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.binding.BoundIkChain;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.binding.IkBindOptions;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.binding.IkBindResult;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.binding.IkRigBinder;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.codec.IkDiagnostic;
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

class IkRuntimeOutputUncertainBatchTest {

    @Test
    void uncertainOutputStopsLaterChainsInsteadOfSolvingFromStaleWorkingState() {
        RuntimeIkFixtures.TwoChainRig two = RuntimeIkFixtures.twoChainRig();
        AtomicInteger chainBCalls = new AtomicInteger();
        IkSolverProvider provider = new IkSolverProvider() {
            @Override
            public String id() {
                return "test:uncertain";
            }

            @Override
            public Set<IkCapability> capabilities() {
                return Set.of(IkCapability.POSITION, IkCapability.FREE_ROTATION, IkCapability.LEGACY_EULER);
            }

            @Override
            public IkSolver create(BoundIkChain chain) {
                if (chain.id().equals("chainA")) {
                    return new IkSolver() {
                        @Override
                        public IkSolveAttempt solve(IkSolveRequest request, IkPoseAccess pose,
                                IkPoseWriter candidate) {
                            candidate.setCorrection(two.aBase(),
                                    new Transform().mul(new Quaternionf().rotateY((float) Math.PI / 2f)));
                            return IkSolveAttempt.of(IkSolveStatus.SATISFIED);
                        }

                        @Override
                        public void close() {
                        }
                    };
                }
                return new IkSolver() {
                    @Override
                    public IkSolveAttempt solve(IkSolveRequest request, IkPoseAccess pose,
                            IkPoseWriter candidate) {
                        chainBCalls.incrementAndGet();
                        return IkSolveAttempt.of(IkSolveStatus.UNSUPPORTED);
                    }

                    @Override
                    public void close() {
                    }
                };
            }
        };
        IkSolverRegistry registry = IkSolverRegistry.empty().with(provider);
        IkBindResult bound = IkRigBinder.bind(RuntimeIkFixtures.twoChainExternalAsset(provider.id()),
                two.skeleton(), two.bindings(), IkBindOptions.defaults(), registry);
        assertTrue(bound.isSuccess(), () -> String.valueOf(bound.diagnostics()));
        RuntimeIkFixtures.TestPose pose = new RuntimeIkFixtures.TestPose(two.skeleton());
        IkRuntime runtime = IkRuntime.create(bound.rig().orElseThrow(), registry);
        try {
            assertTrue(runtime.setTarget("shared", RuntimeIkFixtures.input(2f, 1f, 0f)));
            var results = runtime.evaluate(pose, new RefusingWriter()).results();

            IkSolveResult a = results.get("chainA");
            assertEquals(IkSolveStatus.BACKEND_ERROR, a.status());
            assertEquals(IkPoseDisposition.OUTPUT_UNCERTAIN, a.poseDisposition());

            IkSolveResult b = results.get("chainB");
            assertEquals(0, chainBCalls.get(), "later solvers must not run after an uncertain output");
            assertEquals(IkSolveStatus.BACKEND_ERROR, b.status());
            assertEquals(IkPoseDisposition.OUTPUT_UNCERTAIN, b.poseDisposition());
            assertTrue(b.positionResidualBlocks().isEmpty());
            assertTrue(b.orientationResidualRadians().isEmpty());
            assertTrue(b.diagnostics().stream().anyMatch(diagnostic ->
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
