package cn.kycraft.lattice.rendering.models.uml.dynamic.ik.codec;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.Test;

import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.IkAssetDefinition;

/** 严格输入分类：语法、字符编码、重复键、未知字段、形状、默认值缺失和资源上限。 */
class IkAssetParserDiagnosticsTest {

    static final String FREE_LINKS = """
            [{"role": "base", "type": "FREE_ROTATION"},
             {"role": "arm", "type": "FREE_ROTATION"}]""";

    static final String BONE_TARGET = """
            {"id": "goal_target", "mode": "POSITION", "source_kind": "BONE", "source_role": "goal"}""";

    static String minimalWith(String links, String chainExtra, String target) {
        return """
                {
                  "format_version": 1,
                  "units": {"length": "pixel", "angle": "degree"},
                  "roles": ["base", "arm", "tip", "goal"],
                  "chains": [{
                    "id": "support", "root": "base", "links": %s,
                    "effector_role": "tip", "target_id": "goal_target"%s
                  }],
                  "targets": [%s]
                }
                """.formatted(links, chainExtra, target);
    }

    static String minimal() {
        return minimalWith(FREE_LINKS, "", BONE_TARGET);
    }

    private static IkDiagnostic errorFor(IkParseResult result) {
        assertFalse(result.isSuccess(), () -> "expected failure but parsed: " + result.definition());
        assertTrue(result.definition().isEmpty(), "failed result must not carry a definition");
        assertFalse(result.diagnostics().isEmpty(), "failed result must carry a diagnostic");
        IkDiagnostic diagnostic = result.diagnostics().get(0);
        assertEquals(IkDiagnostic.Severity.ERROR, diagnostic.severity());
        assertTrue(diagnostic.path().startsWith("$"), () -> "unexpected path: " + diagnostic.path());
        assertFalse(diagnostic.message().isBlank());
        return diagnostic;
    }

    private static IkDiagnostic errorFor(String json) {
        return errorFor(IkAssetParser.parse(json, IkParseOptions.defaults()));
    }

    private static void assertCode(String json, IkDiagnostic.Code code) {
        IkDiagnostic diagnostic = errorFor(json);
        assertEquals(code, diagnostic.code(), () -> diagnostic.toString());
    }

    // ------------------------------------------------------------------ null / 词法

    @Test
    void classifiesNullInputsAndOptions() {
        assertCodeValue(IkAssetParser.parse((String) null), IkDiagnostic.Code.INVALID_VALUE);
        assertCodeValue(IkAssetParser.parse((byte[]) null), IkDiagnostic.Code.INVALID_VALUE);
        assertCodeValue(IkAssetParser.parse(minimal(), null), IkDiagnostic.Code.INVALID_VALUE);
        assertCodeValue(IkAssetParser.parse((byte[]) null, IkParseOptions.defaults()),
                IkDiagnostic.Code.INVALID_VALUE);
    }

    private static void assertCodeValue(IkParseResult result, IkDiagnostic.Code code) {
        assertEquals(code, errorFor(result).code());
    }

    @Test
    void rejectsEmptyTruncatedAndTrailingJson() {
        assertCode("", IkDiagnostic.Code.MALFORMED_JSON);
        assertCode("   \n\t ", IkDiagnostic.Code.MALFORMED_JSON);
        assertCode("{\"format_version\": 1", IkDiagnostic.Code.MALFORMED_JSON);
        assertCode(minimal() + "{}", IkDiagnostic.Code.MALFORMED_JSON);
    }

    @Test
    void rejectsNonObjectTopLevel() {
        assertCode("null", IkDiagnostic.Code.INVALID_VALUE);
        assertCode("[]", IkDiagnostic.Code.INVALID_VALUE);
        assertCode("\"asset\"", IkDiagnostic.Code.INVALID_VALUE);
        assertCode("1", IkDiagnostic.Code.INVALID_VALUE);
    }

    @Test
    void rejectsCommentsUnquotedKeysAndSingleQuotes() {
        assertCode("{\"format_version\": 1 /* comment */}", IkDiagnostic.Code.MALFORMED_JSON);
        assertCode("{format_version: 1}", IkDiagnostic.Code.MALFORMED_JSON);
        assertCode("{'format_version': 1}", IkDiagnostic.Code.MALFORMED_JSON);
    }

    @Test
    void rejectsNanInfinityAndFloatOverflow() {
        String solver = """
                , "solver": {"algorithm": "lattice:caliko", "position_tolerance": %s}""";
        assertCode(minimalWith(FREE_LINKS, solver.formatted("NaN"), BONE_TARGET),
                IkDiagnostic.Code.MALFORMED_JSON);
        assertCode(minimalWith(FREE_LINKS, solver.formatted("Infinity"), BONE_TARGET),
                IkDiagnostic.Code.MALFORMED_JSON);
        assertCode(minimalWith(FREE_LINKS, solver.formatted("1e999"), BONE_TARGET),
                IkDiagnostic.Code.MALFORMED_JSON);
        assertCode(minimalWith(FREE_LINKS, solver.formatted("1e42"), BONE_TARGET),
                IkDiagnostic.Code.INVALID_VALUE);
        assertCode(minimalWith(FREE_LINKS, solver.formatted("\"NaN\""), BONE_TARGET),
                IkDiagnostic.Code.INVALID_VALUE);
    }

    // ------------------------------------------------------------------ 版本 / units

