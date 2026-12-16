package test.lattice.modelling;

import com.google.gson.JsonParser;
import cn.kycraft.lattice.rendering.models.mc.typo.bbmodel.KsgBbModelLoader;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ModelInstance;
import cn.kycraft.lattice.rendering.models.uml.dynamic.SkeletonInstance;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.IkSolveResult;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.IkSolveStatus;
import cn.kycraft.lattice.rendering.models.uml.math.Transform;
import cn.kycraft.lattice.rendering.models.uml.structure.Model;
import cn.kycraft.lattice.rendering.models.uml.structure.skeleton.Bone;
import net.minecraft.resources.ResourceLocation;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

/** Pure-JVM reachability of every demo pose on the real {@code ik_arm.bbmodel} asset. */
class IkArmDemoPoseTest {

    private static final String MODEL_RESOURCE =
            "assets/lattice/models/components/ik_arm.bbmodel";
    private static final float BLOCK_X = 10f, BLOCK_Y = 64f, BLOCK_Z = 10f;
    private static final float ORIGIN_X = BLOCK_X + 0.5f, ORIGIN_Y = BLOCK_Y, ORIGIN_Z = BLOCK_Z + 0.5f;

    @Test
    void everyDemoPoseIsSatisfiedWithinSolverTolerance() throws Exception {
        String json = readModel();
        assertTrue(json.contains("\"ik\""), "contentTesting model must carry the lattice IK asset");
        Model model = KsgBbModelLoader.loadGeometry(
                ResourceLocation.fromNamespaceAndPath("lattice", "models/components/ik_arm.bbmodel"), json);
        assertNotNull(model.getSkeleton().getIkRig(), "embedded IK rig must be bound");
        assertTrue(model.getSkeleton().getIkRig().chain("arm").isPresent(), "chain id must be 'arm'");
        var chainDef = model.getSkeleton().getIkRig().chain("arm").orElseThrow().definition();
        double posTol = chainDef.solver().positionTolerance();
        double oriOrientTol = chainDef.solver().orientationTolerance();
        Bone effector = model.getSkeleton().getIkRig().chain("arm").orElseThrow().effector();

        assertTrue(IkArmPoses.POSES.size() >= 6);
        try (ModelInstance instance = ModelInstance.forSimulation(model,
                new Transform().translate(ORIGIN_X, ORIGIN_Y, ORIGIN_Z))) {
            SkeletonInstance pose = instance.getSkeletonInstance();
            for (int index = 0; index < IkArmPoses.POSES.size(); index++) {
                IkArmPoses.Pose demo = IkArmPoses.POSES.get(index);
                assertTrue(pose.setIkEnabled("arm", true), "chain 'arm' must exist for enable");
                assertTrue(pose.setIkTarget("arm", demo.targetAt(ORIGIN_X, ORIGIN_Y, ORIGIN_Z)),
                        "chain 'arm' must accept target for pose " + index + " (" + demo.label() + ")");
                pose.evaluatePoseTarget();
                IkSolveResult result = pose.ikResults().get("arm");
                assertNotNull(result, "pose " + index + " produced no IK result");
                assertEquals(IkSolveStatus.SATISFIED, result.status(),
                        "pose " + index + " (" + demo.label() + ") failed: " + result);
                Vector3f expected = demo.poseAt(ORIGIN_X, ORIGIN_Y, ORIGIN_Z).position();
                double posResidual = result.positionResidualBlocks().orElseThrow();
                assertTrue(posResidual <= posTol,
                        "pose " + index + " pos residual " + posResidual + " exceeds " + posTol);
                assertEquals(0.0, pose.getAbsoluteTransforms().get(effector).getPosition().distance(expected),
                        posTol + 1e-3, "jaw: solved effector position should be inside tolerance");
                if (demo.orientation() != null) {
                    double oriResidual = result.orientationResidualRadians().orElseThrow();
                    assertTrue(oriResidual <= oriOrientTol,
                            "pose " + index + " orientation residual " + oriResidual + " exceeds " + oriOrientTol);
                    Quaternionf solved = pose.getAbsoluteTransforms().get(effector).getRotation();
                    assertTrue(Math.abs(solved.dot(demo.orientation())) > (float) Math.cos(oriOrientTol / 2.0),
                            "pose " + index + " effector orientation did not follow the goal");
                }
            }
        }
    }

