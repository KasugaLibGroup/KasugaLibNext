package cn.kycraft.lattice.rendering.models.uml.dynamic.ik.runtime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Map;

import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.IkPose;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.IkRuntime;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.IkRuntimeSnapshot;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.IkSolveResult;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.binding.BoundIkRig;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.binding.IkBindResult;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.binding.IkRigBinder;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.solver.IkPoseAccess;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.solver.IkSolverRegistry;
import cn.kycraft.lattice.rendering.models.uml.math.Transform;
import cn.kycraft.lattice.rendering.models.uml.structure.skeleton.Bone;

/** P3 slice 7: every snapshot validation failure is atomic and leaves no partial restore. */
class IkRuntimeSnapshotRejectionTest {

    private static final class Fixture {
        final RuntimeIkFixtures.BentRig bent = RuntimeIkFixtures.bentRig();
        final BoundIkRig rig;
        final RuntimeIkFixtures.TestPose pose;
        final IkRuntime runtime;
        final IkRuntimeSnapshot before;
        final Map<String, IkSolveResult> beforeResults;
        final Transform baseCorrection;
        final Transform armCorrection;

        Fixture() {
            IkBindResult bound = IkRigBinder.bind(RuntimeIkFixtures.externalAsset("lattice:caliko"),
                    bent.skeleton(), bent.bindings());
            assertTrue(bound.isSuccess(), () -> String.valueOf(bound.diagnostics()));
            rig = bound.rig().orElseThrow();
            pose = new RuntimeIkFixtures.TestPose(bent.skeleton());
            runtime = IkRuntime.create(rig, IkSolverRegistry.defaults());
            assertTrue(runtime.setTarget("goalTarget", RuntimeIkFixtures.input(1f, 1f, 1.5f)));
            assertTrue(runtime.setChainTarget("support", RuntimeIkFixtures.input(-1f, 1f, 1.5f)));
            assertTrue(runtime.setFrameTarget("goalTarget", RuntimeIkFixtures.input(0f, 1f, 2.8f)));
            assertTrue(runtime.setFrameChainTarget("support", RuntimeIkFixtures.input(0f, 2f, 1.7f)));
            runtime.evaluate(pose);
            before = runtime.snapshot();
            beforeResults = runtime.results();
            baseCorrection = pose.correctionCopy(bent.base());
            armCorrection = pose.correctionCopy(bent.arm());
        }

        void assertUntouched() {
            assertEquals(before, runtime.snapshot(), "persistent inputs, enables and history must not change");
            assertSame(beforeResults, runtime.results(), "results must not be replaced by a rejected restore");
            assertEquals(baseCorrection, pose.correctionCopy(bent.base()));
            assertEquals(armCorrection, pose.correctionCopy(bent.arm()));
        }

        void close() {
            runtime.close();
        }
    }

    private static IkRuntimeSnapshot snapshot(Map<String, cn.kycraft.lattice.rendering.models.uml.dynamic.ik.IkTargetInput> targets,
            Map<String, cn.kycraft.lattice.rendering.models.uml.dynamic.ik.IkTargetInput> overrides,
            Map<String, Boolean> enabled, Map<String, IkPose> corrections) {
        return new IkRuntimeSnapshot(1, targets, overrides, enabled, corrections);
    }

    private static Map<String, Boolean> enabled() {
        return Map.of("support", Boolean.TRUE);
    }

    @Test
    void unknownTargetChainAndRoleAreRejectedAtomically() {
        Fixture fixture = new Fixture();
        try {
            assertThrows(IllegalArgumentException.class, () -> fixture.runtime.restore(
                    snapshot(Map.of("ghost", RuntimeIkFixtures.input(1f, 0f, 0f)),
                            Map.of(), enabled(), Map.of()), fixture.pose));
            fixture.assertUntouched();

            assertThrows(IllegalArgumentException.class, () -> fixture.runtime.restore(
                    snapshot(Map.of(), Map.of("ghost", RuntimeIkFixtures.input(1f, 0f, 0f)),
                            enabled(), Map.of()), fixture.pose));
            fixture.assertUntouched();

            assertThrows(IllegalArgumentException.class, () -> fixture.runtime.restore(
                    snapshot(Map.of(), Map.of(), enabled(),
                            Map.of("ghost", new IkPose(new Vector3f(), new org.joml.Quaternionf()))),
                    fixture.pose));
            fixture.assertUntouched();
        } finally {
            fixture.close();
        }
    }

    @Test
    void chainEnabledMustCoverEveryChainExactly() {
        Fixture fixture = new Fixture();
        try {
            assertThrows(IllegalArgumentException.class, () -> fixture.runtime.restore(
                    snapshot(Map.of(), Map.of(), Map.of(), Map.of()), fixture.pose));
            fixture.assertUntouched();

            assertThrows(IllegalArgumentException.class, () -> fixture.runtime.restore(
                    snapshot(Map.of(), Map.of(),
                            Map.of("support", true, "ghost", true), Map.of()), fixture.pose));
            fixture.assertUntouched();
        } finally {
            fixture.close();
        }
    }

    @Test
    void unsupportedMaskForTargetAndOverrideAreRejectedAtomically() {
        Fixture fixture = new Fixture();
        try {
            assertThrows(IllegalArgumentException.class, () -> fixture.runtime.restore(
                    snapshot(Map.of("goalTarget", RuntimeIkFixtures.partialInput(1f, 0f, 0f)),
                            Map.of(), enabled(), Map.of()), fixture.pose));
            fixture.assertUntouched();

            assertThrows(IllegalArgumentException.class, () -> fixture.runtime.restore(
                    snapshot(Map.of(), Map.of("support", RuntimeIkFixtures.partialInput(1f, 0f, 0f)),
                            enabled(), Map.of()), fixture.pose));
            fixture.assertUntouched();
        } finally {
            fixture.close();
        }
    }

    @Test
    void nullArgumentsAndNonWritablePoseAreRejectedBeforeAnyMutation() {
        Fixture fixture = new Fixture();
        try {
            IkRuntimeSnapshot valid = snapshot(Map.of("goalTarget", RuntimeIkFixtures.input(1f, 1f, 1.5f)),
                    Map.of(), enabled(), Map.of());
            assertThrows(IllegalArgumentException.class,
                    () -> fixture.runtime.restore(null, fixture.pose));
            fixture.assertUntouched();

            assertThrows(IllegalArgumentException.class,
                    () -> fixture.runtime.restore(valid, null));
            fixture.assertUntouched();

            assertThrows(IllegalArgumentException.class,
                    () -> fixture.runtime.restore(valid, fixture.pose, null));
            fixture.assertUntouched();

            IkPoseAccess readOnly = new ReadOnlyPose(fixture.pose);
            assertThrows(IllegalArgumentException.class,
                    () -> fixture.runtime.restore(valid, readOnly));
            fixture.assertUntouched();
        } finally {
            fixture.close();
        }
    }

    @Test
    void rejectedRestoreLeavesActiveFrameInputsWorking() {
        Fixture fixture = new Fixture();
        try {
            assertThrows(IllegalArgumentException.class, () -> fixture.runtime.restore(
                    snapshot(Map.of(), Map.of(), Map.of(), Map.of()), fixture.pose));
            IkSolveResult result = fixture.runtime.evaluate(fixture.pose).result("support").orElseThrow();
            assertEquals(0f, fixture.pose.absolutePosition(fixture.bent.tip())
                    .distance(new Vector3f(0f, 2f, 1.7f)), 0.02f,
                    "the frame chain override must still drive the next evaluation: " + result);
        } finally {
            fixture.close();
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
}