    @Test
    void rejectsMissingAndUnsupportedVersion() {
        assertCode(minimal().replace("\"format_version\": 1,", ""), IkDiagnostic.Code.INVALID_VALUE);
        assertCode(minimal().replace("\"format_version\": 1", "\"format_version\": 2"),
                IkDiagnostic.Code.UNSUPPORTED_VERSION);
        assertCode(minimal().replace("\"format_version\": 1", "\"format_version\": 0"),
                IkDiagnostic.Code.UNSUPPORTED_VERSION);
        assertCode(minimal().replace("\"format_version\": 1", "\"format_version\": \"1\""),
                IkDiagnostic.Code.INVALID_VALUE);
    }

    @Test
    void requiresExactlyPixelAndDegreeUnits() {
        assertCode(minimal().replace("\"units\": {\"length\": \"pixel\", \"angle\": \"degree\"},", ""),
                IkDiagnostic.Code.INVALID_VALUE);
        assertCode(minimal().replace("\"length\": \"pixel\"", "\"length\": \"block\""),
                IkDiagnostic.Code.INVALID_VALUE);
        assertCode(minimal().replace("\"angle\": \"degree\"", "\"angle\": \"radian\""),
                IkDiagnostic.Code.INVALID_VALUE);
        assertCode(minimal().replace("\"angle\": \"degree\"", "\"angle\": \"DEGREE\""),
                IkDiagnostic.Code.INVALID_VALUE);
        assertCode(minimal().replace("\"length\": \"pixel\",", ""), IkDiagnostic.Code.INVALID_VALUE);
        assertCode(minimal().replace("\"angle\": \"degree\"", "\"angle\": \"degree\", \"extra\": 1"),
                IkDiagnostic.Code.UNKNOWN_FIELD);
    }

    // ------------------------------------------------------------------ 重复键

    @Test
    void rejectsDuplicateKeysAtEveryDepth() {
        assertEquals(IkDiagnostic.Code.DUPLICATE_KEY,
                errorFor(minimal().replace("\"format_version\": 1,", "\"format_version\": 1, \"format_version\": 1,"))
                        .code());
        assertEquals("$.format_version",
                errorFor(minimal().replace("\"format_version\": 1,", "\"format_version\": 1, \"format_version\": 1,"))
                        .path());

        String links = """
                [{"role": "base", "type": "HINGE", "axis": [0, 1, 0], "reference_direction": [1, 0, 0],
                  "min": 0, "min": 1, "max": 1}]""";
        IkDiagnostic jointDuplicate = errorFor(minimalWith(links, "", BONE_TARGET));
        assertEquals(IkDiagnostic.Code.DUPLICATE_KEY, jointDuplicate.code());
        assertEquals("$.chains[0].links[0].min", jointDuplicate.path());

        String target = """
                {"id": "goal_target", "mode": "POSITION", "source_kind": "BONE", "source_role": "goal",
                 "mask": {"px": true, "py": true, "pz": true, "rx": false, "ry": false, "rz": false, "px": true}}""";
        assertEquals("$.targets[0].mask.px",
                errorFor(minimalWith(FREE_LINKS, "", target)).path());

        String offset = """
                , "effector_offset": {"position": [0, 0, 0], "position": [0, 0, 0],
                                       "orientation": [0, 0, 0, 1]}""";
        assertEquals("$.chains[0].effector_offset.position",
                errorFor(minimalWith(FREE_LINKS, offset, BONE_TARGET)).path());

        String solver = """
                , "solver": {"algorithm": "lattice:caliko", "algorithm": "lattice:caliko",
                              "outer_passes": 8, "fabrik_iterations": 16}""";
        assertEquals("$.chains[0].solver.algorithm",
                errorFor(minimalWith(FREE_LINKS, solver, BONE_TARGET)).path());

        String weights = """
                {"id": "goal_target", "mode": "POSITION", "source_kind": "BONE", "source_role": "goal",
                 "weights": {"position": 1, "orientation": 0, "position": 1}}""";
        assertEquals("$.targets[0].weights.position",
                errorFor(minimalWith(FREE_LINKS, "", weights)).path());
    }

    // ------------------------------------------------------------------ 未知字段

    @Test
    void rejectsUnknownFieldsInEveryCoreObject() {
        assertEquals(IkDiagnostic.Code.UNKNOWN_FIELD,
                errorFor(minimal().replace("\"format_version\": 1,", "\"format_version\": 1, \"extra\": 0,")).code());
        assertEquals(IkDiagnostic.Code.UNKNOWN_FIELD,
                errorFor(minimal().replace("\"format_version\": 1,", "\"formatVersion\": 1,")).code());
        assertEquals(IkDiagnostic.Code.UNKNOWN_FIELD,
                errorFor(minimalWith(FREE_LINKS, ", \"extra\": 0", BONE_TARGET)).code());

        String joint = """
                [{"role": "base", "type": "FREE_ROTATION", "extra": 0}]""";
        assertEquals(IkDiagnostic.Code.UNKNOWN_FIELD,
                errorFor(minimalWith(joint, "", BONE_TARGET)).code());

        assertEquals(IkDiagnostic.Code.UNKNOWN_FIELD,
                errorFor(minimalWith(FREE_LINKS, ", \"solver\": {\"algorithm\": \"lattice:caliko\", \"extra\": 0}",
                        BONE_TARGET)).code());

        String target = """
                {"id": "goal_target", "mode": "POSITION", "source_kind": "BONE", "source_role": "goal",
                 "sourceRole": "goal"}""";
        assertEquals(IkDiagnostic.Code.UNKNOWN_FIELD,
                errorFor(minimalWith(FREE_LINKS, "", target)).code());

        String pose = """
                , "effector_offset": {"position": [0, 0, 0], "orientation": [0, 0, 0, 1], "extra": 0}""";
        assertEquals(IkDiagnostic.Code.UNKNOWN_FIELD,
                errorFor(minimalWith(FREE_LINKS, pose, BONE_TARGET)).code());

        String mask = """
                {"id": "goal_target", "mode": "POSITION", "source_kind": "BONE", "source_role": "goal",
                 "mask": {"px": true, "py": true, "pz": true, "rx": false, "ry": false, "rz": false, "extra": true}}""";
        assertEquals(IkDiagnostic.Code.UNKNOWN_FIELD,
                errorFor(minimalWith(FREE_LINKS, "", mask)).code());

        String weights = """
                {"id": "goal_target", "mode": "POSITION", "source_kind": "BONE", "source_role": "goal",
                 "weights": {"position": 1, "orientation": 0, "extra": 1}}""";
        assertEquals(IkDiagnostic.Code.UNKNOWN_FIELD,
                errorFor(minimalWith(FREE_LINKS, "", weights)).code());
    }

