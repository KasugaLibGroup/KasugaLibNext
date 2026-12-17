package cn.kycraft.lattice.rendering.models.uml.dynamic.ik.codec;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.ChainDefinition;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.DiamondDefinition;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.FailurePolicy;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.IkAssetDefinition;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.JointDefinition;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.JointReference;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.JointType;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.PosePolicy;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.SolverSettings;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.TargetDefinition;

/** 逐字段验证 snake_case 映射、默认值和“只换算一次”的单位语义。 */
class IkAssetParserMappingTest {

    private static IkAssetDefinition parse(String json) {
        IkParseResult result = IkAssetParser.parse(json, IkParseOptions.defaults());
        assertTrue(result.isSuccess(), () -> String.valueOf(result.diagnostics()));
        return result.definition().orElseThrow();
    }

    static String base(String links, String solver, String effectorOffset) {
        return """
                {
                  "format_version": 1,
                  "units": {"length": "pixel", "angle": "degree"},
                  "roles": ["base", "arm", "tip", "goal"],
                  "chains": [{
                    "id": "support",
                    "root": "base",
                    "links": %s,
                    "effector_role": "tip",
                    %s
                    %s
                    "target_id": "goal_target"
                  }],
                  "targets": [{
                    "id": "goal_target", "mode": "POSITION", "source_kind": "BONE", "source_role": "goal"
                  }]
                }
                """.formatted(links, effectorOffset, solver);
    }

    static String freeLinks() {
        return """
                [
                  {"role": "base", "type": "FREE_ROTATION"},
                  {"role": "arm", "type": "FREE_ROTATION"}
                ]""";
    }

    @Test
    void appliesCanonicalDefaultsWhenFieldsAreOmitted() {
        IkAssetDefinition asset = parse(base(freeLinks(), "", ""));
        ChainDefinition chain = asset.chains().get(0);
        SolverSettings solver = chain.solver();
        assertEquals("lattice:caliko", solver.algorithm());
        assertEquals(0.000625f, solver.positionTolerance());
        assertEquals((float) Math.toRadians(0.1), solver.orientationTolerance());
        assertEquals((float) Math.toRadians(45), solver.maxRotationStep());
        assertEquals(256, solver.totalStepBudget());
        assertEquals(8, solver.outerPasses());
        assertEquals(16, solver.fabrikIterations());
        assertEquals(0, solver.iterations());
        assertEquals(0, solver.variableScales().length);
        assertEquals("", solver.seedStrategy());
        assertEquals(FailurePolicy.KEEP_LAST_VALID, chain.failurePolicy());
        assertEquals(PosePolicy.COMPOSE, chain.posePolicy());
        assertEquals(0f, chain.effectorOffset().position().lengthSquared());
        assertEquals(1f, chain.effectorOffset().orientation().w());
        assertNull(chain.terminalJoint());
        assertEquals(JointReference.INPUT, chain.links().get(0).reference());
        assertEquals(0f, chain.links().get(0).min());
        assertEquals(0f, chain.links().get(0).max());

        TargetDefinition target = asset.targets().get(0);
        assertTrue(target.mask().px() && target.mask().py() && target.mask().pz());
        assertTrue(!target.mask().rx() && !target.mask().ry() && !target.mask().rz());
        assertEquals(1f, target.weights().position());
        assertEquals(0f, target.weights().orientation());
        assertEquals(0f, target.sourceOffset().position().lengthSquared());
        assertNull(target.constantPose());
        assertNull(target.fallbackPose());
    }

