package cn.kycraft.lattice.rendering.models.uml.dynamic.ik.codec;

import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.*;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.ResolvedJointDof.DofKind;
import org.junit.jupiter.api.Test;

/** Explicit authorization is part of the sole format, independent of the type preset. */
class IkAssetDofParserTest {
    private static final String SINGLE = """
            {"rotation":{"x":{"state":"LOCKED"},"y":{"state":"LOCKED"},
                         "z":{"state":"LIMITED","min":-90,"max":120}}}
            """;

    private static JsonObject input(JointType type, String dof, int count) {
        String solver = """
                "solver":{"algorithm":"lattice:dls","iterations":32,"damping":0.1,
                "max_translation_step":16,"characteristic_length":16,
                "variable_scales":%s,"seed_strategy":"current"},
                """.formatted(java.util.Collections.nCopies(count, 1).toString());
        JsonObject root = JsonParser.parseString(IkAssetParserMappingTest.base(
                "[{\"role\":\"base\",\"type\":\"FREE_ROTATION\"}]", solver, "")).getAsJsonObject();
        JsonObject joint = joint(root);
        joint.addProperty("type", type.name());
        joint.add("dof", JsonParser.parseString(dof));
        if (type == JointType.HINGE || type == JointType.PRISMATIC) {
            joint.add("axis", JsonParser.parseString("[0,0,1]"));
        }
        if (type == JointType.HINGE) {
            joint.add("reference_direction", JsonParser.parseString("[1,0,0]"));
        }
        return root;
    }

    private static JsonObject joint(JsonObject input) {
        return input.getAsJsonArray("chains").get(0).getAsJsonObject().getAsJsonArray("links").get(0).getAsJsonObject();
    }

    private static JointDefinition parse(JsonObject input) {
        var parsed = IkAssetParser.parse(input.toString());
        assertTrue(parsed.isSuccess(), parsed.diagnostics().toString());
        assertEquals(1, parsed.definition().orElseThrow().formatVersion());
        return parsed.definition().orElseThrow().chains().get(0).links().get(0);
    }

    private static void rejected(JsonObject input, IkDiagnostic.Code code, String path) {
        var parsed = IkAssetParser.parse(input.toString());
        assertFalse(parsed.isSuccess(), input.toString());
        var diagnostic = parsed.diagnostics().get(0);
        assertEquals(code, diagnostic.code(), diagnostic.toString());
        assertEquals(path, diagnostic.path(), diagnostic.toString());
    }

    @Test void threeStatesCompileInXyzOrderAndConvertOnce() {
        var input = input(JointType.FREE_ROTATION, """
                {"rotation":{"x":{"state":"FREE"},
                 "y":{"state":"LIMITED","min":-30,"max":45},"z":{"state":"LOCKED"}}}
                """, 2);
        JointDefinition joint = parse(input);
        assertEquals(JointReference.BIND, joint.reference());
        assertEquals(DofState.FREE, joint.dof().rotation().x().state());
        assertEquals(DofState.LOCKED, joint.dof().rotation().z().state());
        assertEquals((float) Math.toRadians(-30), joint.dof().rotation().y().min());
        assertEquals((float) Math.toRadians(45), joint.dof().rotation().y().max());
        assertEquals(DofKind.SPHERICAL, joint.resolveDof().kind());
        assertEquals(2, joint.resolveDof().activeCount());
        assertEquals(0, joint.resolveDof().axes().get(0).frameAxis());
        assertEquals(1, joint.resolveDof().axes().get(1).frameAxis());
    }

    @Test void explicitDofIsLegalOnEveryTypePreset() {
        for (JointType type : JointType.values()) {
            JointDefinition joint = parse(input(type, SINGLE, 1));
            assertEquals(DofKind.REVOLUTE, joint.resolveDof().kind(), type.toString());
            assertEquals(1, joint.resolveDof().activeCount());
        }
        JsonObject negative = input(JointType.HINGE, SINGLE, 1);
        joint(negative).add("axis", JsonParser.parseString("[0,0,-1]"));
        assertEquals(2, parse(negative).resolveDof().axes().get(0).frameAxis());
    }