    @Test
    void rejectsUnknownDiamondField() {
        String json = twoChainAsset("""
                [{"id": "pair", "first_chain_id": "first", "second_chain_id": "second",
                  "iterations": 4, "tolerance": 0.16, "extra": 0}]""");
        assertEquals(IkDiagnostic.Code.UNKNOWN_FIELD, errorFor(json).code());
    }

    static String twoChainAsset(String diamonds) {
        return """
                {
                  "format_version": 1,
                  "units": {"length": "pixel", "angle": "degree"},
                  "roles": ["base", "arm", "tip", "goal"],
                  "chains": [
                    {"id": "first", "root": "base", "links": %s, "effector_role": "tip", "target_id": "goal_target"},
                    {"id": "second", "root": "base", "links": %s, "effector_role": "tip", "target_id": "goal_target"}
                  ],
                  "targets": [%s],
                  "diamonds": %s
                }
                """.formatted(FREE_LINKS, FREE_LINKS, BONE_TARGET, diamonds);
    }

    // ------------------------------------------------------------------ 形状/类型

    @Test
    void rejectsWrongShapesAndTypes() {
        assertCode(minimal().replace("\"roles\": [\"base\", \"arm\", \"tip\", \"goal\"]",
                "\"roles\": {\"base\": true}"), IkDiagnostic.Code.INVALID_VALUE);
        assertCode(minimal().replace("\"links\": " + FREE_LINKS, "\"links\": {\"role\": \"base\"}"),
                IkDiagnostic.Code.INVALID_VALUE);
        assertCode(minimalWith("[1, 2]", "", BONE_TARGET), IkDiagnostic.Code.INVALID_VALUE);
        assertCode(minimal().replace("\"source_kind\": \"BONE\"", "\"source_kind\": 3"),
                IkDiagnostic.Code.INVALID_VALUE);
        assertCode(minimal().replace("\"source_kind\": \"BONE\"", "\"source_kind\": null"),
                IkDiagnostic.Code.INVALID_VALUE);
        assertCode(minimal().replace("\"id\": \"support\"", "\"id\": null"),
                IkDiagnostic.Code.INVALID_VALUE);
        assertCode(minimal().replace("\"roles\": [\"base\", \"arm\", \"tip\", \"goal\"]",
                "\"roles\": null"), IkDiagnostic.Code.INVALID_VALUE);
        assertCode(minimal().replace("\"roles\": [\"base\", \"arm\", \"tip\", \"goal\"]",
                "\"roles\": [\"base\", \"base\", \"tip\", \"goal\"]"), IkDiagnostic.Code.INVALID_VALUE);
        assertCode(minimal().replace("\"type\": \"FREE_ROTATION\"", "\"type\": \"free_rotation\""),
                IkDiagnostic.Code.INVALID_VALUE);
        assertCode(minimal().replace("\"type\": \"FREE_ROTATION\"", "\"type\": 1"),
                IkDiagnostic.Code.INVALID_VALUE);
    }

    @Test
    void rejectsWrongArrayDimensions() {
        String pose = """
                , "effector_offset": {"position": [0, 0], "orientation": [0, 0, 0, 1]}""";
        assertCode(minimalWith(FREE_LINKS, pose, BONE_TARGET), IkDiagnostic.Code.INVALID_VALUE);
        String quaternion = """
                , "effector_offset": {"position": [0, 0, 0], "orientation": [0, 0, 1]}""";
        assertCode(minimalWith(FREE_LINKS, quaternion, BONE_TARGET), IkDiagnostic.Code.INVALID_VALUE);
        String euler = """
                [{"role": "base", "type": "LEGACY_EULER",
                  "legacy_euler_min": [-1, -2], "legacy_euler_max": [1, 2, 3]}]""";
        assertCode(minimalWith(euler, "", BONE_TARGET), IkDiagnostic.Code.INVALID_VALUE);
        assertCode(minimal().replace("\"roles\": [\"base\", \"arm\", \"tip\", \"goal\"]",
                "\"roles\": [\"base\", 2, \"tip\", \"goal\"]"), IkDiagnostic.Code.INVALID_VALUE);
    }