    @Test
    void convertsPixelPositionsAndDegreeAnglesOnce() {
        String links = """
                [
                  {"role": "base", "type": "FREE_ROTATION"},
                  {"role": "arm", "type": "HINGE", "axis": [0, 1, 0], "reference_direction": [1, 0, 0],
                   "min": -90, "max": 90}
                ]""";
        String offset = """
                "effector_offset": {"position": [16, 32, -8], "orientation": [0, 0, 0, 1]},
                """;
        IkAssetDefinition asset = parse(base(links, "", offset));
        ChainDefinition chain = asset.chains().get(0);

        assertEquals(1f, chain.effectorOffset().position().x, 1.0e-7f);
        assertEquals(2f, chain.effectorOffset().position().y, 1.0e-7f);
        assertEquals(-0.5f, chain.effectorOffset().position().z, 1.0e-7f);

        JointDefinition hinge = chain.links().get(1);
        assertEquals(-1.5707964f, hinge.min(), 1.0e-7f);
        assertEquals(1.5707964f, hinge.max(), 1.0e-7f);
        assertEquals(JointReference.BIND, hinge.reference());
    }

    @Test
    void convertsSourceOffsetsButLeavesQuaternionAndAxisUnchanged() {
        String links = """
                [
                  {"role": "base", "type": "FREE_ROTATION"},
                  {"role": "arm", "type": "HINGE", "axis": [0, 1, 0], "reference_direction": [1, 0, 0],
                   "frame_orientation": [0, 0.6, 0, 0.8], "min": 0, "max": 45}
                ]""";
        String json = """
                {
                  "format_version": 1,
                  "units": {"length": "pixel", "angle": "degree"},
                  "roles": ["base", "arm", "tip", "goal"],
                  "chains": [{
                    "id": "support", "root": "base", "links": %s,
                    "effector_role": "tip", "target_id": "goal_target"
                  }],
                  "targets": [{
                    "id": "goal_target", "mode": "POSITION", "source_kind": "BONE", "source_role": "goal",
                    "source_offset": {"position": [16, 0, -32], "orientation": [0.5, 0.5, 0.5, 0.5]}
                  }]
                }
                """.formatted(links);
        IkAssetDefinition asset = parse(json);
        JointDefinition hinge = asset.chains().get(0).links().get(1);
        Quaternionf frame = hinge.frameOrientation();
        assertEquals(0f, frame.x);
        assertEquals(0.6f, frame.y, 1.0e-7f);
        assertEquals(0f, frame.z);
        assertEquals(0.8f, frame.w, 1.0e-7f);
        assertEquals(new Vector3f(0f, 1f, 0f), hinge.axis());
        assertEquals(new Vector3f(1f, 0f, 0f), hinge.referenceDirection());

        TargetDefinition target = asset.targets().get(0);
        assertEquals(1f, target.sourceOffset().position().x, 1.0e-7f);
        assertEquals(0f, target.sourceOffset().position().y, 1.0e-7f);
        assertEquals(-2f, target.sourceOffset().position().z, 1.0e-7f);
        assertEquals(0.5f, target.sourceOffset().orientation().x, 1.0e-7f);
    }

    @Test
    void convertsPrismaticBoundsAsLength() {
        String links = """
                [
                  {"role": "base", "type": "FREE_ROTATION"},
                  {"role": "arm", "type": "PRISMATIC", "axis": [1, 0, 0], "min": -32, "max": 48}
                ]""";
        JointDefinition prismatic = parse(base(links, "", "")).chains().get(0).links().get(1);
        assertEquals(-2f, prismatic.min(), 1.0e-7f);
        assertEquals(3f, prismatic.max(), 1.0e-7f);
        assertEquals(JointReference.BIND, prismatic.reference());
    }

    @Test
    void convertsRotorConeAndSwingTwistBoundsAsAngles() {
        String links = """
                [
                  {"role": "base", "type": "FREE_ROTATION"},
                  {"role": "arm", "type": "ROTOR", "axis": [0, 1, 0], "cone_angle": 60},
                  {"role": "tip", "type": "SWING_TWIST", "axis": [0, 1, 0], "cone_angle": 45,
                   "twist_min": -30, "twist_max": 30}
                ]""";
        ChainDefinition chain = parse(base(links, "", "")).chains().get(0);
        assertEquals(1.0471976f, chain.links().get(1).coneAngle(), 1.0e-7f);
        JointDefinition swing = chain.links().get(2);
        assertEquals(0.7853982f, swing.coneAngle(), 1.0e-7f);
        assertEquals(-0.5235988f, swing.twistMin(), 1.0e-7f);
        assertEquals(0.5235988f, swing.twistMax(), 1.0e-7f);
    }

