package cn.kycraft.lattice.rendering.models.uml.dynamic.ik.runtime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Set;

import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.IkPoseDisposition;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.IkRuntime;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.IkSolveResult;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.IkSolveStatus;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.binding.BoundIkChain;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.binding.IkBindOptions;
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

class IkRuntimeCrossChainIsolationTest {

    private enum FailureMode {
        BACKEND_ERROR,
        UNSUPPORTED
    }

    private static final Set<IkCapability> CAPS = Set.of(
            IkCapability.POSITION, IkCapability.FREE_ROTATION, IkCapability.LEGACY_EULER);

    /**
     * chainA writes a valid but foreign correction into chainB's base, then fails. chainB records
     * the correction it actually receives and returns UNSUPPORTED so the recorder is observable.
     */
    private static final class CrossChainProvider implements IkSolverProvider {

        private final Bone victim;
        private final Bone own;
        private final FailureMode failureMode;
        final Transform[] seenChainACorrection = new Transform[1];
        final Transform[] seenVictimCorrection = new Transform[1];

        CrossChainProvider(Bone victim, Bone own, FailureMode failureMode) {
            this.victim = victim;
            this.own = own;
            this.failureMode = failureMode;
        }

        @Override
        public String id() {
            return "test:cross";
        }

        @Override
        public Set<IkCapability> capabilities() {
            return CAPS;
        }

        @Override
        public IkSolver create(BoundIkChain chain) {
            if (chain.id().equals("chainA")) {
                return new IkSolver() {
                    @Override
                    public IkSolveAttempt solve(IkSolveRequest request, IkPoseAccess pose,
                            IkPoseWriter candidate) {
                        candidate.setCorrection(victim,
                                new Transform().mul(new Quaternionf().rotateY(0.7f)));
                        if (failureMode == FailureMode.BACKEND_ERROR) {
                            return IkSolveAttempt.of(IkSolveStatus.BACKEND_ERROR);
                        }
                        return IkSolveAttempt.of(IkSolveStatus.UNSUPPORTED);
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
                    seenChainACorrection[0] = pose.readCorrection(own, new Transform());
                    seenVictimCorrection[0] = pose.readCorrection(victim, new Transform());
                    return IkSolveAttempt.of(IkSolveStatus.UNSUPPORTED);
                }

                @Override
                public void close() {
                }
            };
        }
    }

    private static IkRuntime runtime(RuntimeIkFixtures.TwoChainRig two, CrossChainProvider provider) {
        IkSolverRegistry registry = IkSolverRegistry.empty().with(provider);
        IkBindResult bound = IkRigBinder.bind(RuntimeIkFixtures.twoChainExternalAsset(provider.id()),
                two.skeleton(), two.bindings(), IkBindOptions.defaults(), registry);
        assertTrue(bound.isSuccess(), () -> String.valueOf(bound.diagnostics()));
        return IkRuntime.create(bound.rig().orElseThrow(), registry);
    }

    @Test
    void backendErrorOnChainADoesNotLeakItsForeignWriteIntoChainB() {
        RuntimeIkFixtures.TwoChainRig two = RuntimeIkFixtures.twoChainRig();
        CrossChainProvider provider = new CrossChainProvider(two.bBase(), two.aBase(),
                FailureMode.BACKEND_ERROR);
        RuntimeIkFixtures.TestPose pose = new RuntimeIkFixtures.TestPose(two.skeleton());
        IkRuntime runtime = runtime(two, provider);
        try {
            assertTrue(runtime.setTarget("shared", RuntimeIkFixtures.input(1f, 1f, 1.5f)));
            IkSolveResult a = runtime.evaluate(pose).results().get("chainA");
            assertEquals(IkSolveStatus.BACKEND_ERROR, a.status());
            assertTrue(provider.seenChainACorrection[0].isIdentity(),
                    "chain B must start from the last accepted chain A state");
            assertTrue(provider.seenVictimCorrection[0].isIdentity(),
                    "chain A's foreign write into chain B must not survive");
        } finally {
            runtime.close();
        }
    }

    @Test
    void unsupportedChainAWriteDoesNotLeakIntoChainB() {
        RuntimeIkFixtures.TwoChainRig two = RuntimeIkFixtures.twoChainRig();
        CrossChainProvider provider = new CrossChainProvider(two.bBase(), two.aBase(),
                FailureMode.UNSUPPORTED);
        RuntimeIkFixtures.TestPose pose = new RuntimeIkFixtures.TestPose(two.skeleton());
        IkRuntime runtime = runtime(two, provider);
        try {
            assertTrue(runtime.setTarget("shared", RuntimeIkFixtures.input(1f, 1f, 1.5f)));
            IkSolveResult a = runtime.evaluate(pose).results().get("chainA");
            assertEquals(IkSolveStatus.UNSUPPORTED, a.status());
            assertTrue(provider.seenChainACorrection[0].isIdentity());
            assertTrue(provider.seenVictimCorrection[0].isIdentity());
        } finally {
            runtime.close();
        }
    }