    @Test
    void rejectsMissingRequiredFieldInEachObject() {
        assertCode(minimal().replace("\"format_version\": 1,", ""), IkDiagnostic.Code.INVALID_VALUE);
        assertCode(minimal().replace("\"roles\": [\"base\", \"arm\", \"tip\", \"goal\"],", ""),
                IkDiagnostic.Code.INVALID_VALUE);
        assertCode(minimal().replace("\"chains\": [", "\"chainsX\": ["), IkDiagnostic.Code.UNKNOWN_FIELD);
        assertCode(minimal().replace("\"id\": \"support\", ", ""), IkDiagnostic.Code.INVALID_VALUE);
        assertCode(minimal().replace("\"root\": \"base\", ", ""), IkDiagnostic.Code.INVALID_VALUE);
        assertCode(minimal().replace("\"effector_role\": \"tip\", ", ""), IkDiagnostic.Code.INVALID_VALUE);
        assertCode(minimal().replace(", \"target_id\": \"goal_target\"", ""), IkDiagnostic.Code.INVALID_VALUE);
        assertCode(minimalWith("""
                [{"role": "base"}]""", "", BONE_TARGET), IkDiagnostic.Code.INVALID_VALUE);
        assertCode(minimalWith("""
                [{"type": "FREE_ROTATION"}]""", "", BONE_TARGET),
                IkDiagnostic.Code.INVALID_VALUE);
        assertCode(minimalWith(FREE_LINKS, ", \"solver\": {}", BONE_TARGET), IkDiagnostic.Code.INVALID_VALUE);
        assertCode(minimal().replace("\"mode\": \"POSITION\", ", ""), IkDiagnostic.Code.INVALID_VALUE);
        assertCode(minimal().replace("\"id\": \"goal_target\", ", ""), IkDiagnostic.Code.INVALID_VALUE);
        assertCode(minimalWith(FREE_LINKS, ", \"solver\": {\"algorithm\": \"lattice:dls\", \"iterations\": 4,\n"
                + "  \"damping\": 0.1, \"max_translation_step\": 4, \"characteristic_length\": 8,\n"
                + "  \"variable_scales\": [1, 1]}", BONE_TARGET), IkDiagnostic.Code.INVALID_VALUE);
        assertCode(twoChainAsset("""
                [{"id": "pair", "first_chain_id": "first", "second_chain_id": "second",
                  "tolerance": 0.16}]"""), IkDiagnostic.Code.INVALID_VALUE);
        assertCode(twoChainAsset("""
                [{"id": "pair", "first_chain_id": "first", "second_chain_id": "second",
                  "iterations": 4}]"""), IkDiagnostic.Code.INVALID_VALUE);
    }

    @Test
    void rejectsMissingFieldsInsideMaskWeightsAndPose() {
        String mask = """
                {"id": "goal_target", "mode": "POSITION", "source_kind": "BONE", "source_role": "goal",
                 "mask": {"px": true, "py": true, "rx": false, "ry": false, "rz": false}}""";
        assertCode(minimalWith(FREE_LINKS, "", mask), IkDiagnostic.Code.INVALID_VALUE);
        String weights = """
                {"id": "goal_target", "mode": "POSITION", "source_kind": "BONE", "source_role": "goal",
                 "weights": {"position": 1}}""";
        assertCode(minimalWith(FREE_LINKS, "", weights), IkDiagnostic.Code.INVALID_VALUE);
        assertCode(minimalWith(FREE_LINKS,
                ", \"effector_offset\": {\"position\": [0, 0, 0]}", BONE_TARGET),
                IkDiagnostic.Code.INVALID_VALUE);
    }

    // ------------------------------------------------------------------ 不变量

    @Test
    void classifiesRecordInvariantFailures() {
        // root 必须等于首 link role
        assertCode(minimal().replace("\"root\": \"base\"", "\"root\": \"arm\""),
                IkDiagnostic.Code.INVALID_VALUE);
        // link role 未声明
        assertCode(minimalWith("""
                [{"role": "base", "type": "FREE_ROTATION"}, {"role": "ghost", "type": "FREE_ROTATION"}]""",
                "", BONE_TARGET), IkDiagnostic.Code.INVALID_VALUE);
        // effector role 未声明
        assertCode(minimal().replace("\"effector_role\": \"tip\"", "\"effector_role\": \"ghost\""),
                IkDiagnostic.Code.INVALID_VALUE);
        // target 引用不存在
        assertCode(minimal().replace("\"target_id\": \"goal_target\"", "\"target_id\": \"missing\""),
                IkDiagnostic.Code.INVALID_VALUE);
        // BONE source role 未声明
        assertCode(minimal().replace("\"source_role\": \"goal\"", "\"source_role\": \"ghost\""),
                IkDiagnostic.Code.INVALID_VALUE);
        // terminal joint role 必须等于 effector role
        assertCode(minimalWith(FREE_LINKS,
                ", \"terminal_joint\": {\"role\": \"arm\", \"type\": \"FREE_ROTATION\"}", BONE_TARGET),
                IkDiagnostic.Code.INVALID_VALUE);
        // 非单位 quaternion
        assertCode(minimalWith(FREE_LINKS,
                ", \"effector_offset\": {\"position\": [0, 0, 0], \"orientation\": [0, 0, 0, 0.5]}",
                BONE_TARGET), IkDiagnostic.Code.INVALID_VALUE);
        // 非单位 axis
        String axis = """
                [{"role": "base", "type": "PRISMATIC", "axis": [0, 2, 0], "min": 0, "max": 1}]""";
        assertCode(minimalWith(axis, "", BONE_TARGET), IkDiagnostic.Code.INVALID_VALUE);
        // hinge axis 与 reference 正交性
        String orthogonal = """
                [{"role": "base", "type": "HINGE", "axis": [0, 1, 0], "reference_direction": [0, 1, 0]}]""";
        assertCode(minimalWith(orthogonal, "", BONE_TARGET), IkDiagnostic.Code.INVALID_VALUE);
        // min > max
        String reversed = """
                [{"role": "base", "type": "HINGE", "axis": [0, 1, 0], "reference_direction": [1, 0, 0],
                  "min": 10, "max": 5}]""";
        assertCode(minimalWith(reversed, "", BONE_TARGET), IkDiagnostic.Code.INVALID_VALUE);
        // BONE target 不允许 constant_pose
        String boneConstant = """
                {"id": "goal_target", "mode": "POSITION", "source_kind": "BONE", "source_role": "goal",
                 "constant_pose": {"position": [0, 0, 0], "orientation": [0, 0, 0, 1]}}""";
        assertCode(minimalWith(FREE_LINKS, "", boneConstant), IkDiagnostic.Code.INVALID_VALUE);
        // CONSTANT target 必须有 constant_pose
        String constantMissing = """
                {"id": "goal_target", "mode": "POSE", "source_kind": "CONSTANT"}""";
        assertCode(minimalWith(FREE_LINKS, "", constantMissing), IkDiagnostic.Code.INVALID_VALUE);
        // EXTERNAL target 不能带 source_role
        String externalRole = """
                {"id": "goal_target", "mode": "POSITION", "source_kind": "EXTERNAL", "source_role": "goal"}""";
        assertCode(minimalWith(FREE_LINKS, "", externalRole), IkDiagnostic.Code.INVALID_VALUE);
        // 重复 chain ID
        assertCode(twoChainAsset("[]").replace("\"id\": \"second\"", "\"id\": \"first\""),
                IkDiagnostic.Code.INVALID_VALUE);
        // diamond 引用同一 chain
        assertCode(twoChainAsset("""
                [{"id": "pair", "first_chain_id": "first", "second_chain_id": "first",
                  "iterations": 4, "tolerance": 0.16}]"""), IkDiagnostic.Code.INVALID_VALUE);
    }

