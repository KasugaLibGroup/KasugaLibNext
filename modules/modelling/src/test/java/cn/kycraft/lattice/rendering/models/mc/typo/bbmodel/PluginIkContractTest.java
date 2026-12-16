package cn.kycraft.lattice.rendering.models.mc.typo.bbmodel;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import cn.kycraft.lattice.rendering.models.mc.component.EmbeddedIkReader;
import cn.kycraft.lattice.rendering.models.mc.component.ModelComponentsData;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ModelInstance;
import cn.kycraft.lattice.rendering.models.uml.dynamic.SkeletonInstance;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.FailurePolicy;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.IkPose;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.IkSolveResult;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.IkSolveStatus;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.IkTargetInput;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.IkTaskMask;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.IkTaskWeights;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.JointDefinition;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.JointReference;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.JointType;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.PosePolicy;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.SourceKind;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.TargetMode;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.binding.BoundIkRig;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.compat.IkCompatibilityProfile;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.binding.IkRigBinder;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.codec.IkAssetParser;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.codec.IkDiagnostic;
import cn.kycraft.lattice.rendering.models.uml.math.Transform;
import cn.kycraft.lattice.rendering.models.uml.structure.Model;
import cn.kycraft.lattice.rendering.models.uml.structure.material.MaterialSet;
import cn.kycraft.lattice.rendering.models.uml.structure.skeleton.Bone;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/** Contract against an unmodified native export from the Blockbench plugin, not a generated rig. */
class PluginIkContractTest {
    private static final Set<String> ROLES = Set.of("j1", "j2", "j3", "j4", "j5", "j6", "tip", "goal");

    @Test
    void nativeExportMatchesPreTranslationOutputBits() throws Exception {
        JsonObject input = fixture();
        Model model = load(input);
        BoundIkRig rig = readRig(input, model);
        IkPose goal = reachableGoal(rig, new float[]{.35f, -.45f, .55f, .25f, -.30f, .20f});
        StringBuilder bits = new StringBuilder();
        try (ModelInstance instance = ModelInstance.forSimulation(model, null)) {
            SkeletonInstance pose = instance.getSkeletonInstance();
            var target = rig.definition().targets().getFirst();
            assertTrue(pose.setIkTarget(target.id(), IkTargetInput.fromTarget(goal, target)));
            pose.evaluatePoseTarget();
            IkSolveResult result = pose.ikRuntimeResults().get("arm");
            assertEquals(IkSolveStatus.SATISFIED, result.status(), result.toString());
            bits.append(result.status()).append(' ').append(result.iterationsUsed()).append(' ')
                    .append(result.workUnitsReserved()).append(' ')
                    .append(Long.toHexString(Double.doubleToRawLongBits(result.positionResidualBlocks().orElseThrow())))
                    .append(' ').append(Long.toHexString(Double.doubleToRawLongBits(result.orientationResidualRadians().orElseThrow())))
                    .append('\n');
            for (String role : List.of("j1", "j2", "j3", "j4", "j5", "j6", "tip")) {
                bits.append(role);
                for (float value : pose.getAbsoluteTransforms().get(rig.roleBindings().get(role)).transform().get(new float[16])) {
                    bits.append(' ').append(Integer.toHexString(Float.floatToRawIntBits(value)));
                }
                bits.append('\n');
            }
        }
        try (var baseline = getClass().getResourceAsStream("/models/plugin-six-hinge-pre-translation.bits")) {
            assertNotNull(baseline);
            String expected = new String(baseline.readAllBytes(), StandardCharsets.UTF_8)
                    .replace("\r\n", "\n").replace('\r', '\n');
            String actual = bits.toString().replace("\r\n", "\n").replace('\r', '\n');
            assertEquals(expected, actual);
        }
    }