    @Test void limitedIntervalsIncludeTheValidBoundaryCases() {
        for (int[] interval : new int[][] {{-180,180}, {-180,0}, {0,180}, {-30,45}}) {
            JsonObject root = input(JointType.FREE_ROTATION, SINGLE, 1);
            var z = joint(root).getAsJsonObject("dof").getAsJsonObject("rotation").getAsJsonObject("z");
            z.addProperty("min", interval[0]);
            z.addProperty("max", interval[1]);
            assertEquals((float) Math.toRadians(interval[0]), parse(root).dof().rotation().z().min());
            assertEquals((float) Math.toRadians(interval[1]), parse(root).dof().rotation().z().max());
        }
    }

    @Test void rejectsEveryInvalidLimitedIntervalBeforeBinding() {
        for (double[] interval : new double[][] {{0,0}, {-30,-30}, {1,30}, {-30,-1}, {10,-10},
                {-181,0}, {0,181}, {1e-100,30}, {-1e308,0}, {0,1e308}}) {
            JsonObject root = input(JointType.FREE_ROTATION, SINGLE, 1);
            var z = joint(root).getAsJsonObject("dof").getAsJsonObject("rotation").getAsJsonObject("z");
            z.addProperty("min", interval[0]);
            z.addProperty("max", interval[1]);
            rejected(root, IkDiagnostic.Code.INVALID_VALUE, "$.chains[0].links[0].dof.rotation.z");
        }
    }

    @Test void rejectsMissingBoundsAndBoundsOnFreeOrLocked() {
        for (String field : new String[] {"min", "max"}) {
            JsonObject root = input(JointType.FREE_ROTATION, SINGLE, 1);
            joint(root).getAsJsonObject("dof").getAsJsonObject("rotation").getAsJsonObject("z").remove(field);
            rejected(root, IkDiagnostic.Code.INVALID_VALUE, "$.chains[0].links[0].dof.rotation.z." + field);
            for (DofState state : new DofState[] {DofState.FREE, DofState.LOCKED}) {
                root = input(JointType.FREE_ROTATION, SINGLE, 1);
                var z = joint(root).getAsJsonObject("dof").getAsJsonObject("rotation").getAsJsonObject("z");
                z.addProperty("state", state.name());
                z.remove("min"); z.remove("max"); z.addProperty(field, 0);
                rejected(root, IkDiagnostic.Code.INVALID_VALUE, "$.chains[0].links[0].dof.rotation.z");
            }
        }
    }

    @Test void rejectsEmptyIncompleteAndUnknownDofShapes() {
        rejected(input(JointType.FREE_ROTATION, "{}", 1), IkDiagnostic.Code.INVALID_VALUE,
                "$.chains[0].links[0].dof");
        for (String channel : new String[] {"rotation", "translation"}) {
            for (String axis : new String[] {"x", "y", "z"}) {
                JsonObject root = input(JointType.FREE_ROTATION, SINGLE.replace("rotation", channel), 1);
                joint(root).getAsJsonObject("dof").getAsJsonObject(channel).remove(axis);
                rejected(root, IkDiagnostic.Code.INVALID_VALUE, "$.chains[0].links[0].dof." + channel + "." + axis);
            }
            JsonObject root = input(JointType.FREE_ROTATION, SINGLE.replace("rotation", channel), 1);
            joint(root).getAsJsonObject("dof").getAsJsonObject(channel).add("twist", new JsonObject());
            rejected(root, IkDiagnostic.Code.UNKNOWN_FIELD, "$.chains[0].links[0].dof." + channel + ".twist");
        }
        rejected(input(JointType.FREE_ROTATION, "{\"unknown\":{}}", 1), IkDiagnostic.Code.UNKNOWN_FIELD,
                "$.chains[0].links[0].dof.unknown");
        JsonObject root = input(JointType.FREE_ROTATION, SINGLE, 1);
        var z = joint(root).getAsJsonObject("dof").getAsJsonObject("rotation").getAsJsonObject("z");
        z.remove("state");
        rejected(root, IkDiagnostic.Code.INVALID_VALUE, "$.chains[0].links[0].dof.rotation.z.state");
        z.addProperty("state", "free");
        rejected(root, IkDiagnostic.Code.INVALID_VALUE, "$.chains[0].links[0].dof.rotation.z.state");
        z.addProperty("state", "LIMITED"); z.addProperty("soft", 0);
        rejected(root, IkDiagnostic.Code.UNKNOWN_FIELD, "$.chains[0].links[0].dof.rotation.z.soft");
    }