    @Test
    void demoAssetDeclaresExplicitRotationDofPerLink() throws Exception {
        var root = JsonParser.parseString(readModel()).getAsJsonObject();
        var lattice = root.getAsJsonObject("lattice");
        assertEquals(lattice, root.getAsJsonObject("unhandled_root_fields").getAsJsonObject("lattice"),
                "root lattice and unhandled_root_fields backup must stay identical");
        var links = lattice.getAsJsonObject("ik").getAsJsonObject("asset").getAsJsonArray("chains")
                .get(0).getAsJsonObject().getAsJsonArray("links");
        assertEquals(6, links.size());
        for (var element : links) {
            var link = element.getAsJsonObject();
            assertFalse(link.has("min") || link.has("max"), "explicit DOF must replace scalar min/max");
            var rotation = link.getAsJsonObject("dof").getAsJsonObject("rotation");
            var axis = link.getAsJsonArray("axis");
            String expected = axis.get(0).getAsInt() != 0 ? "x" : axis.get(1).getAsInt() != 0 ? "y" : "z";
            int limited = 0;
            for (String name : new String[]{"x", "y", "z"}) {
                var def = rotation.getAsJsonObject(name);
                if ("LIMITED".equals(def.get("state").getAsString())) {
                    limited++;
                    assertEquals(expected, name);
                    assertEquals(-180, def.get("min").getAsInt());
                    assertEquals(180, def.get("max").getAsInt());
                } else {
                    assertEquals("LOCKED", def.get("state").getAsString());
                    assertFalse(def.has("min") || def.has("max"), "LOCKED axes must omit bounds");
                }
            }
            assertEquals(1, limited, "each hinge link needs exactly one LIMITED rotation axis");
        }
    }

    @Test
    void realIkArmAssetProducesGeometryDespiteHavingNoTextures() throws Exception {
        Model model = KsgBbModelLoader.loadGeometry(
                ResourceLocation.fromNamespaceAndPath("lattice", "models/components/ik_arm.bbmodel"), readModel());
        assertTrue(model.getMeshes().length > 0, "ik_arm.bbmodel must produce renderable meshes");
        assertTrue(model.getVertices().length > 0, "ik_arm.bbmodel must produce vertices");
        for (var vertex : model.getVertices()) {
            assertNotNull(vertex.getBinding(), "every ik_arm vertex must be bound to a bone");
        }
    }

    @Test
    void disablingIkReturnsToAuthoredPoseAndReenablingResolvesAgain() throws Exception {
        Model model = KsgBbModelLoader.loadGeometry(
                ResourceLocation.fromNamespaceAndPath("lattice", "models/components/ik_arm.bbmodel"), readModel());
        try (ModelInstance instance = ModelInstance.forSimulation(model, new Transform())) {
            SkeletonInstance pose = instance.getSkeletonInstance();
            var chain = model.getSkeleton().getIkRig().chain("arm").orElseThrow();
            assertTrue(pose.setIkEnabled("arm", false));
            pose.evaluatePoseTarget();
            assertEquals(IkSolveStatus.DISABLED, pose.ikResults().get("arm").status());
            Vector3f authored = pose.getAbsoluteTransforms().get(chain.effector()).getPosition();
            assertTrue(pose.setIkEnabled("arm", true));
            IkArmPoses.Pose forward = IkArmPoses.POSES.get(1);
            assertTrue(pose.setIkTarget("arm", forward.targetAt(0, 0, 0)));
            pose.evaluatePoseTarget();
            assertEquals(IkSolveStatus.SATISFIED, pose.ikResults().get("arm").status());
            assertTrue(pose.getAbsoluteTransforms().get(chain.effector()).getPosition()
                    .distance(authored) > 0.5f);
            assertTrue(pose.setIkEnabled("arm", false));
            pose.evaluatePoseTarget();
            assertEquals(IkSolveStatus.DISABLED, pose.ikResults().get("arm").status());
            assertEquals(authored, pose.getAbsoluteTransforms().get(chain.effector()).getPosition());
            assertTrue(pose.setIkEnabled("arm", true));
            pose.evaluatePoseTarget();
            assertEquals(IkSolveStatus.SATISFIED, pose.ikResults().get("arm").status());
        }
    }

    private static String readModel() throws Exception {
        InputStream stream = IkArmDemoPoseTest.class.getClassLoader().getResourceAsStream(MODEL_RESOURCE);
        if (stream != null) {
            try (stream) {
                return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
            }
        }
        Path relative = Path.of("modules/modelling/src/contentTesting/resources", MODEL_RESOURCE);
        for (Path dir = Path.of(System.getProperty("user.dir")); dir != null; dir = dir.getParent()) {
            Path candidate = dir.resolve(relative);
            if (Files.exists(candidate)) return Files.readString(candidate);
        }
        throw new IllegalStateException("cannot locate contentTesting " + MODEL_RESOURCE);
    }
}
