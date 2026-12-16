package test.lattice.modelling;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.serialization.JsonOps;
import cn.kycraft.lattice.rendering.models.mc.typo.bbmodel.KsgBbModelLoader;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ModelInstance;
import cn.kycraft.lattice.rendering.models.uml.dynamic.SkeletonInstance;
import cn.kycraft.lattice.rendering.models.uml.dynamic.fsm.Pose;
import cn.kycraft.lattice.rendering.models.uml.dynamic.fsm.TransformLerp;
import cn.kycraft.lattice.rendering.models.uml.dynamic.fsm.codec.LayerDefinition;
import cn.kycraft.lattice.rendering.models.uml.dynamic.fsm.codec.StateDefinition;
import cn.kycraft.lattice.rendering.models.uml.dynamic.fsm.codec.StateMachineDefinition;
import cn.kycraft.lattice.rendering.models.uml.dynamic.fsm.codec.TransitionDefinition;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.IkSolveResult;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.IkSolveStatus;
import cn.kycraft.lattice.rendering.models.uml.math.Transform;
import cn.kycraft.lattice.rendering.models.uml.structure.Model;
import cn.kycraft.lattice.rendering.models.uml.structure.skeleton.Bone;
import cn.kycraft.lattice.rendering.models.mc.dynamic.fsm.StateMachineDefinitionLoader;
import net.minecraft.resources.ResourceLocation;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Pure-JVM checks for the data-driven IK arm state machine: the shipped file decodes to the expected
 * six-state/two-trigger-cycle definition, the BONE target pose is satisfied for every state, and a
 * cross-fade linearly moves the target between adjacent poses while IK keeps tracking it.
 */
class IkArmDemoStateMachineTest {

    private static final String MODEL_RESOURCE =
            "assets/lattice/models/components/ik_arm.bbmodel";
    private static final String MACHINE_RESOURCE =
            "data/lattice/state_machines/ik_arm_demo.json";
    private static final float BLOCK_X = 10f, BLOCK_Y = 64f, BLOCK_Z = 10f;
    private static final float ORIGIN_X = BLOCK_X + 0.5f, ORIGIN_Y = BLOCK_Y, ORIGIN_Z = BLOCK_Z + 0.5f;
    private static final List<String> STATE_IDS = List.of("p0", "p1", "p2", "p3", "p4", "p5");

    @Test
    void shippedStateMachineFileDescribesSixTriggeredPoseTransitions() throws Exception {
        JsonElement root = JsonParser.parseString(readResource(MACHINE_RESOURCE,
                "modules/modelling/src/contentTesting/resources/" + MACHINE_RESOURCE));
        StateMachineDefinitionLoader.DecodedFile decoded = StateMachineDefinitionLoader.decodeFile(root);
        assertEquals(List.of(), decoded.errors(), "shipped state machine file must decode cleanly");

        JsonElement element = root.getAsJsonObject().getAsJsonArray("state_machines").get(0);
        StateMachineDefinition definition = StateMachineDefinition.CODEC
                .parse(JsonOps.INSTANCE, element)
                .getOrThrow(error -> new AssertionError("state machine decode failed: " + error));

        assertEquals("lattice:ik_arm_demo", definition.id().toString());
        assertEquals(1, definition.stateVars().size());
        var nextVar = definition.stateVars().getFirst();
        assertEquals("next", nextVar.name());
        assertEquals("lattice:ik_arm/next", nextVar.reference().orElseThrow());
        assertTrue(nextVar.ephemeral(), "'next' must be a tick-scoped trigger");

        assertEquals(1, definition.layers().size());
        LayerDefinition layer = definition.layers().getFirst();
        assertEquals("arm", layer.id());
        assertEquals("p0", layer.initialState());
        assertEquals(6, layer.states().size());
        for (int i = 0; i < STATE_IDS.size(); i++) {
            StateDefinition state = layer.states().get(i);
            assertEquals(STATE_IDS.get(i), state.id());
            Pose.Bone bone = state.pose().toPose().bones().get("arm_goal");
            assertNotNull(bone, "state " + state.id() + " must pose arm_goal");
            assertEquals("replace", state.pose().bones().getFirst().mode());
        }

        assertEquals(6, layer.transitions().size());
        for (int i = 0; i < layer.transitions().size(); i++) {
            TransitionDefinition transition = layer.transitions().get(i);
            String from = STATE_IDS.get(i);
            String to = STATE_IDS.get((i + 1) % STATE_IDS.size());
            assertEquals(from + "_to_" + to, transition.id());
            assertEquals(from, transition.from());
            assertEquals(to, transition.to());
            assertEquals("next", transition.triggerOn().orElseThrow());
            assertEquals(1.0f, transition.crossFadeSeconds(), 1e-6f);
            assertFalse(transition.whenComplete());
        }

        // The authored deltas are relative to the arm_goal bind pivot and land on the demo pose table.
        Model model = loadModel();
        Bone goalBone = model.getSkeleton().getBoneMap().get("arm_goal");
        assertNotNull(goalBone);
        Vector3f pivot = model.getSkeleton().getBindingAbsolute(goalBone).getPosition();
        for (int i = 0; i < STATE_IDS.size(); i++) {
            Vector3f target = new Vector3f(pivot).add(stateTransform(definition, i).getPosition());
            assertEquals(0.0, target.distance(IkArmPoses.POSES.get(i).offset()), 2e-3,
                    "state p" + i + " translate must equal pose offset - pivot");
        }
    }

