package cn.kycraft.lattice.rendering.models.uml.dynamic.ik;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

class IkChainDefinitionTest {

    private static final List<JointDefinition> LINKS =
            List.of(IkTestFixtures.freeLink("base"), IkTestFixtures.freeLink("arm"));

    private static ChainDefinition chain(String id, String root, List<JointDefinition> links,
            String effectorRole, String targetId) {
        return new ChainDefinition(id, root, links, effectorRole, null, null, targetId, null, null, null);
    }

    @Test
    void defaultsEffectorOffsetSolverAndPolicies() {
        ChainDefinition chain = chain("support", "base", LINKS, "tip", "goal_target");
        assertEquals(0f, chain.effectorOffset().position().x, 0f);
        assertEquals(1f, chain.effectorOffset().orientation().w, 0f);
        assertEquals("lattice:caliko", chain.solver().algorithm());
        assertEquals(FailurePolicy.KEEP_LAST_VALID, chain.failurePolicy());
        assertEquals(PosePolicy.COMPOSE, chain.posePolicy());
        assertNull(chain.terminalJoint());
    }

    @Test
    void explicitOverridesArePreserved() {
        SolverSettings dls = IkTestFixtures.dls();
        ChainDefinition chain = new ChainDefinition("support", "base", LINKS, "tip",
                IkTestFixtures.pose(0.1f, 0.2f, 0.3f), IkTestFixtures.freeLink("tip"), "goal_target", dls,
                FailurePolicy.LEGACY_BEST_FINITE, PosePolicy.LEGACY_REPLACE_LOCAL);
        assertEquals(0.1f, chain.effectorOffset().position().x, 0f);
        assertEquals("lattice:dls", chain.solver().algorithm());
        assertEquals(FailurePolicy.LEGACY_BEST_FINITE, chain.failurePolicy());
        assertEquals(PosePolicy.LEGACY_REPLACE_LOCAL, chain.posePolicy());
        assertEquals("tip", chain.terminalJoint().role());
    }

    @Test
    void rejectsBlankOrNullIdentifiers() {
        assertThrows(IllegalArgumentException.class, () -> chain(null, "base", LINKS, "tip", "goal_target"));
        assertThrows(IllegalArgumentException.class, () -> chain(" ", "base", LINKS, "tip", "goal_target"));
        assertThrows(IllegalArgumentException.class, () -> chain("support", null, LINKS, "tip", "goal_target"));
        assertThrows(IllegalArgumentException.class, () -> chain("support", "", LINKS, "tip", "goal_target"));
        assertThrows(IllegalArgumentException.class, () -> chain("support", "base", LINKS, null, "goal_target"));
        assertThrows(IllegalArgumentException.class, () -> chain("support", "base", LINKS, " ", "goal_target"));
        assertThrows(IllegalArgumentException.class, () -> chain("support", "base", LINKS, "tip", null));
        assertThrows(IllegalArgumentException.class, () -> chain("support", "base", LINKS, "tip", "\t"));
    }

    @Test
    void rejectsNullOrEmptyOrNullElementLinks() {
        assertThrows(IllegalArgumentException.class, () -> chain("support", "base", null, "tip", "goal_target"));
        assertThrows(IllegalArgumentException.class, () -> chain("support", "base", List.of(), "tip", "goal_target"));
        List<JointDefinition> withNull = new ArrayList<>();
        withNull.add(IkTestFixtures.freeLink("base"));
        withNull.add(null);
        assertThrows(IllegalArgumentException.class, () -> chain("support", "base", withNull, "tip", "goal_target"));
    }

    @Test
    void rejectsDuplicateLinkRolesWithinOneChain() {
        List<JointDefinition> duplicated = List.of(
                IkTestFixtures.freeLink("base"), IkTestFixtures.freeLink("base"));
        assertThrows(IllegalArgumentException.class, () -> chain("support", "base", duplicated, "tip", "goal_target"));
    }

    @Test
    void defensivelyCopiesLinks() {
        List<JointDefinition> links = new ArrayList<>(List.of(
                IkTestFixtures.freeLink("base"), IkTestFixtures.freeLink("arm")));
        ChainDefinition chain = chain("support", "base", links, "tip", "goal_target");
        links.clear();
        assertEquals(2, chain.links().size());
        assertThrows(UnsupportedOperationException.class, () -> chain.links().clear());
    }
}
