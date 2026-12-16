package cn.kycraft.lattice.rendering.models.uml.dynamic.ik;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.LinkedHashMap;
import java.util.Map;

import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

/**
 * P3 slice 7: the snapshot is a pure value record with schema version 1 and immutable defensive
 * copies. It never contains Bones, solvers, scratch or host transforms.
 */
class IkRuntimeSnapshotValueTest {

    private static IkPose pose(float x, float y, float z) {
        return new IkPose(new Vector3f(x, y, z), new Quaternionf());
    }

    private static IkTargetInput input(float x, float y, float z) {
        return new IkTargetInput(pose(x, y, z),
                new IkTaskMask(true, true, true, true, true, true),
                new IkTaskWeights(1f, 1f));
    }

    private static IkRuntimeSnapshot snapshot(Map<String, IkTargetInput> targets,
            Map<String, IkTargetInput> overrides, Map<String, Boolean> enabled,
            Map<String, IkPose> corrections) {
        return new IkRuntimeSnapshot(1, targets, overrides, enabled, corrections);
    }

    @Test
    void schemaOneIsAcceptedAndFieldsKeepTheirDocumentedMeaning() {
        IkRuntimeSnapshot snapshot = snapshot(
                Map.of("goal", input(1f, 2f, 3f)),
                Map.of("arm", input(4f, 5f, 6f)),
                Map.of("arm", false),
                Map.of("j1", pose(0f, 0f, 0f)));
        assertEquals(1, snapshot.formatVersion());
        assertEquals(input(1f, 2f, 3f), snapshot.persistentTargets().get("goal"));
        assertEquals(input(4f, 5f, 6f), snapshot.persistentChainOverrides().get("arm"));
        assertEquals(Boolean.FALSE, snapshot.chainEnabled().get("arm"));
        assertEquals(pose(0f, 0f, 0f), snapshot.lastCommittedCorrections().get("j1"));
    }

    @Test
    void unsupportedFormatVersionIsRejected() {
        assertThrows(IllegalArgumentException.class,
                () -> new IkRuntimeSnapshot(0, Map.of(), Map.of(), Map.of(), Map.of()));
        assertThrows(IllegalArgumentException.class,
                () -> new IkRuntimeSnapshot(2, Map.of(), Map.of(), Map.of(), Map.of()));
    }

    @Test
    void nullMapsAreRejected() {
        assertThrows(IllegalArgumentException.class,
                () -> new IkRuntimeSnapshot(1, null, Map.of(), Map.of(), Map.of()));
        assertThrows(IllegalArgumentException.class,
                () -> new IkRuntimeSnapshot(1, Map.of(), null, Map.of(), Map.of()));
        assertThrows(IllegalArgumentException.class,
                () -> new IkRuntimeSnapshot(1, Map.of(), Map.of(), null, Map.of()));
        assertThrows(IllegalArgumentException.class,
                () -> new IkRuntimeSnapshot(1, Map.of(), Map.of(), Map.of(), null));
    }

    @Test
    void blankOrNullKeysAndNullValuesAreRejected() {
        Map<String, IkTargetInput> blank = new LinkedHashMap<>();
        blank.put(" ", input(1f, 0f, 0f));
        assertThrows(IllegalArgumentException.class,
                () -> snapshot(blank, Map.of(), Map.of(), Map.of()));

        Map<String, IkTargetInput> nullKey = new LinkedHashMap<>();
        nullKey.put(null, input(1f, 0f, 0f));
        assertThrows(IllegalArgumentException.class,
                () -> snapshot(nullKey, Map.of(), Map.of(), Map.of()));

        Map<String, IkTargetInput> nullValue = new LinkedHashMap<>();
        nullValue.put("goal", null);
        assertThrows(IllegalArgumentException.class,
                () -> snapshot(nullValue, Map.of(), Map.of(), Map.of()));

        Map<String, IkPose> nullCorrection = new LinkedHashMap<>();
        nullCorrection.put("j1", null);
        assertThrows(IllegalArgumentException.class,
                () -> snapshot(Map.of(), Map.of(), Map.of(), nullCorrection));
    }

    @Test
    void mapsAreDefensivelyCopiedAndImmutable() {
        Map<String, IkTargetInput> targets = new LinkedHashMap<>();
        targets.put("goal", input(1f, 0f, 0f));
        Map<String, Boolean> enabled = new LinkedHashMap<>();
        enabled.put("arm", true);
        IkRuntimeSnapshot snapshot = snapshot(targets, Map.of(), enabled, Map.of());

        targets.put("other", input(9f, 9f, 9f));
        enabled.put("arm", false);
        assertEquals(1, snapshot.persistentTargets().size());
        assertTrue(snapshot.persistentTargets().containsKey("goal"));
        assertEquals(Boolean.TRUE, snapshot.chainEnabled().get("arm"));

        assertThrows(UnsupportedOperationException.class,
                () -> snapshot.persistentTargets().put("x", input(0f, 0f, 0f)));
        assertThrows(UnsupportedOperationException.class,
                () -> snapshot.chainEnabled().put("x", true));
    }

    @Test
    void nestedPoseValuesAreImmutableCopies() {
        Vector3f position = new Vector3f(1f, 2f, 3f);
        Quaternionf orientation = new Quaternionf();
        IkPose pose = new IkPose(position, orientation);
        position.set(9f, 9f, 9f);
        orientation.set(0f, 0f, 0f, -1f);
        assertEquals(new Vector3f(1f, 2f, 3f), pose.position());
        assertEquals(new Quaternionf(), pose.orientation());

        IkRuntimeSnapshot snapshot = snapshot(Map.of(), Map.of(), Map.of("arm", true),
                Map.of("j1", pose));
        Vector3f read = snapshot.lastCommittedCorrections().get("j1").position();
        read.set(7f, 7f, 7f);
        assertEquals(new Vector3f(1f, 2f, 3f),
                snapshot.lastCommittedCorrections().get("j1").position());
    }
}
