package cn.kycraft.lattice.rendering.models.uml.dynamic.ik.solver;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.EnumSet;
import java.util.Set;

import org.junit.jupiter.api.Test;

import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.binding.BoundIkChain;

class IkSolverRegistryTest {

    private static IkSolverProvider provider(String id, Set<IkCapability> capabilities) {
        return new IkSolverProvider() {
            @Override
            public String id() {
                return id;
            }

            @Override
            public Set<IkCapability> capabilities() {
                return capabilities;
            }

            @Override
            public IkSolver create(BoundIkChain chain) {
                throw new UnsupportedOperationException("not used");
            }
        };
    }

    @Test
    void defaultsRegisterCalikoPositionProvider() {
        IkSolverRegistry registry = IkSolverRegistry.defaults();
        assertTrue(registry.find("lattice:caliko").isPresent());
        Set<IkCapability> capabilities = registry.capabilitiesOf("lattice:caliko").orElseThrow();
        assertTrue(capabilities.contains(IkCapability.POSITION));
        assertTrue(capabilities.contains(IkCapability.FREE_ROTATION));
        assertTrue(capabilities.contains(IkCapability.LEGACY_EULER));
        assertFalse(capabilities.contains(IkCapability.COUPLED_POSE));
    }

    @Test
    void duplicateAlgorithmIdIsRejected() {
        IkSolverRegistry registry = IkSolverRegistry.empty()
                .with(provider("test:one", Set.of(IkCapability.POSITION)));
        assertThrows(IllegalArgumentException.class,
                () -> registry.with(provider("test:one", Set.of(IkCapability.HINGE))));
    }

    @Test
    void withReturnsNewRegistryAndLeavesOriginalUntouched() {
        IkSolverRegistry base = IkSolverRegistry.empty();
        IkSolverRegistry extended = base.with(provider("test:one", Set.of(IkCapability.POSITION)));
        assertTrue(base.find("test:one").isEmpty());
        assertTrue(extended.find("test:one").isPresent());
        assertEquals(Set.of("test:one"), extended.ids());
    }

    @Test
    void capabilitiesAreSnapshottedAtRegistrationAndExposedImmutably() {
        EnumSet<IkCapability> mutable = EnumSet.of(IkCapability.POSITION);
        IkSolverRegistry registry = IkSolverRegistry.empty().with(provider("test:one", mutable));
        mutable.add(IkCapability.HINGE);

        Set<IkCapability> snapshot = registry.capabilitiesOf("test:one").orElseThrow();
        assertFalse(snapshot.contains(IkCapability.HINGE),
                "mutating the provider set after registration must not change a prior bind");
        assertThrows(UnsupportedOperationException.class, () -> snapshot.add(IkCapability.ROTOR));
    }

    @Test
    void unknownIdsAreEmpty() {
        IkSolverRegistry registry = IkSolverRegistry.defaults();
        assertTrue(registry.find("missing").isEmpty());
        assertTrue(registry.capabilitiesOf("missing").isEmpty());
    }
}
