package cn.kycraft.lattice.rendering.models.uml.dynamic.ik.runtime;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.IkRuntime;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.IkSolveResult;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.binding.IkRigBinder;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.solver.DlsChainKinematics;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.solver.IkSolverRegistry;
import cn.kycraft.lattice.rendering.models.uml.math.Transform;

/** Pins the pre-DOF six-hinge arithmetic, including each accepted-step prefix. */
class DlsHingeBitRegressionTest {
    @Test
    void sixHingesMatchThePreDofBits() throws Exception {
        StringBuilder bits = new StringBuilder();
        var rig = DlsFixtures.sixRig();
        var bound = IkRigBinder.bind(DlsFixtures.defaultAsset(), rig.skeleton(), rig.bindings());
        assertTrue(bound.isSuccess(), String.valueOf(bound.diagnostics()));
        var kinematics = DlsChainKinematics.capture(bound.rig().orElseThrow().chains().get(0),
                new RuntimeIkFixtures.TestPose(rig.skeleton()));
        for (float[] q : new float[][] { new float[6], DlsFixtures.KNOWN_ANGLES,
                { 0.2f, 0.2f, -0.4f, 1.1f, -1.2f, 0.5f } }) {
            append(bits, kinematics.positionJacobian(q));
            append(bits, kinematics.orientationJacobian(q));
        }
        for (int limit = 1; limit <= 30; limit++) {
            rig = DlsFixtures.sixRig();
            var defaults = DlsFixtures.defaultDls();
            var settings = DlsFixtures.dlsSettings(defaults.positionTolerance(), defaults.orientationTolerance(),
                    defaults.maxRotationStep(), defaults.totalStepBudget(), limit, defaults.damping(),
                    defaults.maxTranslationStep(), defaults.characteristicLength(), defaults.variableScales(),
                    defaults.seedStrategy());
            bound = IkRigBinder.bind(DlsFixtures.asset(DlsFixtures.sixJoints(), settings, DlsFixtures.NONZERO_OFFSET),
                    rig.skeleton(), rig.bindings());
            var pose = new RuntimeIkFixtures.TestPose(rig.skeleton());
            try (var runtime = IkRuntime.create(bound.rig().orElseThrow(), IkSolverRegistry.defaults())) {
                runtime.setChainTarget("arm", DlsFixtures.fullPose(DlsFixtures.effectorPose(DlsFixtures.KNOWN_ANGLES)));
                IkSolveResult result = runtime.evaluate(pose).result("arm").orElseThrow();
                bits.append(limit).append(' ').append(result.status()).append(' ')
                        .append(result.iterationsUsed()).append(' ').append(result.workUnitsReserved()).append(' ')
                        .append(Long.toHexString(Double.doubleToRawLongBits(result.positionResidualBlocks().orElseThrow())))
                        .append(' ').append(Long.toHexString(Double.doubleToRawLongBits(result.orientationResidualRadians().orElseThrow())))
                        .append(System.lineSeparator());
                for (int index = 0; index < 6; index++) {
                    var local = DlsPoseAssertions.localRotation(pose, rig.links().get(index));
                    append(bits, new float[] { DlsPoseAssertions.angle(local, DlsFixtures.SIX_HINGES.get(index)) });
                    append(bits, pose.readCorrection(rig.links().get(index), new Transform()).transform().get(new float[16]));
                }
            }
        }
        try (var input = getClass().getResourceAsStream("/ik/hinge-pre-dof.bits")) {
            assertTrue(input != null);
            assertEquals(new String(input.readAllBytes(), StandardCharsets.UTF_8), bits.toString());
        }
    }

    private static void append(StringBuilder bits, float[] values) {
        for (int index = 0; index < values.length; index++) {
            if (index > 0) { bits.append(' '); }
            bits.append(Integer.toHexString(Float.floatToRawIntBits(values[index])));
        }
        bits.append(System.lineSeparator());
    }
}