    @Test void rejectsScalarAndPresetLimitFieldsIncludingExplicitZeroOrNull() {
        for (String field : new String[] {"min", "max", "cone_angle", "twist_min", "twist_max",
                "legacy_euler_min", "legacy_euler_max"}) {
            JsonObject root = input(JointType.HINGE, SINGLE, 1);
            if (field.startsWith("legacy")) { joint(root).add(field, JsonParser.parseString("[0,0,0]")); }
            else if (field.startsWith("twist")) { joint(root).add(field, com.google.gson.JsonNull.INSTANCE); }
            else { joint(root).addProperty(field, 0); }
            rejected(root, IkDiagnostic.Code.INVALID_VALUE, "$.chains[0].links[0]." + field);
            if (field.equals("min") || field.equals("max")) {
                assertTrue(IkAssetParser.parse(root.toString()).diagnostics().get(0).message().contains("不能同时出现"));
            }
        }
    }

    @Test void rejectsInputReferenceAndMismatchedHingeAxesWithSpecificMessages() {
        JsonObject root = input(JointType.HINGE, SINGLE, 1);
        joint(root).addProperty("reference", "INPUT");
        rejected(root, IkDiagnostic.Code.INVALID_VALUE, "$.chains[0].links[0].reference");
        for (String axis : new String[] {"[0.6,0,0.8]", "[1,0,0]", "[0,0,0]"}) {
            root = input(JointType.HINGE, SINGLE, 1);
            joint(root).add("axis", JsonParser.parseString(axis));
            rejected(root, IkDiagnostic.Code.INVALID_VALUE, "$.chains[0].links[0].axis");
        }
        root = input(JointType.HINGE, SINGLE, 1); joint(root).remove("axis");
        rejected(root, IkDiagnostic.Code.INVALID_VALUE, "$.chains[0].links[0].axis");
        for (String reference : new String[] {"[0,0,1]", "[2,0,0]"}) {
            root = input(JointType.HINGE, SINGLE, 1);
            joint(root).add("reference_direction", JsonParser.parseString(reference));
            rejected(root, IkDiagnostic.Code.INVALID_VALUE, "$.chains[0].links[0].reference_direction");
        }
        root = input(JointType.HINGE, SINGLE, 1); joint(root).remove("reference_direction");
        rejected(root, IkDiagnostic.Code.INVALID_VALUE, "$.chains[0].links[0].reference_direction");
        root = input(JointType.HINGE, SINGLE, 2);
        joint(root).getAsJsonObject("dof").getAsJsonObject("rotation").getAsJsonObject("x").addProperty("state", "FREE");
        rejected(root, IkDiagnostic.Code.INVALID_VALUE, "$.chains[0].links[0].axis");
    }

    @Test void presetHingeStillRequiresBothScalarLimits() {
        for (String field : new String[] {"min", "max"}) {
            JsonObject root = input(JointType.HINGE, SINGLE, 1);
            joint(root).remove("dof"); joint(root).addProperty("min", -360); joint(root).addProperty("max", 360);
            assertEquals(1, parse(root).resolveDof().activeCount());
            joint(root).remove(field);
            rejected(root, IkDiagnostic.Code.INVALID_VALUE, "$.chains[0].links[0]." + field);
        }
    }

