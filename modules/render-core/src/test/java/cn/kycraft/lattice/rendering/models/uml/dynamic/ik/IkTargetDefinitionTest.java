package cn.kycraft.lattice.rendering.models.uml.dynamic.ik;

import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

class IkTargetDefinitionTest {

    @Test
    void positionModeDefaultsToTranslationMaskAndWeights() {
        TargetDefinition target = new TargetDefinition("goal", TargetMode.POSITION, SourceKind.BONE, "goal",
                null, null, null, null, null, null);
        assertEquals(new IkTaskMask(true, true, true, false, false, false), target.mask());
        assertEquals(new IkTaskWeights(1f, 0f), target.weights());
        assertEquals(0f, target.sourceOffset().position().x, 0f);
        assertEquals(1f, target.sourceOffset().orientation().w, 0f);
    }

    @Test
    void legacyDirectionModeUsesPositionDefaults() {
        TargetDefinition target = new TargetDefinition("goal", TargetMode.LEGACY_DIRECTION, SourceKind.BONE, "goal",
                null, null, null, null, null, null);
        assertEquals(new IkTaskMask(true, true, true, false, false, false), target.mask());
        assertEquals(new IkTaskWeights(1f, 0f), target.weights());
    }

    @Test
    void poseModeDefaultsToSixDofMaskAndUnitWeights() {
        TargetDefinition target = new TargetDefinition("goal", TargetMode.POSE, SourceKind.BONE, "goal",
                null, null, null, null, null, null);
        assertEquals(new IkTaskMask(true, true, true, true, true, true), target.mask());
        assertEquals(new IkTaskWeights(1f, 1f), target.weights());
    }

    @Test
    void boneSourceRequiresRoleAndRejectsConstantAndFallback() {
        assertThrows(IllegalArgumentException.class, () -> new TargetDefinition("goal", TargetMode.POSITION,
                SourceKind.BONE, null, null, null, null, null, null, null));
        assertThrows(IllegalArgumentException.class, () -> new TargetDefinition("goal", TargetMode.POSE,
                SourceKind.BONE, "goal", null, IkTestFixtures.pose(1f, 2f, 3f), null, null, null, null));
        assertThrows(IllegalArgumentException.class, () -> new TargetDefinition("goal", TargetMode.POSE,
                SourceKind.BONE, "goal", null, null, IkTestFixtures.pose(1f, 2f, 3f), null, null, null));
    }

    @Test
    void constantSourceRequiresPoseAndRejectsRoleAndFallbackAndOffset() {
        assertThrows(IllegalArgumentException.class, () -> new TargetDefinition("goal", TargetMode.POSE,
                SourceKind.CONSTANT, null, null, null, null, null, null, null));
        assertThrows(IllegalArgumentException.class, () -> new TargetDefinition("goal", TargetMode.POSE,
                SourceKind.CONSTANT, "goal", null, IkTestFixtures.pose(1f, 0f, 0f), null, null, null, null));
        assertThrows(IllegalArgumentException.class, () -> new TargetDefinition("goal", TargetMode.POSE,
                SourceKind.CONSTANT, null, null, IkTestFixtures.pose(1f, 0f, 0f),
                IkTestFixtures.pose(0f, 0f, 0f), null, null, null));
        assertThrows(IllegalArgumentException.class, () -> new TargetDefinition("goal", TargetMode.POSE,
                SourceKind.CONSTANT, null, IkTestFixtures.pose(1f, 0f, 0f),
                IkTestFixtures.pose(0f, 0f, 0f), null, null, null, null));
    }

    @Test
    void externalSourceRejectsRoleAndConstantButAllowsOptionalFallback() {
        assertThrows(IllegalArgumentException.class, () -> new TargetDefinition("goal", TargetMode.POSITION,
                SourceKind.EXTERNAL, "goal", null, null, null, null, null, null));
        assertThrows(IllegalArgumentException.class, () -> new TargetDefinition("goal", TargetMode.POSITION,
                SourceKind.EXTERNAL, null, null, IkTestFixtures.pose(1f, 0f, 0f), null, null, null, null));
        TargetDefinition withFallback = new TargetDefinition("goal", TargetMode.POSITION, SourceKind.EXTERNAL,
                null, null, null, IkTestFixtures.pose(1f, 2f, 3f), null, null, null);
        assertEquals(1f, withFallback.fallbackPose().position().x, 0f);
        assertNull(withFallback.constantPose());
    }

    @Test
    void rejectsTargetWithoutActivePositiveWeightComponent() {
        IkTaskMask noTranslation = new IkTaskMask(false, false, false, false, false, false);
        IkTaskWeights weights = new IkTaskWeights(1f, 1f);
        assertThrows(IllegalArgumentException.class, () -> new TargetDefinition("goal", TargetMode.POSITION,
                SourceKind.BONE, "goal", null, null, null, noTranslation, weights, null));
        // 位置激活但位置权重为 0，且朝向未激活
        assertThrows(IllegalArgumentException.class, () -> new TargetDefinition("goal", TargetMode.POSITION,
                SourceKind.BONE, "goal", null, null, null,
                new IkTaskMask(true, true, true, false, false, false), new IkTaskWeights(0f, 1f), null));
        // 仅朝向激活但朝向权重为 0
        assertThrows(IllegalArgumentException.class, () -> new TargetDefinition("goal", TargetMode.POSE,
                SourceKind.BONE, "goal", null, null, null,
                new IkTaskMask(false, false, false, true, true, true), new IkTaskWeights(1f, 0f), null));
    }

