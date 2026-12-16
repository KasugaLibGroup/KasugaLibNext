package cn.kycraft.lattice.rendering.models.uml.dynamic.ik.runtime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Set;

import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.IkRuntime;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.IkSolveStatus;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.binding.BoundIkChain;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.binding.IkBindResult;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.binding.IkRigBinder;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.solver.CalikoPositionSolverProvider;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.solver.IkCapability;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.solver.IkPoseAccess;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.solver.IkPoseWriter;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.solver.IkSolveAttempt;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.solver.IkSolveRequest;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.solver.IkSolver;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.solver.IkSolverProvider;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.solver.IkSolverRegistry;

class IkRuntimeFreezeTest {

    private static final class SideEffectProvider implements IkSolverProvider {

        private final CalikoPositionSolverProvider delegate = new CalikoPositionSolverProvider();
        private final Runnable effect;

        SideEffectProvider(Runnable effect) {
            this.effect = effect;
        }

        @Override
        public String id() {
            return "test:sideeffect";
        }

        @Override
        public Set<IkCapability> capabilities() {
            return Set.of(IkCapability.POSITION, IkCapability.FREE_ROTATION, IkCapability.LEGACY_EULER);
        }

        @Override
        public IkSolver create(BoundIkChain chain) {
            IkSolver inner = delegate.create(chain);
            return new IkSolver() {
                @Override
                public IkSolveAttempt solve(IkSolveRequest request, IkPoseAccess pose, IkPoseWriter candidate) {
                    effect.run();
                    return inner.solve(request, pose, candidate);
                }

                @Override
                public void close() {
                    inner.close();
                }
            };
        }
    }

    @Test
    void targetMutationDuringBackendSolveCannotChangeTheCurrentBatch() {
        RuntimeIkFixtures.BentRig bent = RuntimeIkFixtures.bentRig();
        IkRuntime[] holder = new IkRuntime[1];
        SideEffectProvider provider = new SideEffectProvider(() -> {
            if (holder[0] != null) {
                holder[0].setTarget("goalTarget", RuntimeIkFixtures.input(-1f, 1f, 1.5f));
            }
        });
        IkSolverRegistry registry = IkSolverRegistry.empty().with(provider);
        IkBindResult bound = IkRigBinder.bind(RuntimeIkFixtures.externalAsset(provider.id()),
                bent.skeleton(), bent.bindings(), cn.kycraft.lattice.rendering.models.uml.dynamic.ik.binding.IkBindOptions.defaults(),
                registry);
        assertTrue(bound.isSuccess(), () -> String.valueOf(bound.diagnostics()));
        RuntimeIkFixtures.TestPose pose = new RuntimeIkFixtures.TestPose(bent.skeleton());
        IkRuntime runtime = IkRuntime.create(bound.rig().orElseThrow(), registry);
        holder[0] = runtime;
        try {
            assertTrue(runtime.setTarget("goalTarget", RuntimeIkFixtures.input(1f, 1f, 1.5f)));
            assertEquals(IkSolveStatus.SATISFIED,
                    runtime.evaluate(pose).results().get("support").status());
            assertTrue(pose.absolutePosition(bent.tip()).distance(new Vector3f(1f, 1f, 1.5f)) <= 0.02f,
                    "the frozen target must win for the in-flight batch");

            assertEquals(IkSolveStatus.SATISFIED,
                    runtime.evaluate(pose).results().get("support").status());
            assertTrue(pose.absolutePosition(bent.tip()).distance(new Vector3f(-1f, 1f, 1.5f)) <= 0.02f,
                    "the next batch uses the newly written persistent target");
        } finally {
            runtime.close();
        }
    }
}