    @Test
    void rejectsDlsMissingAlgorithmSpecificFields() {
        String[] required = { "iterations", "damping", "max_translation_step", "characteristic_length",
                "variable_scales", "seed_strategy" };
        String full = """
                {"algorithm": "lattice:dls", "iterations": 4, "damping": 0.1,
                 "max_translation_step": 4, "characteristic_length": 8,
                 "variable_scales": [1, 1], "seed_strategy": "previous"}""";
        for (String field : required) {
            String reduced = removeSolverField(full, field);
            IkDiagnostic diagnostic = errorFor(minimalWith(FREE_LINKS, ", \"solver\": " + reduced, BONE_TARGET));
            assertEquals(IkDiagnostic.Code.INVALID_VALUE, diagnostic.code(), field);
            assertTrue(diagnostic.path().endsWith("." + field), () -> field + " -> " + diagnostic.path());
        }
    }

    private static String removeSolverField(String solver, String field) {
        String pattern = "\\s*\"" + field + "\": (\"[^\"]*\"|\\[[^]]*]|[^,}]+),?";
        return solver.replaceAll(pattern, "").replace(", }", " }").replace(",}", "}");
    }

    // ------------------------------------------------------------------ 上限 / 编码

    @Test
    void enforcesByteAndDepthLimits() {
        IkParseResult tooManyBytes = IkAssetParser.parse(minimal(), new IkParseOptions(32, 64));
        assertEquals(IkDiagnostic.Code.LIMIT_EXCEEDED, errorFor(tooManyBytes).code());

        IkParseResult tooDeep = IkAssetParser.parse(minimal(), new IkParseOptions(1024 * 1024, 2));
        assertEquals(IkDiagnostic.Code.LIMIT_EXCEEDED, errorFor(tooDeep).code());

        IkParseResult rootOnly = IkAssetParser.parse(minimal(), new IkParseOptions(1024 * 1024, 1));
        assertEquals(IkDiagnostic.Code.LIMIT_EXCEEDED, errorFor(rootOnly).code());
    }

    @Test
    void rejectsMalformedUtf8Bytes() {
        assertBytes(new byte[] { (byte) 0xC3, 0x28 }, IkDiagnostic.Code.INVALID_UTF8);
        assertBytes(new byte[] { (byte) 0xE2, (byte) 0x82 }, IkDiagnostic.Code.INVALID_UTF8);
        assertBytes(new byte[] { (byte) 0xED, (byte) 0xA0, (byte) 0x80 }, IkDiagnostic.Code.INVALID_UTF8);
        assertBytes(new byte[] { (byte) 0xFF, (byte) 0xFE }, IkDiagnostic.Code.INVALID_UTF8);
    }

    private static void assertBytes(byte[] bytes, IkDiagnostic.Code code) {
        IkParseResult result = IkAssetParser.parse(bytes, IkParseOptions.defaults());
        assertEquals(code, errorFor(result).code());
    }

    @Test
    void rejectsUnpairedSurrogatesInStringsAndEscapes() {
        String raw = minimal().replace("\"base\"", "\"" + (char) 0xD800 + "\"");
        assertEquals(IkDiagnostic.Code.INVALID_VALUE, errorFor(raw).code());

        String escaped = minimal().replace("\"base\"", "\"\\ud800\"");
        IkDiagnostic diagnostic = errorFor(escaped);
        assertEquals(IkDiagnostic.Code.INVALID_VALUE, diagnostic.code());
        assertTrue(diagnostic.message().contains("surrogate"));
    }

    @Test
    void acceptsValidMultibyteUtf8Identifiers() {
        String json = minimal().replace("\"base\"", "\"基座\"");
        IkParseResult result = IkAssetParser.parse(json.getBytes(StandardCharsets.UTF_8), IkParseOptions.defaults());
        assertTrue(result.isSuccess(), () -> String.valueOf(result.diagnostics()));
        assertTrue(result.definition().orElseThrow().roles().contains("基座"));
    }

