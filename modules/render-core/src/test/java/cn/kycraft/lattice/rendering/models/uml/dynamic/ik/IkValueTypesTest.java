package cn.kycraft.lattice.rendering.models.uml.dynamic.ik;

import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class IkValueTypesTest {

    @Test
    void poseRejectsNonFinitePosition() {
        Quaternionf unit = new Quaternionf();
        assertThrows(IllegalArgumentException.class,
                () -> new IkPose(new Vector3f(Float.NaN, 0f, 0f), unit));
        assertThrows(IllegalArgumentException.class,
                () -> new IkPose(new Vector3f(0f, Float.POSITIVE_INFINITY, 0f), unit));
    }

    @Test
    void poseRejectsNonUnitOrientation() {
        assertThrows(IllegalArgumentException.class,
                () -> new IkPose(new Vector3f(), new Quaternionf(0.5f, 0f, 0f, 0f)));
        assertThrows(IllegalArgumentException.class,
                () -> new IkPose(new Vector3f(), new Quaternionf(0f, 0f, 0f, 0f)));
    }

    @Test
    void poseRejectsNullComponents() {
        assertThrows(IllegalArgumentException.class, () -> new IkPose(null, new Quaternionf()));
        assertThrows(IllegalArgumentException.class, () -> new IkPose(new Vector3f(), null));
    }

    @Test
    void poseDefensivelyCopiesBothDirections() {
        Vector3f position = new Vector3f(1.5f, -2.25f, 0.75f);
        Quaternionf orientation = new Quaternionf().rotateY(0.5f);
        IkPose pose = new IkPose(position, orientation);
        Quaternionf expectedOrientation = new Quaternionf(orientation);

        position.set(9f, 9f, 9f);
        orientation.set(0f, 0f, 0f, 5f);
        assertEquals(new Vector3f(1.5f, -2.25f, 0.75f), pose.position());

        pose.position().set(7f, 7f, 7f);
        pose.orientation().set(0f, 0f, 0f, 3f);
        assertEquals(new Vector3f(1.5f, -2.25f, 0.75f), pose.position());
        assertEquals(expectedOrientation.x, pose.orientation().x, 0f);
        assertEquals(expectedOrientation.y, pose.orientation().y, 0f);
        assertEquals(expectedOrientation.z, pose.orientation().z, 0f);
        assertEquals(expectedOrientation.w, pose.orientation().w, 0f);
    }

    @Test
    void poseEqualityUsesStoredComponents() {
        IkPose first = new IkPose(new Vector3f(1f, 2f, 3f), new Quaternionf());
        IkPose second = new IkPose(new Vector3f(1f, 2f, 3f), new Quaternionf());
        IkPose different = new IkPose(new Vector3f(1f, 2f, 4f), new Quaternionf());
        assertEquals(first, second);
        assertNotEquals(first, different);
    }

    @Test
    void positionModeMaskActivatesOnlyTranslation() {
        IkTaskMask position = IkTaskMask.forMode(TargetMode.POSITION);
        assertEquals(new IkTaskMask(true, true, true, false, false, false), position);
        assertEquals(position, IkTaskMask.forMode(TargetMode.LEGACY_DIRECTION));
    }

    @Test
    void poseModeMaskActivatesAllSixComponents() {
        assertEquals(new IkTaskMask(true, true, true, true, true, true), IkTaskMask.forMode(TargetMode.POSE));
    }

    @Test
    void modeDefaultsUseIndependentExpectedWeights() {
        assertEquals(new IkTaskWeights(1f, 0f), IkTaskWeights.forMode(TargetMode.POSITION));
        assertEquals(new IkTaskWeights(1f, 0f), IkTaskWeights.forMode(TargetMode.LEGACY_DIRECTION));
        assertEquals(new IkTaskWeights(1f, 1f), IkTaskWeights.forMode(TargetMode.POSE));
    }

    @Test
    void weightsRejectNegativeNonFiniteValues() {
        assertEquals(new IkTaskWeights(2.5f, 0f), new IkTaskWeights(2.5f, 0f));
        assertThrows(IllegalArgumentException.class, () -> new IkTaskWeights(-0.1f, 1f));
        assertThrows(IllegalArgumentException.class, () -> new IkTaskWeights(1f, -0.1f));
        assertThrows(IllegalArgumentException.class, () -> new IkTaskWeights(Float.NaN, 1f));
        assertThrows(IllegalArgumentException.class,
                () -> new IkTaskWeights(Float.POSITIVE_INFINITY, 1f));
    }

    @Test
    void targetInputWithoutActiveMaskStillConstructsBecauseDefinitionOwnsDefaults() {
        IkPose pose = new IkPose(new Vector3f(), new Quaternionf());
        IkTargetInput input = new IkTargetInput(pose,
                new IkTaskMask(false, false, false, false, false, false), new IkTaskWeights(0f, 0f));
        assertEquals(new IkTaskWeights(0f, 0f), input.weights());
    }

    @Test
    void forModeRejectsNullMode() {
        assertThrows(IllegalArgumentException.class, () -> IkTaskMask.forMode(null));
        assertThrows(IllegalArgumentException.class, () -> IkTaskWeights.forMode(null));
    }

    @Test
    void fromTargetReusesDefinitionMaskAndWeights() {
        TargetDefinition target = new TargetDefinition("goal", TargetMode.POSE, SourceKind.EXTERNAL,
                null, null, null, null, null, null, null);
        IkPose pose = new IkPose(new Vector3f(4f, 5f, 6f), new Quaternionf());
        IkTargetInput input = IkTargetInput.fromTarget(pose, target);
        assertEquals(pose, input.pose());
        assertEquals(target.mask(), input.mask());
        assertEquals(new IkTaskWeights(1f, 1f), input.weights());
        assertThrows(IllegalArgumentException.class, () -> IkTargetInput.fromTarget(pose, null));
    }
    @Test
    void targetInputRequiresResolvedValues() {
        IkPose pose = new IkPose(new Vector3f(1f, 2f, 3f), new Quaternionf());
        IkTaskMask mask = IkTaskMask.forMode(TargetMode.POSE);
        IkTaskWeights weights = IkTaskWeights.forMode(TargetMode.POSE);
        IkTargetInput input = new IkTargetInput(pose, mask, weights);
        assertEquals(pose, input.pose());
        assertEquals(mask, input.mask());
        assertEquals(weights, input.weights());
        assertThrows(IllegalArgumentException.class, () -> new IkTargetInput(null, mask, weights));
        assertThrows(IllegalArgumentException.class, () -> new IkTargetInput(pose, null, weights));
        assertThrows(IllegalArgumentException.class, () -> new IkTargetInput(pose, mask, null));
    }
}