    @Test
    void convertsLegacyHingeEulerAndAngleBounds() {
        String links = """
                [
                  {"role": "base", "type": "FREE_ROTATION"},
                  {"role": "arm", "type": "LEGACY_HINGE", "axis": [0, 1, 0], "reference_direction": [1, 0, 0],
                   "min": -15, "max": 15, "legacy_euler_min": [-30, -20, -10], "legacy_euler_max": [30, 20, 10]}
                ]""";
        JointDefinition hinge = parse(base(links, "", "")).chains().get(0).links().get(1);
        assertEquals(-0.2617994f, hinge.min(), 1.0e-7f);
        assertEquals(0.2617994f, hinge.max(), 1.0e-7f);
        assertEquals(-0.5235988f, hinge.legacyEulerMin()[0], 1.0e-7f);
        assertEquals(-0.3490658f, hinge.legacyEulerMin()[1], 1.0e-7f);
        assertEquals(-0.1745329f, hinge.legacyEulerMin()[2], 1.0e-7f);
        assertEquals(0.5235988f, hinge.legacyEulerMax()[0], 1.0e-7f);
    }

    @Test
    void mapsTargetMaskWeightsAndConstantPose() {
        String json = """
                {
                  "format_version": 1,
                  "units": {"length": "pixel", "angle": "degree"},
                  "roles": ["base", "arm", "tip"],
                  "chains": [{
                    "id": "support", "root": "base",
                    "links": [{"role": "base", "type": "FREE_ROTATION"}, {"role": "arm", "type": "FREE_ROTATION"}],
                    "effector_role": "tip", "target_id": "goal_target"
                  }],
                  "targets": [{
                    "id": "goal_target", "mode": "POSE", "source_kind": "CONSTANT",
                    "constant_pose": {"position": [16, -16, 0], "orientation": [0, 0, 0.6, 0.8]},
                    "mask": {"px": true, "py": false, "pz": true, "rx": true, "ry": false, "rz": true},
                    "weights": {"position": 0.5, "orientation": 2}
                  }]
                }
                """;
        TargetDefinition target = parse(json).targets().get(0);
        assertTrue(target.mask().px());
        assertTrue(!target.mask().py());
        assertTrue(target.mask().pz());
        assertTrue(target.mask().rx());
        assertTrue(!target.mask().ry());
        assertTrue(target.mask().rz());
        assertEquals(0.5f, target.weights().position());
        assertEquals(2f, target.weights().orientation());
        assertEquals(1f, target.constantPose().position().x, 1.0e-7f);
        assertEquals(-1f, target.constantPose().position().y, 1.0e-7f);
        assertEquals(0f, target.sourceOffset().position().lengthSquared());
        assertNull(target.sourceRole());
    }