    @Test
    void boneTargetIsSatisfiedForEveryStateWithoutExplicitTarget() throws Exception {
        Model model = loadModel();
        StateMachineDefinition definition = loadDefinition();
        Bone goalBone = model.getSkeleton().getBoneMap().get("arm_goal");
        assertNotNull(goalBone);
        var chain = model.getSkeleton().getIkRig().chain("arm").orElseThrow();
        Bone effector = chain.effector();
        double posTol = chain.definition().solver().positionTolerance();
        double oriOrientTol = chain.definition().solver().orientationTolerance();

        try (ModelInstance instance = ModelInstance.forSimulation(model,
                new Transform().translate(ORIGIN_X, ORIGIN_Y, ORIGIN_Z))) {
            SkeletonInstance pose = instance.getSkeletonInstance();
            assertTrue(pose.setIkEnabled("arm", true));
            for (int i = 0; i < STATE_IDS.size(); i++) {
                assertTrue(pose.transform("arm_goal", stateTransform(definition, i)));
                pose.evaluatePoseTarget();

                IkSolveResult result = pose.ikResults().get("arm");
                assertNotNull(result, "state p" + i + " produced no IK result");
                assertEquals(IkSolveStatus.SATISFIED, result.status(),
                        "state p" + i + " failed with BONE target: " + result);

                IkArmPoses.Pose demo = IkArmPoses.POSES.get(i);
                Vector3f expectedTarget = new Vector3f(ORIGIN_X, ORIGIN_Y, ORIGIN_Z).add(demo.offset());
                Transform goalTransform = pose.getAbsoluteTransforms().get(goalBone);
                assertEquals(0.0, goalTransform.getPosition().distance(expectedTarget), 2e-2,
                        "state p" + i + " arm_goal world position mismatch");
                Quaternionf expectedOrientation = demo.orientation() == null
                        ? new Quaternionf() : demo.orientation();
                assertTrue(Math.abs(goalTransform.getRotation().dot(expectedOrientation)) > 0.9999f,
                        "state p" + i + " arm_goal orientation mismatch");

                double posResidual = result.positionResidualBlocks().orElseThrow();
                assertTrue(posResidual <= posTol,
                        "state p" + i + " pos residual " + posResidual + " exceeds " + posTol);
                assertEquals(0.0, pose.getAbsoluteTransforms().get(effector).getPosition()
                        .distance(goalTransform.getPosition()), posTol + 1e-3,
                        "state p" + i + " effector must follow the BONE target");
                double oriResidual = result.orientationResidualRadians().orElseThrow();
                assertTrue(oriResidual <= oriOrientTol,
                        "state p" + i + " orientation residual " + oriResidual + " exceeds " + oriOrientTol);
                Quaternionf solvedOrientation = pose.getAbsoluteTransforms().get(effector).getRotation();
                assertTrue(Math.abs(solvedOrientation.dot(expectedOrientation))
                                > (float) Math.cos(oriOrientTol / 2.0),
                        "state p" + i + " effector orientation must follow arm_goal");
            }
        }
    }

