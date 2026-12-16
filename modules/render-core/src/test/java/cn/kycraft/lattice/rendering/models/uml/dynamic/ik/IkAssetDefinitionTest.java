package cn.kycraft.lattice.rendering.models.uml.dynamic.ik;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class IkAssetDefinitionTest {

    @Test
    void minimalAssetExposesIdsAndRoles() {
        IkAssetDefinition asset = IkTestFixtures.minimalAsset();
        assertEquals(1, asset.formatVersion());
        assertEquals(List.of("base", "arm", "tip", "goal"), asset.roles());
        assertEquals(1, asset.chains().size());
        assertEquals("support", asset.chains().get(0).id());
        assertEquals("goal_target", asset.targets().get(0).id());
        assertTrue(asset.diamonds().isEmpty());
    }

    @Test
    void rejectsUnsupportedFormatVersion() {
        List<String> roles = List.of("base", "arm", "tip", "goal");
        List<ChainDefinition> chains = List.of(IkTestFixtures.positionChain("support", "goal_target"));
        List<TargetDefinition> targets = List.of(IkTestFixtures.boneTarget("goal_target", "goal"));
        assertThrows(IllegalArgumentException.class,
                () -> new IkAssetDefinition(0, roles, chains, targets, null));
        assertThrows(IllegalArgumentException.class,
                () -> new IkAssetDefinition(2, roles, chains, targets, null));
    }

    @Test
    void rejectsNullOrEmptyRolesAndChains() {
        List<TargetDefinition> targets = List.of(IkTestFixtures.boneTarget("goal_target", "goal"));
        List<ChainDefinition> chains = List.of(IkTestFixtures.positionChain("support", "goal_target"));
        assertThrows(IllegalArgumentException.class,
                () -> new IkAssetDefinition(1, null, chains, targets, null));
        assertThrows(IllegalArgumentException.class,
                () -> new IkAssetDefinition(1, List.of(), chains, targets, null));
        assertThrows(IllegalArgumentException.class,
                () -> new IkAssetDefinition(1, List.of("base", "arm", "tip", "goal"), null, targets, null));
        assertThrows(IllegalArgumentException.class,
                () -> new IkAssetDefinition(1, List.of("base", "arm", "tip", "goal"), List.of(), targets, null));
    }

    @Test
    void rejectsNullRoleElementsAndNullChainElements() {
        List<TargetDefinition> targets = List.of(IkTestFixtures.boneTarget("goal_target", "goal"));
        ChainDefinition chain = IkTestFixtures.positionChain("support", "goal_target");
        assertThrows(IllegalArgumentException.class,
                () -> new IkAssetDefinition(1, IkTestFixtures.mutableListOf("base", null, "tip", "goal"),
                        List.of(chain), targets, null));
        List<ChainDefinition> withNull = new ArrayList<>();
        withNull.add(chain);
        withNull.add(null);
        assertThrows(IllegalArgumentException.class,
                () -> new IkAssetDefinition(1, List.of("base", "arm", "tip", "goal"), withNull, targets, null));
    }

    @Test
    void rejectsBlankAndDuplicateRoles() {
        List<ChainDefinition> chains = List.of(IkTestFixtures.positionChain("support", "goal_target"));
        List<TargetDefinition> targets = List.of(IkTestFixtures.boneTarget("goal_target", "goal"));
        assertThrows(IllegalArgumentException.class,
                () -> new IkAssetDefinition(1, List.of("base", " ", "tip", "goal"), chains, targets, null));
        assertThrows(IllegalArgumentException.class,
                () -> new IkAssetDefinition(1, List.of("base", "arm", "tip", "goal", "arm"), chains, targets, null));
    }

    @Test
    void rejectsDuplicateChainAndTargetAndDiamondIds() {
        ChainDefinition chain = IkTestFixtures.positionChain("support", "goal_target");
        TargetDefinition target = IkTestFixtures.boneTarget("goal_target", "goal");
        List<String> roles = List.of("base", "arm", "tip", "goal", "goal2");

        assertThrows(IllegalArgumentException.class, () -> new IkAssetDefinition(1, roles,
                List.of(chain, chain), List.of(target), null));
        assertThrows(IllegalArgumentException.class, () -> new IkAssetDefinition(1, roles,
                List.of(chain), List.of(target, IkTestFixtures.boneTarget("goal_target", "goal2")), null));

        ChainDefinition second = IkTestFixtures.chain("support_b", "base",
                List.of(IkTestFixtures.freeLink("base"), IkTestFixtures.freeLink("arm")), "tip", "goal_target");
        DiamondDefinition diamond = new DiamondDefinition("pair", "support", "support_b", 16, 0.001f);
        assertThrows(IllegalArgumentException.class, () -> new IkAssetDefinition(1, roles,
                List.of(chain, second), List.of(target), List.of(diamond, diamond)));
    }

    @Test
    void rejectsUndeclaredRoleReferences() {
        ChainDefinition chain = IkTestFixtures.positionChain("support", "goal_target");
        TargetDefinition target = IkTestFixtures.boneTarget("goal_target", "goal");
        TargetDefinition undeclaredSource = IkTestFixtures.boneTarget("goal_target", "ghost");

        // source role 未声明
        assertThrows(IllegalArgumentException.class, () -> new IkAssetDefinition(1,
                List.of("base", "arm", "tip", "goal"), List.of(chain), List.of(undeclaredSource), null));
        // link role 未声明（effector 未在 roles 中）
        ChainDefinition badLink = IkTestFixtures.chain("support", "base",
                List.of(IkTestFixtures.freeLink("base"), IkTestFixtures.freeLink("ghost")), "tip", "goal_target");
        assertThrows(IllegalArgumentException.class, () -> new IkAssetDefinition(1,
                List.of("base", "arm", "tip", "goal"), List.of(badLink), List.of(target), null));
        // effector role 未声明
        ChainDefinition badEffector = IkTestFixtures.chain("support", "base",
                List.of(IkTestFixtures.freeLink("base"), IkTestFixtures.freeLink("arm")), "ghost", "goal_target");
        assertThrows(IllegalArgumentException.class, () -> new IkAssetDefinition(1,
                List.of("base", "arm", "tip", "goal"), List.of(badEffector), List.of(target), null));
        // root role 未声明
        ChainDefinition badRoot = IkTestFixtures.chain("support", "ghost",
                List.of(IkTestFixtures.freeLink("ghost"), IkTestFixtures.freeLink("arm")), "tip", "goal_target");
        assertThrows(IllegalArgumentException.class, () -> new IkAssetDefinition(1,
                List.of("base", "arm", "tip", "goal"), List.of(badRoot), List.of(target), null));
    }

    @Test
    void rejectsRootThatIsNotFirstLink() {
        ChainDefinition chain = IkTestFixtures.chain("support", "arm",
                List.of(IkTestFixtures.freeLink("base"), IkTestFixtures.freeLink("arm")), "tip", "goal_target");
        assertThrows(IllegalArgumentException.class, () -> new IkAssetDefinition(1,
                List.of("base", "arm", "tip", "goal"), List.of(chain),
                List.of(IkTestFixtures.boneTarget("goal_target", "goal")), null));
    }

    @Test
    void rejectsUnknownTargetAndDiamondReferences() {
        IkAssetDefinition base = IkTestFixtures.minimalAsset();
        ChainDefinition unknownTarget = IkTestFixtures.positionChain("support", "missing_target");
        assertThrows(IllegalArgumentException.class, () -> new IkAssetDefinition(1, base.roles(),
                List.of(unknownTarget), base.targets(), null));

        ChainDefinition second = IkTestFixtures.chain("support_b", "base",
                List.of(IkTestFixtures.freeLink("base"), IkTestFixtures.freeLink("arm")), "tip", "goal_target");
        assertThrows(IllegalArgumentException.class, () -> new IkAssetDefinition(1, base.roles(),
                List.of(base.chains().get(0), second), base.targets(),
                List.of(new DiamondDefinition("pair", "support", "ghost_chain", 16, 0.001f))));
        assertThrows(IllegalArgumentException.class, () -> new IkAssetDefinition(1, base.roles(),
                List.of(base.chains().get(0), second), base.targets(),
                List.of(new DiamondDefinition("pair", "support", "support", 16, 0.001f))));
    }

    @Test
    void rejectsTerminalJointRoleNotEffector() {
        ChainDefinition chain = IkTestFixtures.chain("support", "base",
                List.of(IkTestFixtures.freeLink("base"), IkTestFixtures.freeLink("arm")), "tip",
                IkTestFixtures.freeLink("arm"), "goal_target");
        assertThrows(IllegalArgumentException.class, () -> new IkAssetDefinition(1,
                List.of("base", "arm", "tip", "goal"), List.of(chain),
                List.of(IkTestFixtures.boneTarget("goal_target", "goal")), null));
    }

    @Test
    void allowsTerminalJointOnEffectorRole() {
        ChainDefinition chain = IkTestFixtures.chain("support", "base",
                List.of(IkTestFixtures.freeLink("base"), IkTestFixtures.freeLink("arm")), "tip",
                IkTestFixtures.freeLink("tip"), "goal_target");
        IkAssetDefinition asset = new IkAssetDefinition(1, List.of("base", "arm", "tip", "goal"),
                List.of(chain), List.of(IkTestFixtures.boneTarget("goal_target", "goal")), null);
        assertEquals("tip", asset.chains().get(0).terminalJoint().role());
    }

    @Test
    void defaultsNullTargetsAndDiamondsToEmptyButChainStillNeedsTarget() {
        IkAssetDefinition asset = IkTestFixtures.minimalAsset();
        assertTrue(asset.diamonds().isEmpty());
        assertThrows(IllegalArgumentException.class, () -> new IkAssetDefinition(1, asset.roles(),
                asset.chains(), null, null));
    }

    @Test
    void defensivelyCopiesRolesAndChains() {
        List<String> roles = IkTestFixtures.mutableListOf("base", "arm", "tip", "goal");
        List<JointDefinition> links = IkTestFixtures.mutableListOf(
                IkTestFixtures.freeLink("base"), IkTestFixtures.freeLink("arm"));
        List<ChainDefinition> chains = IkTestFixtures.mutableListOf(
                IkTestFixtures.chain("support", "base", links, "tip", "goal_target"));
        List<TargetDefinition> targets = IkTestFixtures.mutableListOf(
                IkTestFixtures.boneTarget("goal_target", "goal"));

        IkAssetDefinition asset = new IkAssetDefinition(1, roles, chains, targets, null);
        roles.add("ghost");
        chains.clear();
        links.clear();
        targets.clear();

        assertEquals(List.of("base", "arm", "tip", "goal"), asset.roles());
        assertEquals(1, asset.chains().size());
        assertEquals(2, asset.chains().get(0).links().size());
        assertEquals(1, asset.targets().size());
        assertThrows(UnsupportedOperationException.class, () -> asset.roles().add("x"));
        assertThrows(UnsupportedOperationException.class, () -> asset.chains().clear());
        assertThrows(UnsupportedOperationException.class, () -> asset.targets().clear());
        assertThrows(UnsupportedOperationException.class, () -> asset.diamonds().clear());
    }

    @Test
    void acceptsTwoChainsSharingOneTargetAndADiamondGroup() {
        ChainDefinition first = IkTestFixtures.positionChain("support", "goal_target");
        ChainDefinition second = IkTestFixtures.chain("support_b", "base",
                List.of(IkTestFixtures.freeLink("base"), IkTestFixtures.freeLink("arm")), "tip", "goal_target");
        DiamondDefinition diamond = new DiamondDefinition("legs", "support", "support_b", 16, 0.001f);
        IkAssetDefinition asset = new IkAssetDefinition(1, List.of("base", "arm", "tip", "goal"),
                List.of(first, second), List.of(IkTestFixtures.boneTarget("goal_target", "goal")),
                List.of(diamond));
        assertEquals(2, asset.chains().size());
        assertEquals("legs", asset.diamonds().get(0).id());
    }
}
