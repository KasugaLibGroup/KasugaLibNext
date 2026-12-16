package cn.kycraft.lattice.rendering.models.uml.dynamic.ik.codec;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.util.List;

import org.junit.jupiter.api.Test;

import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.ChainDefinition;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.IkAssetDefinition;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.JointDefinition;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.JointReference;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.JointType;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.SolverSettings;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.TargetDefinition;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.TargetMode;

/** §4.4 的 legacy 位置链示例必须能被严格 parser 解码为 canonical 定义。 */
class IkAssetParserExampleTest {

    static final String EXAMPLE = """
            {
              "format_version": 1,
              "units": {"length": "pixel", "angle": "degree"},
              "roles": ["base", "arm", "tip", "goal"],
              "chains": [{
                "id": "support",
                "root": "base",
                "links": [
                  {"role": "base", "type": "FREE_ROTATION", "reference": "INPUT"},
                  {"role": "arm", "type": "LEGACY_EULER", "reference": "INPUT", "legacy_euler_min": [-90, -45, -30], "legacy_euler_max": [90, 45, 30]}
                ],
                "effector_role": "tip",
                "effector_offset": {"position": [0, 0, 0], "orientation": [0, 0, 0, 1]},
                "target_id": "industrial_arm_goal",
                "solver": {"algorithm": "lattice:caliko", "outer_passes": 8, "fabrik_iterations": 16, "position_tolerance": 0.01, "orientation_tolerance": 0.1, "max_rotation_step": 45, "total_step_budget": 256}
              }],
              "targets": [{
                "id": "industrial_arm_goal", "mode": "POSITION", "source_kind": "BONE", "source_role": "goal",
                "source_offset": {"position": [0, 0, 0], "orientation": [0, 0, 0, 1]},
                "mask": {"px": true, "py": true, "pz": true, "rx": false, "ry": false, "rz": false},
                "weights": {"position": 1, "orientation": 0}
              }],
              "diamonds": []
            }
            """;

    @Test
    void parsesDesignExample() {
        IkParseResult result = IkAssetParser.parse(EXAMPLE, IkParseOptions.defaults());
        assertTrue(result.isSuccess(), () -> String.valueOf(result.diagnostics()));
        IkAssetDefinition asset = result.definition().orElseThrow();

        assertEquals(1, asset.formatVersion());
        assertEquals(List.of("base", "arm", "tip", "goal"), asset.roles());
        assertTrue(asset.diamonds().isEmpty());

        ChainDefinition chain = asset.chains().get(0);
        assertEquals("support", chain.id());
        assertEquals("base", chain.root());
        assertEquals("tip", chain.effectorRole());
        assertEquals("industrial_arm_goal", chain.targetId());
        assertEquals(2, chain.links().size());
        assertEquals(0f, chain.effectorOffset().position().x);

        JointDefinition base = chain.links().get(0);
        assertEquals(JointType.FREE_ROTATION, base.type());
        assertEquals(JointReference.INPUT, base.reference());

        JointDefinition arm = chain.links().get(1);
        assertEquals(JointType.LEGACY_EULER, arm.type());
        assertEquals(-1.5707964f, arm.legacyEulerMin()[0], 1.0e-6f);
        assertEquals(-0.7853982f, arm.legacyEulerMin()[1], 1.0e-6f);
        assertEquals(-0.5235988f, arm.legacyEulerMin()[2], 1.0e-6f);
        assertEquals(1.5707964f, arm.legacyEulerMax()[0], 1.0e-6f);
        assertEquals(0.7853982f, arm.legacyEulerMax()[1], 1.0e-6f);
        assertEquals(0.5235988f, arm.legacyEulerMax()[2], 1.0e-6f);

        SolverSettings solver = chain.solver();
        assertEquals("lattice:caliko", solver.algorithm());
        assertEquals(0.000625f, solver.positionTolerance());
        assertEquals((float) Math.toRadians(0.1), solver.orientationTolerance());
        assertEquals((float) Math.toRadians(45), solver.maxRotationStep());
        assertEquals(256, solver.totalStepBudget());
        assertEquals(8, solver.outerPasses());
        assertEquals(16, solver.fabrikIterations());

        TargetDefinition target = asset.targets().get(0);
        assertEquals(TargetMode.POSITION, target.mode());
        assertEquals("goal", target.sourceRole());
        assertTrue(target.mask().px());
        assertTrue(target.mask().py());
        assertTrue(target.mask().pz());
        assertFalse(target.mask().rx());
        assertEquals(1f, target.weights().position());
        assertEquals(0f, target.weights().orientation());
    }

    @Test
    void parsesFromUtf8Bytes() {
        IkParseResult result = IkAssetParser.parse(EXAMPLE.getBytes(StandardCharsets.UTF_8), IkParseOptions.defaults());
        assertTrue(result.isSuccess(), () -> String.valueOf(result.diagnostics()));
        assertEquals("support", result.definition().orElseThrow().chains().get(0).id());
    }
}