    @Test
    void mapsTerminalJointAndDiamondTolerance() {
        String json = """
                {
                  "format_version": 1,
                  "units": {"length": "pixel", "angle": "degree"},
                  "roles": ["base", "arm", "tip", "goal"],
                  "chains": [
                    {
                      "id": "first", "root": "base",
                      "links": [{"role": "base", "type": "FREE_ROTATION"}, {"role": "arm", "type": "FREE_ROTATION"}],
                      "effector_role": "tip",
                      "terminal_joint": {"role": "tip", "type": "FREE_ROTATION"},
                      "target_id": "goal_target"
                    },
                    {
                      "id": "second", "root": "base",
                      "links": [{"role": "base", "type": "FREE_ROTATION"}, {"role": "arm", "type": "FREE_ROTATION"}],
                      "effector_role": "tip", "target_id": "goal_target"
                    }
                  ],
                  "targets": [{
                    "id": "goal_target", "mode": "POSITION", "source_kind": "BONE", "source_role": "goal"
                  }],
                  "diamonds": [{"id": "pair", "first_chain_id": "first", "second_chain_id": "second",
                                "iterations": 64, "tolerance": 0.16}]
                }
                """;
        IkAssetDefinition asset = parse(json);
        assertEquals("tip", asset.chains().get(0).terminalJoint().role());
        DiamondDefinition diamond = asset.diamonds().get(0);
        assertEquals(0.01f, diamond.tolerance(), 1.0e-7f);
        assertEquals(64, diamond.iterations());
    }

    @Test
    void mapsExplicitCalikoSettingsWithCommonDefaults() {
        String solver = """
                "solver": {"algorithm": "lattice:caliko", "outer_passes": 4, "fabrik_iterations": 12,
                           "position_tolerance": 0.16, "orientation_tolerance": 0.2,
                           "max_rotation_step": 30, "total_step_budget": 512},
                """;
        SolverSettings settings = parse(base(freeLinks(), solver, "")).chains().get(0).solver();
        assertEquals("lattice:caliko", settings.algorithm());
        assertEquals(4, settings.outerPasses());
        assertEquals(12, settings.fabrikIterations());
        assertEquals(0.01f, settings.positionTolerance(), 1.0e-7f);
        assertEquals((float) Math.toRadians(0.2), settings.orientationTolerance());
        assertEquals((float) Math.toRadians(30), settings.maxRotationStep());
        assertEquals(512, settings.totalStepBudget());
        assertEquals(0, settings.iterations());
        assertEquals(0f, settings.damping());
    }

    @Test
    void mapsDlsBranchAndConvertsOnlyLengthsAndAngles() {
        String solver = """
                "solver": {"algorithm": "lattice:dls", "iterations": 32, "damping": 0.05,
                           "max_translation_step": 4, "characteristic_length": 8,
                           "variable_scales": [1, 2, 3, 1, 1, 1], "seed_strategy": "previous",
                           "position_tolerance": 0.16, "orientation_tolerance": 0.2,
                           "max_rotation_step": 30, "total_step_budget": 512},
                """;
        SolverSettings settings = parse(base(freeLinks(), solver, "")).chains().get(0).solver();
        assertEquals("lattice:dls", settings.algorithm());
        assertEquals(32, settings.iterations());
        assertEquals(0.05f, settings.damping());
        assertEquals(0.25f, settings.maxTranslationStep(), 1.0e-7f);
        assertEquals(0.5f, settings.characteristicLength(), 1.0e-7f);
        assertEquals(6, settings.variableScales().length);
        assertEquals(2f, settings.variableScales()[1]);
        assertEquals("previous", settings.seedStrategy());
        assertEquals(0.01f, settings.positionTolerance(), 1.0e-7f);
        assertEquals((float) Math.toRadians(0.2), settings.orientationTolerance());
        assertEquals(0, settings.outerPasses());
        assertEquals(0, settings.fabrikIterations());
    }

    @Test
    void dlsKeepsCanonicalCommonDefaultsWhenOmitted() {
        String solver = """
                "solver": {"algorithm": "lattice:dls", "iterations": 8, "damping": 0.1,
                           "max_translation_step": 16, "characteristic_length": 16,
                           "variable_scales": [1, 1, 1, 1, 1, 1], "seed_strategy": "current"},
                """;
        SolverSettings settings = parse(base(freeLinks(), solver, "")).chains().get(0).solver();
        assertEquals(0.000625f, settings.positionTolerance());
        assertEquals((float) Math.toRadians(0.1), settings.orientationTolerance());
        assertEquals((float) Math.toRadians(45), settings.maxRotationStep());
        assertEquals(256, settings.totalStepBudget());
        assertEquals(1f, settings.maxTranslationStep(), 1.0e-7f);
        assertEquals(1f, settings.characteristicLength(), 1.0e-7f);
    }