    @Test
    void failedChainACommitDoesNotLeaveCandidateWritesForChainB() {
        RuntimeIkFixtures.TwoChainRig two = RuntimeIkFixtures.twoChainRig();
        Transform[] seenByB = new Transform[1];
        // chainA writes a valid own-bone correction and claims SATISFIED for target (2,1,0).
        IkSolverProvider provider = new IkSolverProvider() {
            @Override
            public String id() {
                return "test:commitfail";
            }

            @Override
            public Set<IkCapability> capabilities() {
                return CAPS;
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
                        seenByB[0] = pose.readCorrection(two.aBase(), new Transform());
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
        FailOnceWriter writer = new FailOnceWriter(pose);
        IkRuntime runtime = IkRuntime.create(bound.rig().orElseThrow(), registry);
        try {
            // A tip after rotating aBase by +90deg about Y: (0,0,2)->(2,0,0), tip offset (0,1,0)->(0,1,0).
            assertTrue(runtime.setTarget("shared", RuntimeIkFixtures.input(2f, 1f, 0f)));
            IkSolveResult a = runtime.evaluate(writer, writer).results().get("chainA");
            assertEquals(IkSolveStatus.BACKEND_ERROR, a.status());
            assertEquals(IkPoseDisposition.UNCHANGED, a.poseDisposition());
            assertTrue(pose.correctionCopy(two.aBase()).isIdentity(),
                    "rollback must restore the prior host correction");
            assertTrue(seenByB[0].isIdentity(),
                    "chain B must not observe the discarded chain A candidate");
        } finally {
            runtime.close();
        }
    }

    @Test
    void chainBForeignWriteFailureKeepsChainBResidualConsistentWithHostPose() {
        RuntimeIkFixtures.TwoChainRig two = RuntimeIkFixtures.twoChainRig();
        IkSolverProvider provider = new IkSolverProvider() {
            private final cn.kycraft.lattice.rendering.models.uml.dynamic.ik.solver.CalikoPositionSolverProvider
                    caliko = new cn.kycraft.lattice.rendering.models.uml.dynamic.ik.solver.CalikoPositionSolverProvider();

            @Override
            public String id() {
                return "test:mixed";
            }

            @Override
            public Set<IkCapability> capabilities() {
                return CAPS;
            }

            @Override
            public IkSolver create(BoundIkChain chain) {
                if (chain.id().equals("chainB")) {
                    return caliko.create(chain);
                }
                return new IkSolver() {
                    @Override
                    public IkSolveAttempt solve(IkSolveRequest request, IkPoseAccess pose,
                            IkPoseWriter candidate) {
                        candidate.setCorrection(two.bBase(),
                                new Transform().mul(new Quaternionf().rotateY(1.1f)));
                        return IkSolveAttempt.of(IkSolveStatus.BACKEND_ERROR);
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
            assertTrue(runtime.setTarget("shared", RuntimeIkFixtures.input(1f, 1f, 1.5f)));
            IkSolveResult b = runtime.evaluate(pose).results().get("chainB");
            assertEquals(IkSolveStatus.SATISFIED, b.status());
            float actual = pose.absolutePosition(two.bTip())
                    .distance(new Vector3f(1f, 1f, 1.5f));
            assertTrue(b.positionResidualBlocks().isPresent());
            assertEquals(actual, b.positionResidualBlocks().getAsDouble(), 1.0e-3,
                    "chain B residual must match its actual host FK after chain A failed");
        } finally {
            runtime.close();
        }
    }

    static final class FailOnceWriter implements IkPoseWriter, IkPoseAccess {

        private final RuntimeIkFixtures.TestPose delegate;
        private boolean fired;

        FailOnceWriter(RuntimeIkFixtures.TestPose delegate) {
            this.delegate = delegate;
        }

        @Override
        public void setCorrection(Bone bone, Transform correction) {
            if (!fired) {
                fired = true;
                throw new IllegalStateException("scripted first-write failure");
            }
            delegate.setCorrection(bone, correction);
        }

        @Override
        public void refreshFrom(Bone driver) {
            delegate.refreshFrom(driver);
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
}