    @Test
    void nativeExportDecodesBindsAndAttachesEveryRoleAndAuthoredField() throws Exception {
        JsonObject input = fixture();
        JsonObject ik = input.getAsJsonObject("lattice").getAsJsonObject("ik");
        JsonObject asset = ik.getAsJsonObject("asset");
        var parsed = IkAssetParser.parse(asset.toString());
        assertTrue(parsed.isSuccess(), parsed.diagnostics().toString());
        assertNoErrors(parsed.diagnostics());
        var definition = parsed.definition().orElseThrow();
        assertEquals(1, definition.formatVersion());
        assertEquals(8, definition.roles().size());
        assertEquals(ROLES, new HashSet<>(definition.roles()));
        assertEquals(ROLES, ik.getAsJsonObject("role_bindings").keySet());

        Model model = load(input); // ModelComponents.apply installs the reader's bound rig at build time.
        BoundIkRig rig = readRig(input, model);
        assertEquals(ROLES, rig.roleBindings().keySet());
        assertEquals(new HashSet<>(rig.definition().roles()), rig.roleBindings().keySet());
        for (var entry : ik.getAsJsonObject("role_bindings").entrySet()) {
            String uuid = entry.getValue().getAsString();
            JsonObject exportedBone = java.util.stream.StreamSupport.stream(
                    input.getAsJsonObject("lattice").getAsJsonArray("bones").spliterator(), false)
                    .map(value -> value.getAsJsonObject())
                    .filter(bone -> uuid.equals(bone.get("id").getAsString())).findFirst().orElseThrow();
            assertSame(model.getSkeleton().getBoneMap().get(exportedBone.get("name").getAsString()),
                    rig.roleBindings().get(entry.getKey()));
        }
        var rebound = IkRigBinder.bind(definition, model.getSkeleton(), rig.roleBindings());
        assertTrue(rebound.isSuccess(), rebound.diagnostics().toString());
        assertNoErrors(rebound.diagnostics());
        assertSame(model.getSkeleton(), rig.skeleton());
        assertEquals(ROLES, model.getSkeleton().getIkRig().roleBindings().keySet());
        assertTrue(model.getSkeleton().getIkRig().chains().stream().noneMatch(chain -> IkCompatibilityProfile.isLegacy(chain.definition())));

        assertEquals(1, definition.chains().size());
        var chain = definition.chains().getFirst();
        JsonObject raw = asset.getAsJsonArray("chains").get(0).getAsJsonObject();
        assertEquals(raw.get("id").getAsString(), chain.id());
        assertEquals(raw.get("root").getAsString(), chain.root());
        assertEquals(raw.get("effector_role").getAsString(), chain.effectorRole());
        assertEquals(raw.get("target_id").getAsString(), chain.targetId());
        assertEquals(FailurePolicy.KEEP_LAST_VALID, chain.failurePolicy());
        assertEquals(PosePolicy.COMPOSE, chain.posePolicy());
        assertNull(chain.terminalJoint());
        assertPose(raw.getAsJsonObject("effector_offset"), chain.effectorOffset());
        assertEquals(6, chain.links().size());
        for (int index = 0; index < 6; index++) {
            JointDefinition joint = chain.links().get(index);
            JsonObject authored = raw.getAsJsonArray("links").get(index).getAsJsonObject();
            assertEquals(authored.get("role").getAsString(), joint.role());
            assertEquals(JointType.HINGE, joint.type());
            assertEquals(JointReference.BIND, joint.reference());
            assertVector(authored.getAsJsonArray("axis"), joint.axis());
            assertVector(authored.getAsJsonArray("reference_direction"), joint.referenceDirection());
            assertQuaternion(authored.getAsJsonArray("frame_orientation"), joint.frameOrientation());
            assertEquals(Math.toRadians(authored.get("min").getAsDouble()), joint.min(), 1e-6);
            assertEquals(Math.toRadians(authored.get("max").getAsDouble()), joint.max(), 1e-6);
        }
        var solver = chain.solver();
        JsonObject settings = raw.getAsJsonObject("solver");
        assertEquals("lattice:dls", solver.algorithm());
        assertEquals(settings.get("position_tolerance").getAsDouble() / 16, solver.positionTolerance(), 1e-8);
        assertEquals(Math.toRadians(settings.get("orientation_tolerance").getAsDouble()), solver.orientationTolerance(), 1e-8);
        assertEquals(Math.toRadians(settings.get("max_rotation_step").getAsDouble()), solver.maxRotationStep(), 1e-7);
        assertEquals(settings.get("total_step_budget").getAsInt(), solver.totalStepBudget());
        assertEquals(settings.get("iterations").getAsInt(), solver.iterations());
        assertEquals(settings.get("damping").getAsFloat(), solver.damping());
        assertEquals(settings.get("max_translation_step").getAsDouble() / 16, solver.maxTranslationStep(), 1e-8);
        assertEquals(settings.get("characteristic_length").getAsDouble() / 16, solver.characteristicLength(), 1e-8);
        assertArrayEquals(new float[]{1, 1, 1, 1, 1, 1}, solver.variableScales(), 0f);
        assertEquals(settings.get("seed_strategy").getAsString(), solver.seedStrategy());
        assertEquals(1, definition.targets().size());
        var target = definition.targets().getFirst();
        JsonObject rawTarget = asset.getAsJsonArray("targets").get(0).getAsJsonObject();
        assertEquals(chain.targetId(), target.id());
        assertEquals(TargetMode.POSE, target.mode());
        assertEquals(SourceKind.BONE, target.sourceKind());
        assertEquals("goal", target.sourceRole());
        assertPose(rawTarget.getAsJsonObject("source_offset"), target.sourceOffset());
        assertEquals(new IkTaskMask(true, true, true, true, true, true), target.mask());
        assertEquals(new IkTaskWeights(1, 1), target.weights());
        assertTrue(definition.diamonds().isEmpty());
    }