    // ------------------------------------------------------------------ result 不变量

    @Test
    void diagnosticsAndDefinitionsAreImmutable() {
        IkParseResult success = IkAssetParser.parse(minimal(), IkParseOptions.defaults());
        IkAssetDefinition asset = success.definition().orElseThrow();
        assertThrows(UnsupportedOperationException.class, () -> success.diagnostics().add(diagnostic()));
        assertThrows(UnsupportedOperationException.class, () -> asset.roles().add("ghost"));
        assertThrows(UnsupportedOperationException.class, () -> asset.chains().clear());
        assertThrows(UnsupportedOperationException.class, () -> asset.targets().clear());
        assertThrows(UnsupportedOperationException.class, () -> asset.diamonds().clear());
    }

    @Test
    void resultConstructorRejectsValueWithErrorAndCopiesDiagnostics() {
        IkAssetDefinition asset = IkAssetParser.parse(minimal(), IkParseOptions.defaults()).definition().orElseThrow();
        IkDiagnostic error = diagnostic();

        assertThrows(IllegalArgumentException.class,
                () -> new IkParseResult(Optional.of(asset), List.of(error)));
        assertThrows(IllegalArgumentException.class,
                () -> new IkParseResult(Optional.empty(), List.of()));
        List<IkDiagnostic> withNull = new ArrayList<>();
        withNull.add(error);
        withNull.add(null);
        assertThrows(IllegalArgumentException.class,
                () -> new IkParseResult(Optional.empty(), withNull));

        List<IkDiagnostic> live = new ArrayList<>();
        live.add(error);
        IkParseResult copied = new IkParseResult(Optional.empty(), live);
        live.clear();
        assertEquals(1, copied.diagnostics().size());
        assertThrows(UnsupportedOperationException.class, () -> copied.diagnostics().clear());
    }

    @Test
    void diagnosticConstructorValidatesFields() {
        assertThrows(IllegalArgumentException.class,
                () -> new IkDiagnostic(null, IkDiagnostic.Code.INVALID_VALUE, "$", "message"));
        assertThrows(IllegalArgumentException.class,
                () -> new IkDiagnostic(IkDiagnostic.Severity.ERROR, null, "$", "message"));
        assertThrows(IllegalArgumentException.class,
                () -> new IkDiagnostic(IkDiagnostic.Severity.ERROR, IkDiagnostic.Code.INVALID_VALUE, null, "message"));
        assertThrows(IllegalArgumentException.class,
                () -> new IkDiagnostic(IkDiagnostic.Severity.ERROR, IkDiagnostic.Code.INVALID_VALUE, "$", " "));
        assertThrows(IllegalArgumentException.class, () -> new IkParseOptions(0, 1));
        assertThrows(IllegalArgumentException.class, () -> new IkParseOptions(1, 0));
    }

    private static IkDiagnostic diagnostic() {
        return new IkDiagnostic(IkDiagnostic.Severity.ERROR, IkDiagnostic.Code.INVALID_VALUE, "$", "error");
    }

    @Test
    void countsUtf8BytesForStringInput() {
        String multibyte = "\"" + "\u57fa".repeat(11) + "\"";
        assertEquals(13, multibyte.length());
        IkParseResult result = IkAssetParser.parse(multibyte, new IkParseOptions(32, 64));
        IkDiagnostic diagnostic = errorFor(result);
        assertEquals(IkDiagnostic.Code.LIMIT_EXCEEDED, diagnostic.code());
        assertTrue(diagnostic.message().contains("bytes"));
    }

    @Test
    void rejectsExplicitNullInPrimitiveFields() {
        String links = """
                [{"role": "base", "type": "HINGE", "axis": [0, 1, 0], "reference_direction": [1, 0, 0],
                  "min": null}]""";
        assertCode(minimalWith(links, "", BONE_TARGET), IkDiagnostic.Code.INVALID_VALUE);
        assertCode(minimalWith(FREE_LINKS, ", \"solver\": {\"algorithm\": \"lattice:caliko\",\n"
                + "  \"total_step_budget\": null}", BONE_TARGET), IkDiagnostic.Code.INVALID_VALUE);
        String weights = """
                {"id": "goal_target", "mode": "POSITION", "source_kind": "BONE", "source_role": "goal",
                 "weights": {"position": null, "orientation": 0}}""";
        assertCode(minimalWith(FREE_LINKS, "", weights), IkDiagnostic.Code.INVALID_VALUE);
    }

    @Test
    void rejectsPlainFloatOverflow() {
        String weights = """
                {"id": "goal_target", "mode": "POSITION", "source_kind": "BONE", "source_role": "goal",
                 "weights": {"position": 1e39, "orientation": 1}}""";
        assertCode(minimalWith(FREE_LINKS, "", weights), IkDiagnostic.Code.INVALID_VALUE);
    }

    @Test
    void rejectsMissingChainsArray() {
        String json = """
                {
                  "format_version": 1,
                  "units": {"length": "pixel", "angle": "degree"},
                  "roles": ["base", "arm", "tip", "goal"],
                  "targets": [%s]
                }
                """.formatted(BONE_TARGET);
        assertEquals(IkDiagnostic.Code.INVALID_VALUE, errorFor(json).code());
    }

