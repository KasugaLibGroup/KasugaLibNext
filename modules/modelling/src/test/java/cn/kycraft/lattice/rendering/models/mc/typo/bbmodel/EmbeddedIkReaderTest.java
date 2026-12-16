package cn.kycraft.lattice.rendering.models.mc.typo.bbmodel;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import cn.kycraft.lattice.rendering.models.mc.component.EmbeddedIkReader;
import cn.kycraft.lattice.rendering.models.mc.component.ModelComponentsData;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ModelInstance;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.IkSolveStatus;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.compat.IkCompatibilityProfile;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.codec.IkDiagnostic;
import cn.kycraft.lattice.rendering.models.uml.structure.Model;
import cn.kycraft.lattice.rendering.models.uml.structure.material.MaterialSet;
import cn.kycraft.lattice.rendering.models.uml.structure.skeleton.Bone;
import cn.kycraft.lattice.rendering.models.uml.structure.skeleton.Skeleton;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class EmbeddedIkReaderTest {
    @Test void readerParsesAndBindsUuidViaBoneNameWithoutGuessingRoleNames() throws Exception {
        JsonObject input = fixture();
        Model model = load(input);
        var result = EmbeddedIkReader.read(input, model.getSkeleton());
        assertTrue(result.rig().isPresent(), result.diagnostics().toString());
        var rig = result.rig().orElseThrow();
        assertSame(model.getSkeleton(), rig.skeleton());
        assertSame(model.getSkeleton().getBoneMap().get("segment"), rig.roleBindings().get("arm"));
        assertEquals("endpoint", rig.chains().getFirst().effector().getName());
        assertEquals(.01 / 16, rig.chains().getFirst().definition().solver().positionTolerance(), 1e-7);
        assertFalse(model.getSkeleton().getBoneMap().containsKey("arm"));
        assertTrue(diagnostics(model).isEmpty());
        assertFalse(model.getSkeleton().getIkRig().chains().stream().anyMatch(chain -> IkCompatibilityProfile.isLegacy(chain.definition())));
    }

    @Test void embeddedBbmodelRunsAtInstanceConstructionAndTracksAnimatedGoal() throws Exception {
        Model model = load(fixture());
        assertNotNull(model.getSkeleton().getIkRig());
        try (ModelInstance instance = ModelInstance.forSimulation(model, null)) {
            var pose = instance.getSkeletonInstance();
            Bone tip = model.getSkeleton().getBoneMap().get("endpoint");
            assertEquals(IkSolveStatus.SATISFIED, pose.ikRuntimeResults().get("support").status());
            assertTrue(pose.getAbsoluteTransforms().get(tip).getPosition().distance(new Vector3f(1, 1, 1.5f)) < .001);
            assertTrue(pose.transform("controller", new cn.kycraft.lattice.rendering.models.uml.math.Transform().translate(-.25f, 0, 0)));
            pose.evaluatePoseTarget();
            assertTrue(pose.getAbsoluteTransforms().get(tip).getPosition().distance(new Vector3f(.75f, 1, 1.5f)) < .001);
        }
    }

    @Test void embeddedSixHingeArmAcceptsFullPoseAndPublishesMatchingTcp() throws Exception {
        JsonObject input = fixture("embedded_six_hinge_ik.bbmodel");
        Model model = load(input);
        assertTrue(diagnostics(model).isEmpty(), diagnostics(model).toString());
        assertEquals(6, model.getSkeleton().getIkRig().chains().getFirst().links().size());
        JsonObject expected = input.getAsJsonObject("fixture_goal");
        var p = expected.getAsJsonArray("position"); var q = expected.getAsJsonArray("orientation");
        var goal = new cn.kycraft.lattice.rendering.models.uml.dynamic.ik.IkPose(
                new Vector3f(p.get(0).getAsFloat(), p.get(1).getAsFloat(), p.get(2).getAsFloat()),
                new org.joml.Quaternionf(q.get(0).getAsFloat(), q.get(1).getAsFloat(), q.get(2).getAsFloat(), q.get(3).getAsFloat()));
        try (ModelInstance instance = ModelInstance.forSimulation(model, null)) {
            var pose = instance.getSkeletonInstance();
            var target = model.getSkeleton().getIkRig().definition().targets().getFirst();
            assertTrue(pose.setIkTarget("goalTarget", cn.kycraft.lattice.rendering.models.uml.dynamic.ik.IkTargetInput.fromTarget(goal, target)));
            pose.evaluatePoseTarget();
            var result = pose.ikRuntimeResults().get("arm");
            assertEquals(IkSolveStatus.SATISFIED, result.status(), result.toString());
            assertTrue(result.positionResidualBlocks().orElseThrow() < .001);
            assertTrue(result.orientationResidualRadians().orElseThrow() < .001);
            var chain = model.getSkeleton().getIkRig().chains().getFirst();
            var offset = chain.definition().effectorOffset();
            var tcp = pose.getAbsoluteTransforms().get(chain.effector()).copy()
                    .mul(new cn.kycraft.lattice.rendering.models.uml.math.Transform().translate(offset.position()).mul(offset.orientation()));
            assertTrue(tcp.getPosition().distance(goal.position()) < .001);
            assertTrue(Math.abs(tcp.getRotation().dot(goal.orientation())) > .99999f);
        }
    }

    @Test void malformedAssetsAndEnvelopesProduceDiagnosticsAndGeometryStillLoads() throws Exception {
        JsonObject original = fixture();
        JsonObject badVersion = original.deepCopy();
        ik(badVersion).getAsJsonObject("asset").addProperty("format_version", 99);
        JsonObject badType = original.deepCopy(); ik(badType).addProperty("asset", "invalid");
        JsonObject badEnvelope = original.deepCopy(); badEnvelope.getAsJsonObject("lattice").addProperty("ik", 7);
        JsonObject badBinding = original.deepCopy(); ik(badBinding).getAsJsonObject("role_bindings").addProperty("arm", "missing-uuid");
        JsonObject badKey = original.deepCopy(); ik(badKey).getAsJsonObject("role_bindings").addProperty("extra", "arm-uuid");
        JsonObject badStructure = original.deepCopy(); ik(badStructure).getAsJsonObject("asset").getAsJsonArray("chains")
                .get(0).getAsJsonObject().addProperty("effector_role", "goal");
        JsonObject futurePolicy = original.deepCopy(); ik(futurePolicy).getAsJsonObject("asset").getAsJsonArray("chains")
                .get(0).getAsJsonObject().addProperty("failure_policy", "ACCEPT_BEST_VALID");
        for (JsonObject invalid : List.of(badVersion, badType, badEnvelope, badBinding, badKey, badStructure, futurePolicy)) {
            Model model = assertDoesNotThrow(() -> load(invalid));
            assertNull(model.getSkeleton().getIkRig());
            assertFalse(diagnostics(model).isEmpty());
            assertEquals(IkDiagnostic.Severity.ERROR, diagnostics(model).getFirst().severity());
            assertTrue(diagnostics(model).getFirst().path().startsWith("$.lattice.ik"));
            var result = assertDoesNotThrow(() -> EmbeddedIkReader.read(invalid, model.getSkeleton()));
            assertTrue(result.rig().isEmpty());
        }
    }

    @Test void ambiguousNamesAndMissingBoneIdsAreReaderErrors() throws Exception {
        JsonObject input = fixture();
        Model model = load(input);
        Skeleton original = model.getSkeleton();
        Bone duplicate = new Bone("segment", new cn.kycraft.lattice.rendering.models.uml.math.Transform(), null);
        Bone[] bones = Arrays.copyOf(original.getBones(), original.getBones().length + 1);
        bones[bones.length - 1] = duplicate;
        Skeleton ambiguous = new Skeleton(bones, original.getRoot(), original.getAnchors(), null, new cn.kycraft.lattice.rendering.models.uml.math.Transform());
        var result = EmbeddedIkReader.read(input, ambiguous);
        assertTrue(result.rig().isEmpty());
        assertEquals(IkDiagnostic.Code.ROLE_BINDING_MISMATCH, result.diagnostics().getFirst().code());
        assertTrue(result.diagnostics().getFirst().message().contains("ambiguous"));
        JsonObject missing = input.deepCopy(); missing.getAsJsonObject("lattice").getAsJsonArray("bones").remove(1);
        assertTrue(EmbeddedIkReader.read(missing, original).rig().isEmpty());
    }

    @Test void legacyComponentMountsLegacyRigAndKeepsExistingTargetApi() throws Exception {
        JsonObject input = legacyFixture();
        Model model = load(input);
        assertNotNull(model.getSkeleton().getIkRig());
        assertEquals(1, model.getSkeleton().getIkRig().chains().size());
        assertTrue(IkCompatibilityProfile.isLegacy(model.getSkeleton().getIkRig().chains().getFirst().definition()));
        assertTrue(diagnostics(model).isEmpty());
        try (ModelInstance instance = ModelInstance.forSimulation(model, null)) {
            var pose = instance.getSkeletonInstance();
            assertEquals(IkSolveStatus.SATISFIED, pose.ikRuntimeResults().get("tip-uuid").status());
            assertNotNull(pose.ikRuntime());
            assertTrue(pose.setIkTarget("tip-uuid", new Vector3f(1, 1, 1.5f), 1));
            pose.evaluatePoseTarget();
            assertFalse(pose.ikSolveResults().isEmpty());
        }
    }

    @Test void legacyAndEmbeddedRigWithSharedDriversRejectMerge() throws Exception {
        JsonObject input = fixture();
        input.getAsJsonObject("lattice").getAsJsonArray("bones").get(2).getAsJsonObject().getAsJsonObject("components")
                .add("ik", JsonParser.parseString("{\"target\":\"goal-uuid\",\"links\":[{\"bone\":\"base-uuid\"},{\"bone\":\"arm-uuid\"}]}"));
        var error = assertThrows(IllegalArgumentException.class, () -> load(input));
        assertTrue(error.getMessage().contains("IK driver conflict"), error.getMessage());
    }

    @Test void absentIkIsEmptyAndReaderDoesNotMutateInput() throws Exception {
        JsonObject input = fixture(), before = input.deepCopy();
        Model model = load(input);
        EmbeddedIkReader.read(input, model.getSkeleton());
        assertEquals(before, input);
        input.getAsJsonObject("lattice").remove("ik");
        var result = EmbeddedIkReader.read(input, model.getSkeleton());
        assertTrue(result.rig().isEmpty()); assertTrue(result.diagnostics().isEmpty());
        assertTrue(EmbeddedIkReader.read(new JsonObject(), model.getSkeleton()).diagnostics().isEmpty());
    }

    private static JsonObject legacyFixture() throws Exception {
        JsonObject input = fixture();
        input.getAsJsonObject("lattice").remove("ik");
        input.getAsJsonObject("lattice").getAsJsonArray("bones").get(2).getAsJsonObject().getAsJsonObject("components")
                .add("ik", JsonParser.parseString("{\"target\":\"goal-uuid\",\"links\":[{\"bone\":\"base-uuid\"},{\"bone\":\"arm-uuid\"}]}"));
        return input;
    }
    private static JsonObject fixture() throws Exception {
        return fixture("embedded_ik.bbmodel");
    }
    private static JsonObject fixture(String name) throws Exception {
        try (var stream = EmbeddedIkReaderTest.class.getResourceAsStream("/models/" + name)) {
            assertNotNull(stream);
            return JsonParser.parseString(new String(stream.readAllBytes(), StandardCharsets.UTF_8)).getAsJsonObject();
        }
    }
    private static JsonObject ik(JsonObject input) { return input.getAsJsonObject("lattice").getAsJsonObject("ik"); }
    private static Model load(JsonObject input) {
        return KsgBbModelLoader.buildSkeletonAndGeometry(BbModelDefinition.parse(input.toString()),
                Map.of(), new MaterialSet(List.of(), List.of()));
    }
    private static List<IkDiagnostic> diagnostics(Model model) {
        return ((ModelComponentsData) model.getModelData()).components().ikDiagnostics();
    }
}