    @Test
    void preservesUnknownAlgorithmForBinderRejection() {
        String solver = "\"solver\": {\"algorithm\": \"acme:custom\"},\n";
        SolverSettings settings = parse(base(freeLinks(), solver, "")).chains().get(0).solver();
        assertEquals("acme:custom", settings.algorithm());
        assertEquals(0, settings.outerPasses());
        assertEquals(0, settings.fabrikIterations());
        assertEquals(0, settings.iterations());
        assertEquals("", settings.seedStrategy());
    }

    @Test
    void mapsExternalFallbackPose() {
        String json = """
                {
                  "format_version": 1,
                  "units": {"length": "pixel", "angle": "degree"},
                  "roles": ["base", "arm", "tip"],
                  "chains": [{
                    "id": "support", "root": "base", "links": %s,
                    "effector_role": "tip", "target_id": "goal_target"
                  }],
                  "targets": [{
                    "id": "goal_target", "mode": "LEGACY_DIRECTION", "source_kind": "EXTERNAL",
                    "fallback_pose": {"position": [16, 0, -16], "orientation": [0, 0, 0, 1]}
                  }]
                }
                """.formatted(freeLinks());
        TargetDefinition target = parse(json).targets().get(0);
        assertEquals(1f, target.fallbackPose().position().x, 1.0e-7f);
        assertEquals(0f, target.fallbackPose().position().y, 1.0e-7f);
        assertEquals(-1f, target.fallbackPose().position().z, 1.0e-7f);
        assertNull(target.sourceRole());
        assertNull(target.constantPose());
        assertEquals(1f, target.weights().position());
        assertEquals(0f, target.weights().orientation());
    }

    @Test
    void mapsLegacyRotorCompositeFields() {
        String links = """
                [{"role": "base", "type": "LEGACY_ROTOR", "axis": [0, 1, 0], "cone_angle": 30,
                  "twist_min": -15, "twist_max": 15,
                  "legacy_euler_min": [-10, -20, -30], "legacy_euler_max": [10, 20, 30]}]""";
        JointDefinition joint = parse(base(links, "", "")).chains().get(0).links().get(0);
        assertEquals(0.5235988f, joint.coneAngle(), 1.0e-7f);
        assertEquals(-0.2617994f, joint.twistMin(), 1.0e-7f);
        assertEquals(0.2617994f, joint.twistMax(), 1.0e-7f);
        assertEquals(-0.1745329f, joint.legacyEulerMin()[0], 1.0e-7f);
        assertEquals(0.5235988f, joint.legacyEulerMax()[2], 1.0e-7f);
    }

    @Test
    void acceptsNullForNullableComponents() {
        String offset = "\"effector_offset\": null,\n\"terminal_joint\": null,\n\"solver\": null,\n";
        String json = """
                {
                  "format_version": 1,
                  "units": {"length": "pixel", "angle": "degree"},
                  "roles": ["base", "arm", "tip", "goal"],
                  "chains": [{
                    "id": "support", "root": "base",
                    "links": [{"role": "base", "type": "FREE_ROTATION", "reference": null,
                               "frame_orientation": null, "axis": null, "reference_direction": null,
                               "legacy_euler_min": null, "legacy_euler_max": null, "twist_min": null, "twist_max": null}],
                    "effector_role": "tip", "target_id": "goal_target",
                    %s
                    "failure_policy": null, "pose_policy": null
                  }],
                  "targets": [{
                    "id": "goal_target", "mode": "LEGACY_DIRECTION", "source_kind": "EXTERNAL",
                    "source_role": null, "source_offset": null, "constant_pose": null,
                    "fallback_pose": null, "mask": null, "weights": null
                  }]
                }
                """.formatted(offset);
        IkAssetDefinition asset = parse(json);
        ChainDefinition chain = asset.chains().get(0);
        assertEquals(SolverSettings.calikoDefaults().algorithm(), chain.solver().algorithm());
        assertEquals(FailurePolicy.KEEP_LAST_VALID, chain.failurePolicy());
        assertEquals(PosePolicy.COMPOSE, chain.posePolicy());
        assertNull(chain.terminalJoint());
        assertEquals(0f, chain.effectorOffset().position().lengthSquared());
        assertEquals(1f, chain.links().get(0).frameOrientation().w());
        assertNull(chain.links().get(0).axis());
        TargetDefinition target = asset.targets().get(0);
        assertTrue(target.mask().px() && !target.mask().rx());
        assertNull(target.fallbackPose());
    }