    @Test
    void rejectsRawControlCharactersInsideJsonStrings() {
        // Raw U+000A in a value string.
        assertCode(minimal().replace("\"goal\"", "\"go\nal\""), IkDiagnostic.Code.MALFORMED_JSON);
        // Raw U+0000 and U+001F in value strings.
        assertCode(minimal().replace("\"goal\"", "\"go" + (char) 0x00 + "al\""),
                IkDiagnostic.Code.MALFORMED_JSON);
        assertCode(minimal().replace("\"goal\"", "\"go" + (char) 0x1F + "al\""),
                IkDiagnostic.Code.MALFORMED_JSON);
        // Raw tab in a key.
        assertCode(minimal().replace("\"source_role\"", "\"source\trole\""),
                IkDiagnostic.Code.MALFORMED_JSON);
        // Raw carriage return in a value.
        assertCode(minimal().replace("\"base\"", "\"ba\rse\""), IkDiagnostic.Code.MALFORMED_JSON);
        // A raw control after an escaped backslash is still raw, not escaped.
        String escapedBackslashThenControl = "\"go\\\\" + (char) 0x00 + "al\"";
        assertCode(minimal().replace("\"goal\"", escapedBackslashThenControl),
                IkDiagnostic.Code.MALFORMED_JSON);
    }

    @Test
    void rejectsFractionalOrRoundedIntegerLiterals() {
        // 1.0000000000000000000001 currently rounds to 1 if read through double.
        assertCode(minimal().replace("\"format_version\": 1",
                "\"format_version\": 1.0000000000000000000001"), IkDiagnostic.Code.INVALID_VALUE);
        assertCode(minimal().replace("\"format_version\": 1", "\"format_version\": 1.5"),
                IkDiagnostic.Code.INVALID_VALUE);
        assertCode(minimal().replace("\"format_version\": 1", "\"format_version\": 1e10"),
                IkDiagnostic.Code.INVALID_VALUE);
        assertCode(minimal().replace("\"format_version\": 1", "\"format_version\": 2147483648"),
                IkDiagnostic.Code.INVALID_VALUE);
        assertCode(minimal().replace("\"format_version\": 1", "\"format_version\": -2147483649"),
                IkDiagnostic.Code.INVALID_VALUE);
        // Exact but out-of-schema 32-bit boundary values must not be mistaken for overflow.
        assertCode(minimal().replace("\"format_version\": 1", "\"format_version\": 2147483647"),
                IkDiagnostic.Code.UNSUPPORTED_VERSION);
        assertCode(minimal().replace("\"format_version\": 1", "\"format_version\": -2147483648"),
                IkDiagnostic.Code.UNSUPPORTED_VERSION);

        String solver = """
                , "solver": {"algorithm": "lattice:caliko", "total_step_budget": %s}""";
        assertCode(minimalWith(FREE_LINKS, solver.formatted("1.0000000000000000000001"), BONE_TARGET),
                IkDiagnostic.Code.INVALID_VALUE);
        assertCode(minimalWith(FREE_LINKS, solver.formatted("2147483648"), BONE_TARGET),
                IkDiagnostic.Code.INVALID_VALUE);
        assertCode(minimalWith(FREE_LINKS, solver.formatted("1e10"), BONE_TARGET),
                IkDiagnostic.Code.INVALID_VALUE);

        String dlsIterations = """
                , "solver": {"algorithm": "lattice:dls", "iterations": 1.0000000000000000000001,
                              "damping": 0.1, "max_translation_step": 4, "characteristic_length": 8,
                              "variable_scales": [1, 1], "seed_strategy": "previous"}""";
        assertCode(minimalWith(FREE_LINKS, dlsIterations, BONE_TARGET), IkDiagnostic.Code.INVALID_VALUE);

        assertCode(twoChainAsset("""
                [{"id": "pair", "first_chain_id": "first", "second_chain_id": "second",
                  "iterations": 4.0000000000000000000001, "tolerance": 0.16}]"""),
                IkDiagnostic.Code.INVALID_VALUE);
    }

    @Test
    void rejectsInvalidEscapesAndRawControlsAfterBackslash() {
        // Gson 2.10.1 accepts backslash followed by a raw LF; JSON does not.
        assertCode(minimal().replace("\"goal\"", "\"go\\\nal\""), IkDiagnostic.Code.MALFORMED_JSON);
        assertCode(minimal().replace("\"source_role\"", "\"source\\\nrole\""),
                IkDiagnostic.Code.MALFORMED_JSON);
        // Gson 2.10.1 accepts backslash followed by an apostrophe; JSON does not.
        assertCode(minimal().replace("\"goal\"", "\"go\\'al\""), IkDiagnostic.Code.MALFORMED_JSON);
        assertCode(minimal().replace("\"source_role\"", "\"source\\'role\""),
                IkDiagnostic.Code.MALFORMED_JSON);
        // Any other non-escape character, including other raw controls, is invalid too.
        assertCode(minimal().replace("\"goal\"", "\"go\\" + (char) 0x01 + "al\""),
                IkDiagnostic.Code.MALFORMED_JSON);
        assertCode(minimal().replace("\"goal\"", "\"go\\qal\""), IkDiagnostic.Code.MALFORMED_JSON);
        assertCode(minimal().replace("\"source_role\"", "\"source\\qrole\""),
                IkDiagnostic.Code.MALFORMED_JSON);
    }