    @Test
    void nativeExportSolvesNonzeroFullPoseWithOriginalDlsSettingsAndAllHingeLimits() throws Exception {
        JsonObject input = fixture();
        Model model = load(input);
        BoundIkRig rig = readRig(input, model);
        var chain = rig.chains().getFirst();
        // Independent FK composes bind locals and known legal angles, including the rotated mount/TCP.
        // The export and solver budget remain unchanged; no solver implementation is used to make the target.
        IkPose goal = reachableGoal(rig, new float[]{.35f, -.45f, .55f, .25f, -.30f, .20f});
        try (ModelInstance instance = ModelInstance.forSimulation(model, null)) {
            SkeletonInstance pose = instance.getSkeletonInstance();
            var target = rig.definition().targets().getFirst();
            assertTrue(pose.setIkTarget(target.id(), IkTargetInput.fromTarget(goal, target)));
            pose.evaluatePoseTarget();
            IkSolveResult result = pose.ikRuntimeResults().get("arm");
            assertNotNull(result);
            assertEquals(IkSolveStatus.SATISFIED, result.status(), result.toString());
            assertNoErrors(result.diagnostics());
            var settings = chain.definition().solver();
            double positionResidual = result.positionResidualBlocks().orElseThrow();
            double orientationResidual = result.orientationResidualRadians().orElseThrow();
            assertTrue(positionResidual <= settings.positionTolerance(), result.toString());
            assertTrue(orientationResidual <= settings.orientationTolerance(), result.toString());
            Transform tcp = pose.getAbsoluteTransforms().get(chain.effector()).copy()
                    .mul(poseTransform(chain.definition().effectorOffset()));
            double measuredPosition = tcp.getPosition().distance(goal.position());
            double measuredOrientation = orientationDistance(tcp.getRotation(), goal.orientation());
            assertTrue(measuredPosition <= settings.positionTolerance());
            assertTrue(measuredOrientation <= settings.orientationTolerance());
            assertEquals(positionResidual, measuredPosition, 1e-5);
            assertEquals(orientationResidual, measuredOrientation, 1e-5);
            assertTrue(result.iterationsUsed() > 0, "target must require an actual solve");
            assertTrue(result.iterationsUsed() <= settings.iterations());
            assertTrue(result.workUnitsReserved() <= settings.totalStepBudget());
            for (int index = 0; index < 6; index++) {
                JointDefinition joint = chain.definition().links().get(index);
                Bone bone = chain.links().get(index);
                Quaternionf local = pose.getAbsoluteTransforms().get(bone.getParent()).getRotation()
                        .conjugate().mul(pose.getAbsoluteTransforms().get(bone).getRotation());
                Quaternionf frame = joint.frameOrientation();
                Quaternionf jointRotation = new Quaternionf(frame).conjugate()
                        .mul(bone.getTransform().getRotation().conjugate()).mul(local).mul(frame).normalize();
                Vector3f zero = joint.referenceDirection();
                Vector3f rotatedZero = jointRotation.transform(new Vector3f(zero));
                float angle = (float) Math.atan2(joint.axis().dot(new Vector3f(zero).cross(rotatedZero)),
                        zero.dot(rotatedZero));
                assertTrue(angle >= joint.min() - 1e-5 && angle <= joint.max() + 1e-5,
                        joint.role() + " angle=" + angle + " limits=[" + joint.min() + "," + joint.max() + "]");
                assertTrue(orientationDistance(jointRotation, new Quaternionf().rotationAxis(angle, joint.axis())) < 1e-5,
                        joint.role() + " moved outside its hinge axis");
                System.out.println("PLUGIN_IK " + joint.role() + " angleRadians=" + angle);
            }
            System.out.println("PLUGIN_IK status=" + result.status() + " positionBlocks=" + measuredPosition
                    + " orientationRadians=" + measuredOrientation + " iterations=" + result.iterationsUsed());
        }
    }