    @Test
    void acceptsNullDiamondListAsEmpty() {
        String json = """
                {
                  "format_version": 1,
                  "units": {"length": "pixel", "angle": "degree"},
                  "roles": ["base", "arm", "tip", "goal"],
                  "chains": [{
                    "id": "support", "root": "base", "links": %s,
                    "effector_role": "tip", "target_id": "goal_target"
                  }],
                  "targets": [{"id": "goal_target", "mode": "POSITION", "source_kind": "BONE", "source_role": "goal"}],
                  "diamonds": null
                }
                """.formatted(freeLinks());
        assertTrue(parse(json).diamonds().isEmpty());
    }

    @Test
    void acceptsEscapedControlsAndExactIntegralNumberForms() {
        // JSON escapes are not raw control characters and must keep working.
        String escapedNewline = base(freeLinks(), "", "")
                .replace("\"goal\"", "\"go\\nal\"");
        IkAssetDefinition escaped = parse(escapedNewline);
        assertEquals("go\nal", escaped.targets().get(0).sourceRole());
        assertTrue(escaped.roles().contains("go\nal"));

        String escapedNul = base(freeLinks(), "", "").replace("\"goal\"", "\"go\\u0000al\"");
        IkAssetDefinition nul = parse(escapedNul);
        assertEquals("go" + (char) 0x00 + "al", nul.targets().get(0).sourceRole());

        String escapedQuote = base(freeLinks(), "", "").replace("\"goal\"", "\"go\\\"al\"");
        assertEquals("go\"al", parse(escapedQuote).targets().get(0).sourceRole());
        String escapedBackslash = base(freeLinks(), "", "").replace("\"goal\"", "\"go\\\\al\"");
        assertEquals("go\\al", parse(escapedBackslash).targets().get(0).sourceRole());

        // Every JSON escape remains valid, including in a key.
        assertEquals("go/al", parse(base(freeLinks(), "", "")
                .replace("\"goal\"", "\"go\\/al\"")).targets().get(0).sourceRole());
        assertEquals("go\bal", parse(base(freeLinks(), "", "")
                .replace("\"goal\"", "\"go\\bal\"")).targets().get(0).sourceRole());
        assertEquals("go\fal", parse(base(freeLinks(), "", "")
                .replace("\"goal\"", "\"go\\fal\"")).targets().get(0).sourceRole());
        assertEquals("go\ral", parse(base(freeLinks(), "", "")
                .replace("\"goal\"", "\"go\\ral\"")).targets().get(0).sourceRole());
        assertEquals("go\tal", parse(base(freeLinks(), "", "")
                .replace("\"goal\"", "\"go\\tal\"")).targets().get(0).sourceRole());
        assertEquals("goAl", parse(base(freeLinks(), "", "")
                .replace("\"goal\"", "\"go\\u0041l\"")).targets().get(0).sourceRole());
        assertEquals("goal", parse(base(freeLinks(), "", "")
                .replace("\"source_role\"", "\"source\\u005frole\"")).targets().get(0).sourceRole());

        // Mathematically integral number forms are still exact integers.
        assertEquals(1, parse(base(freeLinks(), "", "").replace("\"format_version\": 1",
                "\"format_version\": 1e0")).formatVersion());
        assertEquals(1, parse(base(freeLinks(), "", "").replace("\"format_version\": 1",
                "\"format_version\": 1.0")).formatVersion());

        String budget = """
                "solver": {"algorithm": "lattice:caliko", "total_step_budget": %s},
                """;
        assertEquals(100, parse(base(freeLinks(), budget.formatted("1e2"), ""))
                .chains().get(0).solver().totalStepBudget());
        assertEquals(2147483647, parse(base(freeLinks(), budget.formatted("2.147483647e9"), ""))
                .chains().get(0).solver().totalStepBudget());
    }