    @Test
    void validatesConstantChannelsAndConstantPoseCombinations() {
        String pose = "\"constant_pose\": {\"position\": [0, 0, 0], \"orientation\": [0, 0, 0, 1]}";
        String target = """
                {"id": "goal_target", "mode": "POSE", "source_kind": "BONE", "source_role": "goal", %s}""";
        String channels = """
                "constant_channels": {"px": true, "py": false, "pz": false,
                                      "rx": false, "ry": false, "rz": false}, %s""";
        String missingKey = """
                {"id": "goal_target", "mode": "POSE", "source_kind": "BONE", "source_role": "goal",
                 "constant_channels": {"px": true, "py": false, "pz": false, "rx": false, "ry": false},
                 %s}""";
        String unknownKey = """
                {"id": "goal_target", "mode": "POSE", "source_kind": "BONE", "source_role": "goal",
                 "constant_channels": {"px": true, "py": false, "pz": false, "rx": false, "ry": false,
                                        "rz": false, "extra": false}, %s}""";
        String nonBoolean = """
                {"id": "goal_target", "mode": "POSE", "source_kind": "BONE", "source_role": "goal",
                 "constant_channels": {"px": 1, "py": false, "pz": false, "rx": false, "ry": false, "rz": false},
                 %s}""";
        String mixedRotation = """
                {"id": "goal_target", "mode": "POSE", "source_kind": "BONE", "source_role": "goal",
                 "constant_channels": {"px": true, "py": false, "pz": false, "rx": true, "ry": false, "rz": true},
                 %s}""";
        String notObject = """
                {"id": "goal_target", "mode": "POSE", "source_kind": "BONE", "source_role": "goal",
                 "constant_channels": true, %s}""";

        // Valid combinations decode.
        assertTrue(IkAssetParser.parse(minimalWith(FREE_LINKS, "", target.formatted(channels.formatted(pose))))
                .isSuccess());
        assertTrue(IkAssetParser.parse(minimalWith(FREE_LINKS, "", """
                {"id": "goal_target", "mode": "POSE", "source_kind": "BONE", "source_role": "goal",
                 "constant_channels": {"px": false, "py": false, "pz": false,
                                        "rx": false, "ry": false, "rz": false}}""")).isSuccess());

        // Shape validation.
        assertEquals(IkDiagnostic.Code.UNKNOWN_FIELD,
                errorFor(minimalWith(FREE_LINKS, "", unknownKey.formatted(pose))).code());
        assertCode(minimalWith(FREE_LINKS, "", missingKey.formatted(pose)), IkDiagnostic.Code.INVALID_VALUE);
        assertCode(minimalWith(FREE_LINKS, "", nonBoolean.formatted(pose)), IkDiagnostic.Code.INVALID_VALUE);
        assertCode(minimalWith(FREE_LINKS, "", notObject.formatted(pose)), IkDiagnostic.Code.INVALID_VALUE);

        // Invariants land on the offending path.
        IkDiagnostic mixed = errorFor(minimalWith(FREE_LINKS, "", mixedRotation.formatted(pose)));
        assertEquals(IkDiagnostic.Code.INVALID_VALUE, mixed.code());
        assertEquals("$.targets[0].constant_channels", mixed.path());

        // Any channel true requires constant_pose.
        IkDiagnostic missingPose = errorFor(minimalWith(FREE_LINKS, "", """
                {"id": "goal_target", "mode": "POSE", "source_kind": "BONE", "source_role": "goal",
                 "constant_channels": {"px": true, "py": false, "pz": false,
                                        "rx": false, "ry": false, "rz": false}}"""));
        assertEquals(IkDiagnostic.Code.INVALID_VALUE, missingPose.code());
        assertEquals("$.targets[0].constant_pose", missingPose.path());

        // constant_pose must be absent without active constant channels, including all-false.
        IkDiagnostic strayPose = errorFor(minimalWith(FREE_LINKS, "", target.formatted(pose)));
        assertEquals(IkDiagnostic.Code.INVALID_VALUE, strayPose.code());
        assertEquals("$.targets[0].constant_pose", strayPose.path());
        IkDiagnostic allFalsePose = errorFor(minimalWith(FREE_LINKS, "", """
                {"id": "goal_target", "mode": "POSE", "source_kind": "BONE", "source_role": "goal",
                 "constant_channels": {"px": false, "py": false, "pz": false,
                                        "rx": false, "ry": false, "rz": false},
                 "constant_pose": {"position": [0, 0, 0], "orientation": [0, 0, 0, 1]}}"""));
        assertEquals(IkDiagnostic.Code.INVALID_VALUE, allFalsePose.code());
        assertEquals("$.targets[0].constant_pose", allFalsePose.path());

        // Only non-LEGACY_DIRECTION BONE targets may carry constant_channels.
        String constantSource = """
                {"id": "goal_target", "mode": "POSE", "source_kind": "CONSTANT",
                 "constant_channels": {"px": true, "py": false, "pz": false,
                                        "rx": false, "ry": false, "rz": false},
                 "constant_pose": {"position": [0, 0, 0], "orientation": [0, 0, 0, 1]}}""";
        assertCode(minimalWith(FREE_LINKS, "", constantSource), IkDiagnostic.Code.INVALID_VALUE);
        String legacyDirection = """
                {"id": "goal_target", "mode": "LEGACY_DIRECTION", "source_kind": "BONE", "source_role": "goal",
                 "constant_channels": {"px": true, "py": false, "pz": false,
                                        "rx": false, "ry": false, "rz": false},
                 "constant_pose": {"position": [0, 0, 0], "orientation": [0, 0, 0, 1]}}""";
        assertCode(minimalWith(FREE_LINKS, "", legacyDirection), IkDiagnostic.Code.INVALID_VALUE);
    }

    @Test
    void defaultOverloadParsesWithoutExplicitOptions() {
        IkParseResult result = IkAssetParser.parse(minimal());
        assertTrue(result.isSuccess(), () -> String.valueOf(result.diagnostics()));
        assertTrue(result.diagnostics().isEmpty());
    }
}