    private static BoundIkRig readRig(JsonObject input, Model model) {
        var attachedDiagnostics = ((ModelComponentsData) model.getModelData()).components().ikDiagnostics();
        assertNoErrors(attachedDiagnostics);
        assertNotNull(model.getSkeleton().getIkRig(), attachedDiagnostics.toString());
        var read = EmbeddedIkReader.read(input, model.getSkeleton());
        assertTrue(read.rig().isPresent(), read.diagnostics().toString());
        assertNoErrors(read.diagnostics());
        return read.rig().orElseThrow();
    }

    private static IkPose reachableGoal(BoundIkRig rig, float[] angles) {
        var chain = rig.chains().getFirst();
        Transform tcp = bindAbsolute(chain.links().getFirst().getParent());
        for (int index = 0; index < angles.length; index++) {
            JointDefinition joint = chain.definition().links().get(index);
            assertTrue(angles[index] >= joint.min() && angles[index] <= joint.max());
            Quaternionf frame = joint.frameOrientation();
            tcp.mul(chain.links().get(index).getTransform().copy())
                    .mul(new Transform().mul(frame).mul(new Quaternionf().rotationAxis(angles[index], joint.axis()))
                            .mul(new Quaternionf(frame).conjugate()));
        }
        tcp.mul(chain.effector().getTransform().copy()).mul(poseTransform(chain.definition().effectorOffset()));
        return new IkPose(tcp.getPosition(), tcp.getRotation());
    }

    private static Transform bindAbsolute(Bone bone) {
        return bone == null ? new Transform() : bindAbsolute(bone.getParent()).mul(bone.getTransform().copy());
    }

    private static Transform poseTransform(IkPose pose) {
        return new Transform().translate(pose.position()).mul(pose.orientation());
    }

    private static double orientationDistance(Quaternionf actual, Quaternionf expected) {
        Quaternionf error = new Quaternionf(expected).mul(new Quaternionf(actual).conjugate()).normalize();
        return 2 * Math.atan2(Math.sqrt(error.x * error.x + error.y * error.y + error.z * error.z), Math.abs(error.w));
    }

    private static void assertNoErrors(List<IkDiagnostic> diagnostics) {
        assertTrue(diagnostics.stream().noneMatch(d -> d.severity() == IkDiagnostic.Severity.ERROR), diagnostics.toString());
    }

    private static void assertPose(JsonObject raw, IkPose pose) {
        assertVector(raw.getAsJsonArray("position"), new Vector3f(pose.position()).mul(16));
        assertQuaternion(raw.getAsJsonArray("orientation"), pose.orientation());
    }

    private static void assertVector(JsonArray raw, Vector3f actual) {
        assertEquals(raw.get(0).getAsFloat(), actual.x, 1e-6);
        assertEquals(raw.get(1).getAsFloat(), actual.y, 1e-6);
        assertEquals(raw.get(2).getAsFloat(), actual.z, 1e-6);
    }

    private static void assertQuaternion(JsonArray raw, Quaternionf actual) {
        assertEquals(raw.get(0).getAsFloat(), actual.x, 1e-6);
        assertEquals(raw.get(1).getAsFloat(), actual.y, 1e-6);
        assertEquals(raw.get(2).getAsFloat(), actual.z, 1e-6);
        assertEquals(raw.get(3).getAsFloat(), actual.w, 1e-6);
    }

    private static JsonObject fixture() throws Exception {
        try (var stream = PluginIkContractTest.class.getResourceAsStream("/models/ik-six-hinge.bbmodel")) {
            assertNotNull(stream);
            return JsonParser.parseString(new String(stream.readAllBytes(), StandardCharsets.UTF_8)).getAsJsonObject();
        }
    }

    private static Model load(JsonObject input) {
        return KsgBbModelLoader.buildSkeletonAndGeometry(BbModelDefinition.parse(input.toString()),
                Map.of(), new MaterialSet(List.of(), List.of()));
    }
}