    @Test
    void parsesExplicitPolicyEnums() {
        String json = """
                {
                  "format_version": 1,
                  "units": {"length": "pixel", "angle": "degree"},
                  "roles": ["base", "arm", "tip", "goal"],
                  "chains": [{
                    "id": "support", "root": "base", "links": %s,
                    "effector_role": "tip", "target_id": "goal_target",
                    "failure_policy": "LEGACY_BEST_FINITE", "pose_policy": "LEGACY_REPLACE_LOCAL"
                  }],
                  "targets": [{
                    "id": "goal_target", "mode": "LEGACY_DIRECTION", "source_kind": "BONE", "source_role": "goal"
                  }]
                }
                """.formatted(freeLinks());
        ChainDefinition chain = parse(json).chains().get(0);
        assertEquals(FailurePolicy.LEGACY_BEST_FINITE, chain.failurePolicy());
        assertEquals(PosePolicy.LEGACY_REPLACE_LOCAL, chain.posePolicy());
        assertEquals(1f, parse(json).targets().get(0).weights().position());
        assertEquals(0f, parse(json).targets().get(0).weights().orientation());
    }

    @Test
    void mapsConstantChannelsAndConstantPoseOnBoneTarget() {
        String json = """
                {
                  "format_version": 1,
                  "units": {"length": "pixel", "angle": "degree"},
                  "roles": ["base", "arm", "tip", "goal"],
                  "chains": [{
                    "id": "support", "root": "base", "links": %s,
                    "effector_role": "tip", "target_id": "goal_target"
                  }],
                  "targets": [{
                    "id": "goal_target", "mode": "POSE", "source_kind": "BONE", "source_role": "goal",
                    "source_offset": {"position": [0, 0, 0], "orientation": [0, 0, 0, 1]},
                    "constant_channels": {"px": true, "py": false, "pz": true,
                                          "rx": true, "ry": true, "rz": true},
                    "constant_pose": {"position": [160, 320, 0], "orientation": [0, 0, 0, 1]},
                    "mask": {"px": true, "py": true, "pz": true, "rx": true, "ry": true, "rz": true},
                    "weights": {"position": 1, "orientation": 1}
                  }]
                }
                """.formatted(freeLinks());
        TargetDefinition target = parse(json).targets().get(0);
        assertTrue(target.mask().px() && target.mask().rx());
        assertTrue(target.constantChannels().px());
        assertTrue(!target.constantChannels().py());
        assertTrue(target.constantChannels().pz());
        assertTrue(target.constantChannels().rx() && target.constantChannels().ry()
                && target.constantChannels().rz());
        assertEquals(10f, target.constantPose().position().x(), 1.0e-7f);
        assertEquals(20f, target.constantPose().position().y(), 1.0e-7f);
        assertEquals(0f, target.constantPose().position().z(), 0f);
        assertEquals(1f, target.constantPose().orientation().w(), 0f);

        // Old JSON without the new fields leaves constantChannels null.
        assertNull(parse(base(freeLinks(), "", "")).targets().get(0).constantChannels());
    }
}
