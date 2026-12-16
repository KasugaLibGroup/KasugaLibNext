package cn.kycraft.lattice.rendering.models.uml.dynamic.ik.runtime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Set;

import org.junit.jupiter.api.Test;

import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.IkRuntime;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.binding.BoundIkChain;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.binding.BoundIkRig;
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

class IkRuntimeBindingIntegrationTest {

    private static IkSolverProvider terminalProvider() {
        return new IkSolverProvider() {
            @Override
            public String id() {
                return "test:terminal";
            }

            @Override
            public Set<IkCapability> capabilities() {
                return Set.of(IkCapability.POSITION, IkCapability.FREE_ROTATION,
                        IkCapability.TERMINAL_JOINT);
            }

            @Override
            public IkSolver create(BoundIkChain chain) {
                return new IkSolver() {
                    @Override
                    public IkSolveAttempt solve(IkSolveRequest request, IkPoseAccess pose, IkPoseWriter candidate) {
                        return IkSolveAttempt.of(cn.kycraft.lattice.rendering.models.uml.dynamic.ik.IkSolveStatus.UNSUPPORTED);
                    }

                    @Override
                    public void close() {
                    }
                };
            }
        };
    }

    @Test
    void terminalDriverConflictBecomesObservableWithTerminalCapableProvider() {
        RuntimeIkFixtures.TerminalConflictRig rig = RuntimeIkFixtures.terminalConflictRig();
        IkSolverRegistry registry = IkSolverRegistry.empty().with(terminalProvider());
        IkBindResult result = IkRigBinder.bind(RuntimeIkFixtures.terminalConflictAsset("test:terminal"),
                rig.skeleton(), rig.bindings(), IkBindOptions.defaults(), registry);

        assertEquals(false, result.isSuccess());
        assertTrue(result.diagnostics().stream()
                        .anyMatch(diagnostic -> diagnostic.code() == IkDiagnostic.Code.DRIVER_CONFLICT),
                () -> String.valueOf(result.diagnostics()));
    }

    @Test
    void defaultRegistryStillRejectsTerminalJointAtBind() {
        RuntimeIkFixtures.TerminalConflictRig rig = RuntimeIkFixtures.terminalConflictRig();
        IkBindResult result = IkRigBinder.bind(RuntimeIkFixtures.terminalConflictAsset("lattice:caliko"),
                rig.skeleton(), rig.bindings());

        assertEquals(false, result.isSuccess());
        assertTrue(result.diagnostics().stream()
                        .anyMatch(diagnostic -> diagnostic.code() == IkDiagnostic.Code.UNSUPPORTED),
                () -> String.valueOf(result.diagnostics()));
    }

    @Test
    void customProviderAcceptsHingeButCoreGateStillRejectsPrismatic() {
        IkSolverProvider provider = new IkSolverProvider() {
            @Override
            public String id() {
                return "test:truejoints";
            }

            @Override
            public Set<IkCapability> capabilities() {
                return Set.of(IkCapability.POSITION, IkCapability.FREE_ROTATION,
                        IkCapability.LEGACY_EULER, IkCapability.HINGE, IkCapability.PRISMATIC,
                        IkCapability.BIND_REFERENCE);
            }

            @Override
            public IkSolver create(BoundIkChain chain) {
                throw new UnsupportedOperationException("not used");
            }
        };
        IkSolverRegistry registry = IkSolverRegistry.empty().with(provider);

        RuntimeIkFixtures.BentRig hingeRig = RuntimeIkFixtures.bentRig();
        IkBindResult hinge = IkRigBinder.bind(
                RuntimeIkFixtures.legacyExternalAsset(RuntimeIkFixtures.hinge("arm"), provider.id()),
                hingeRig.skeleton(), hingeRig.bindings(), IkBindOptions.defaults(), registry);
        assertTrue(hinge.isSuccess(), () -> String.valueOf(hinge.diagnostics()));

        RuntimeIkFixtures.BentRig prismaticRig = RuntimeIkFixtures.bentRig();
        IkBindResult prismatic = IkRigBinder.bind(
                RuntimeIkFixtures.legacyExternalAsset(RuntimeIkFixtures.prismatic("arm"), provider.id()),
                prismaticRig.skeleton(), prismaticRig.bindings(), IkBindOptions.defaults(), registry);
        assertEquals(false, prismatic.isSuccess());
        assertTrue(prismatic.diagnostics().stream()
                        .anyMatch(diagnostic -> diagnostic.code() == IkDiagnostic.Code.UNSUPPORTED),
                () -> String.valueOf(prismatic.diagnostics()));
    }

    @Test
    void validDiamondBindsButRuntimeCreateRejectsGroupSolving() {
        RuntimeIkFixtures.TwoChainRig rig = RuntimeIkFixtures.diamondRig();
        IkBindResult result = IkRigBinder.bind(RuntimeIkFixtures.diamondAsset("lattice:caliko"),
                rig.skeleton(), rig.bindings());
        assertTrue(result.isSuccess(), () -> String.valueOf(result.diagnostics()));
        BoundIkRig bound = result.rig().orElseThrow();
        assertEquals(1, bound.definition().diamonds().size());

        assertThrows(UnsupportedOperationException.class,
                () -> IkRuntime.create(bound, IkSolverRegistry.defaults()));
    }
}