    @Test
    void crossFadeMovesTheBoneTargetLinearlyAndIkTracksIt() throws Exception {
        Model model = loadModel();
        StateMachineDefinition definition = loadDefinition();
        Bone goalBone = model.getSkeleton().getBoneMap().get("arm_goal");
        assertNotNull(goalBone);
        Vector3f pivot = model.getSkeleton().getBindingAbsolute(goalBone).getPosition();
        var chain = model.getSkeleton().getIkRig().chain("arm").orElseThrow();
        double posTol = chain.definition().solver().positionTolerance();

        for (int[] pair : new int[][]{{0, 1}, {3, 4}, {4, 5}}) {
            Transform from = stateTransform(definition, pair[0]);
            Transform to = stateTransform(definition, pair[1]);
            Vector3f fromTarget = new Vector3f(ORIGIN_X, ORIGIN_Y, ORIGIN_Z).add(pivot).add(from.getPosition());
            Vector3f toTarget = new Vector3f(ORIGIN_X, ORIGIN_Y, ORIGIN_Z).add(pivot).add(to.getPosition());
            try (ModelInstance instance = ModelInstance.forSimulation(model,
                    new Transform().translate(ORIGIN_X, ORIGIN_Y, ORIGIN_Z))) {
                SkeletonInstance pose = instance.getSkeletonInstance();
                assertTrue(pose.setIkEnabled("arm", true));

                for (int step = 0; step <= 10; step++) {
                    float alpha = step / 10f;
                    Transform blended = new Transform();
                    TransformLerp.lerp(from, to, alpha, blended);
                    assertTrue(pose.transform("arm_goal", blended));
                    pose.evaluatePoseTarget();

                    IkSolveResult result = pose.ikResults().get("arm");
                    assertNotNull(result);
                    assertEquals(IkSolveStatus.SATISFIED, result.status(),
                            "transition p" + pair[0] + "->p" + pair[1] + " at alpha " + alpha
                                    + " failed: " + result);

                    Transform goalTransform = pose.getAbsoluteTransforms().get(goalBone);
                    Vector3f expectedTarget = fromTarget.lerp(toTarget, alpha, new Vector3f());
                    assertEquals(0.0, goalTransform.getPosition().distance(expectedTarget), 1e-3,
                            "intermediate target must lie on the linear segment (alpha " + alpha + ")");
                    assertTrue(result.positionResidualBlocks().orElseThrow() <= posTol,
                            "IK position residual at alpha " + alpha);
                    assertEquals(0.0, pose.getAbsoluteTransforms().get(chain.effector())
                            .getPosition().distance(expectedTarget), posTol + 1e-3,
                            "effector must follow the moving target at alpha " + alpha);
                }
            }
        }
    }

    private static StateMachineDefinition loadDefinition() throws Exception {
        JsonObject root = JsonParser.parseString(readResource(MACHINE_RESOURCE,
                "modules/modelling/src/contentTesting/resources/" + MACHINE_RESOURCE)).getAsJsonObject();
        return StateMachineDefinition.CODEC
                .parse(JsonOps.INSTANCE, root.getAsJsonArray("state_machines").get(0))
                .getOrThrow(error -> new AssertionError("state machine decode failed: " + error));
    }

    private static Transform stateTransform(StateMachineDefinition definition, int index) {
        StateDefinition state = definition.layers().getFirst().states().get(index);
        return state.pose().toPose().bones().get("arm_goal").transform().copy();
    }

    private static Model loadModel() throws Exception {
        String json = readResource(MODEL_RESOURCE,
                "modules/modelling/src/contentTesting/resources/" + MODEL_RESOURCE);
        return KsgBbModelLoader.loadGeometry(
                ResourceLocation.fromNamespaceAndPath("lattice", "models/components/ik_arm.bbmodel"), json);
    }

    private static String readResource(String resource, String workingTreeRelative) throws Exception {
        InputStream stream = IkArmDemoStateMachineTest.class.getClassLoader().getResourceAsStream(resource);
        if (stream != null) {
            try (stream) {
                return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
            }
        }
        for (Path dir = Path.of(System.getProperty("user.dir")); dir != null; dir = dir.getParent()) {
            Path candidate = dir.resolve(workingTreeRelative);
            if (Files.exists(candidate)) return Files.readString(candidate);
        }
        throw new IllegalStateException("cannot locate contentTesting " + resource);
    }
}