    @Test
    void acceptsPartialMaskWithMatchingPositiveWeight() {
        TargetDefinition target = new TargetDefinition("goal", TargetMode.POSE, SourceKind.BONE, "goal",
                null, null, null, new IkTaskMask(false, true, false, true, false, false), new IkTaskWeights(0f, 2f), null);
        assertEquals(2f, target.weights().orientation(), 0f);
    }

    @Test
    void boneSourceAllowsNonIdentityOffset() {
        TargetDefinition target = new TargetDefinition("goal", TargetMode.POSITION, SourceKind.BONE, "goal",
                IkTestFixtures.pose(0.25f, 0f, -0.5f), null, null, null, null, null);
        assertEquals(0.25f, target.sourceOffset().position().x, 0f);
        assertEquals(-0.5f, target.sourceOffset().position().z, 0f);
    }

    @Test
    void rejectsBlankIdNullModeAndNullSourceKind() {
        assertThrows(IllegalArgumentException.class, () -> new TargetDefinition("", TargetMode.POSITION,
                SourceKind.BONE, "goal", null, null, null, null, null, null));
        assertThrows(IllegalArgumentException.class, () -> new TargetDefinition(null, TargetMode.POSITION,
                SourceKind.BONE, "goal", null, null, null, null, null, null));
        assertThrows(IllegalArgumentException.class, () -> new TargetDefinition("goal", null,
                SourceKind.BONE, "goal", null, null, null, null, null, null));
        assertThrows(IllegalArgumentException.class, () -> new TargetDefinition("goal", TargetMode.POSITION,
                null, "goal", null, null, null, null, null, null));
    }

    @Test
    void rejectsNonUnitConstantPoseQuaternion() {
        assertThrows(IllegalArgumentException.class, () -> new TargetDefinition("goal", TargetMode.POSE,
                SourceKind.CONSTANT, null, null,
                new IkPose(new Vector3f(), new Quaternionf(2f, 0f, 0f, 0f)), null, null, null, null));
    }

    @Test
    void boneAcceptsUniformRotationAndPerAxisPositionConstantChannels() {
        IkPose constantPose = IkTestFixtures.pose(1f, 2f, 3f);
        IkTaskMask channels = new IkTaskMask(true, false, true, true, true, true);
        TargetDefinition target = new TargetDefinition("goal", TargetMode.POSE, SourceKind.BONE, "goal",
                null, constantPose, null, null, null, channels);
        assertEquals(channels, target.constantChannels());
        assertEquals(1f, target.constantPose().position().x(), 0f);
        IkTaskMask noRotation = new IkTaskMask(false, true, false, false, false, false);
        assertEquals(noRotation, new TargetDefinition("goal", TargetMode.POSITION, SourceKind.BONE, "goal",
                null, constantPose, null, null, null, noRotation).constantChannels());
    }

    @Test
    void allFalseConstantChannelsNormalizeToNull() {
        IkTaskMask none = new IkTaskMask(false, false, false, false, false, false);
        TargetDefinition target = new TargetDefinition("goal", TargetMode.POSE, SourceKind.BONE, "goal",
                null, null, null, null, null, none);
        assertNull(target.constantChannels());
        assertThrows(IllegalArgumentException.class, () -> new TargetDefinition("goal", TargetMode.POSE,
                SourceKind.BONE, "goal", null, IkTestFixtures.pose(1f, 2f, 3f), null, null, null, none));
    }

    @Test
    void rejectsMixedRotationConstantChannels() {
        assertThrows(IllegalArgumentException.class, () -> new TargetDefinition("goal", TargetMode.POSE,
                SourceKind.BONE, "goal", null, IkTestFixtures.pose(1f, 2f, 3f), null, null, null,
                new IkTaskMask(true, false, false, true, true, false)));
        assertThrows(IllegalArgumentException.class, () -> new TargetDefinition("goal", TargetMode.POSE,
                SourceKind.BONE, "goal", null, IkTestFixtures.pose(1f, 2f, 3f), null, null, null,
                new IkTaskMask(false, false, false, false, true, true)));
    }

    @Test
    void rejectsConstantChannelsOnConstantExternalAndLegacyDirection() {
        IkTaskMask channels = new IkTaskMask(true, false, false, true, true, true);
        IkPose pose = IkTestFixtures.pose(1f, 2f, 3f);
        assertThrows(IllegalArgumentException.class, () -> new TargetDefinition("goal", TargetMode.POSE,
                SourceKind.CONSTANT, null, null, pose, null, null, null, channels));
        assertThrows(IllegalArgumentException.class, () -> new TargetDefinition("goal", TargetMode.POSE,
                SourceKind.EXTERNAL, null, null, null, null, null, null, channels));
        assertThrows(IllegalArgumentException.class, () -> new TargetDefinition("goal", TargetMode.LEGACY_DIRECTION,
                SourceKind.BONE, "goal", null, pose, null, null, null, channels));
    }

    @Test
    void boneConstantChannelsRequireConstantPose() {
        IkTaskMask channels = new IkTaskMask(true, false, false, false, false, false);
        assertThrows(IllegalArgumentException.class, () -> new TargetDefinition("goal", TargetMode.POSE,
                SourceKind.BONE, "goal", null, null, null, null, null, channels));
    }
}