    @Test void translationAndMixedChannelsParseWithoutAddingRotationVariables() {
        JsonObject root = input(JointType.FREE_ROTATION, SINGLE, 1);
        var translation = JsonParser.parseString("""
                {"x":{"state":"LIMITED","min":-32,"max":16},
                 "y":{"state":"FREE"},"z":{"state":"LOCKED"}}
                """).getAsJsonObject();
        joint(root).getAsJsonObject("dof").add("translation", translation);
        root.getAsJsonArray("chains").get(0).getAsJsonObject().getAsJsonObject("solver")
                .add("variable_scales", JsonParser.parseString("[1,1,1]"));
        JointDefinition parsed = parse(root);
        assertEquals(-2f, parsed.dof().translation().x().min());
        assertEquals(1f, parsed.dof().translation().x().max());
        assertEquals(1, parsed.resolveDof().rotationCount());
        assertEquals(2, parsed.resolveDof().translationCount());
        assertEquals(3, parsed.resolveDof().activeCount());
        joint(root).getAsJsonObject("dof").remove("rotation");
        root.getAsJsonArray("chains").get(0).getAsJsonObject().getAsJsonObject("solver")
                .add("variable_scales", JsonParser.parseString("[1,1]"));
        assertEquals(DofKind.PRISMATIC, parse(root).resolveDof().kind());
    }

    @Test void prismaticAndMixedScalesUseTranslationVariablesAndSignedFrameAxes() {
        String slide = """
                {"translation":{"x":{"state":"LOCKED"},"y":{"state":"LOCKED"},
                 "z":{"state":"LIMITED","min":-32,"max":16}}}
                """;
        for (String axis : new String[] {"[0,0,1]", "[0,0,-1]"}) {
            JsonObject root = input(JointType.PRISMATIC, slide, 1);
            joint(root).add("axis", JsonParser.parseString(axis));
            var dof = parse(root).resolveDof();
            assertEquals(0, dof.rotationCount());
            assertEquals(1, dof.translationCount());
            assertEquals(-2f, dof.translationAxes().get(0).min());
            assertEquals(1f, dof.translationAxes().get(0).max());
            assertEquals(new org.joml.Vector3f(0, 0, 1), dof.translationAxes().get(0).boneLocalAxis());
        }
        for (String axis : new String[] {"[1,0,0]", "[0.6,0,0.8]"}) {
            JsonObject root = input(JointType.PRISMATIC, slide, 1);
            joint(root).add("axis", JsonParser.parseString(axis));
            rejected(root, IkDiagnostic.Code.INVALID_VALUE, "$.chains[0].links[0].axis");
        }
        JsonObject root = input(JointType.PRISMATIC, slide, 2);
        joint(root).getAsJsonObject("dof").add("rotation", JsonParser.parseString(SINGLE).getAsJsonObject().get("rotation"));
        assertEquals(2, parse(root).resolveDof().activeCount());
        var solver = root.getAsJsonArray("chains").get(0).getAsJsonObject().getAsJsonObject("solver");
        for (String scales : new String[] {"[]", "[1]", "[1,1,1]"}) {
            solver.add("variable_scales", JsonParser.parseString(scales));
            rejected(root, IkDiagnostic.Code.INVALID_VALUE, "$.chains[0].solver.variable_scales");
        }
        for (String field : new String[] {"min", "max"}) {
            root = input(JointType.PRISMATIC, slide, 1);
            joint(root).remove("dof");
            joint(root).addProperty("min", -32);
            joint(root).addProperty("max", 16);
            assertEquals(-2f, parse(root).min());
            joint(root).remove(field);
            rejected(root, IkDiagnostic.Code.INVALID_VALUE, "$.chains[0].links[0]." + field);
        }
    }

    @Test void allLockedParsesAndScalesCountIsTheCompiledVariableCount() {
        assertEquals(DofKind.FIXED, parse(input(JointType.FREE_ROTATION,
                SINGLE.replace("\"LIMITED\",\"min\":-90,\"max\":120", "\"LOCKED\""), 0)).resolveDof().kind());
        rejected(input(JointType.FREE_ROTATION, SINGLE, 2), IkDiagnostic.Code.INVALID_VALUE,
                "$.chains[0].solver.variable_scales");
        JsonObject root = input(JointType.FREE_ROTATION, SINGLE, 1);
        var solver = root.getAsJsonArray("chains").get(0).getAsJsonObject().getAsJsonObject("solver");
        for (String scale : new String[] {"[0]", "[-1]", "[1e308]"}) {
            solver.add("variable_scales", JsonParser.parseString(scale));
            assertFalse(IkAssetParser.parse(root.toString()).isSuccess());
        }
        root.addProperty("format_version", 2);
        rejected(root, IkDiagnostic.Code.UNSUPPORTED_VERSION, "$.format_version");
    }
}
