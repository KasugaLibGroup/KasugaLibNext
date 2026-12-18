package cn.kycraft.lattice.rendering.models.uml.dynamic.ik;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class IkSolverSettingsTest {

    @Test
    void calikoDefaultsMatchDocumentedLiterals() {
        SolverSettings settings = SolverSettings.calikoDefaults();
        assertEquals("lattice:caliko", settings.algorithm());
        assertEquals(0.000625f, settings.positionTolerance(), 0f);
        assertEquals(0.0017453293f, settings.orientationTolerance(), 1e-9f);
        assertEquals(0.7853982f, settings.maxRotationStep(), 1e-7f);
        assertEquals(256, settings.totalStepBudget());
        assertEquals(8, settings.outerPasses());
        assertEquals(16, settings.fabrikIterations());
        assertEquals(0, settings.iterations());
        assertEquals(0f, settings.damping(), 0f);
        assertEquals(0f, settings.maxTranslationStep(), 0f);
        assertEquals(0f, settings.characteristicLength(), 0f);
        assertEquals(0, settings.variableScales().length);
        assertEquals("", settings.seedStrategy());
    }

    @Test
    void calikoBranchRejectsDlsFields() {
        assertThrows(IllegalArgumentException.class, () -> new SolverSettings("lattice:caliko", 0.000625f,
                0.0017453293f, 0.7853982f, 256, 8, 16, 1, 0.1f, 0f, 0f, new float[0], ""));
        assertThrows(IllegalArgumentException.class, () -> new SolverSettings("lattice:caliko", 0.000625f,
                0.0017453293f, 0.7853982f, 256, 8, 16, 0, 0.1f, 0f, 0f, new float[0], ""));
        assertThrows(IllegalArgumentException.class, () -> new SolverSettings("lattice:caliko", 0.000625f,
                0.0017453293f, 0.7853982f, 256, 8, 16, 0, 0f, 0.1f, 0f, new float[0], ""));
        assertThrows(IllegalArgumentException.class, () -> new SolverSettings("lattice:caliko", 0.000625f,
                0.0017453293f, 0.7853982f, 256, 8, 16, 0, 0f, 0f, 0f, new float[] { 1f }, ""));
        assertThrows(IllegalArgumentException.class, () -> new SolverSettings("lattice:caliko", 0.000625f,
                0.0017453293f, 0.7853982f, 256, 8, 16, 0, 0f, 0f, 0f, new float[0], "previous"));
        assertThrows(IllegalArgumentException.class, () -> new SolverSettings("lattice:caliko_terminal", 0.000625f,
                0.0017453293f, 0.7853982f, 256, 0, 16, 0, 0f, 0f, 0f, new float[0], ""));
        assertThrows(IllegalArgumentException.class, () -> new SolverSettings("lattice:caliko_terminal", 0.000625f,
                0.0017453293f, 0.7853982f, 256, 8, 0, 0, 0f, 0f, 0f, new float[0], ""));
    }

    @Test
    void dlsBranchRequiresCompleteParametersAndNoCalikoFields() {
        SolverSettings valid = IkTestFixtures.dls();
        assertEquals(32, valid.iterations());
        assertEquals(6, valid.variableScales().length);

        assertThrows(IllegalArgumentException.class, () -> new SolverSettings("lattice:dls", 0.000625f,
                0.0017453293f, 0.7853982f, 256, 0, 0, 0, 0.05f, 0.25f, 0.5f,
                new float[] { 1f }, "previous"));
        assertThrows(IllegalArgumentException.class, () -> new SolverSettings("lattice:dls", 0.000625f,
                0.0017453293f, 0.7853982f, 256, 0, 0, 32, 0f, 0.25f, 0.5f,
                new float[] { 1f }, "previous"));
        // Zero rotation DOF is schema-valid; the provider/runtime reject FIXED joints at admission.
        assertEquals(0, new SolverSettings("lattice:dls", 0.000625f,
                0.0017453293f, 0.7853982f, 256, 0, 0, 32, 0.05f, 0.25f, 0.5f,
                new float[0], "previous").variableScales().length);
        assertThrows(IllegalArgumentException.class, () -> new SolverSettings("lattice:dls", 0.000625f,
                0.0017453293f, 0.7853982f, 256, 0, 0, 32, 0.05f, 0.25f, 0.5f,
                new float[] { 1f }, " "));
        assertThrows(IllegalArgumentException.class, () -> new SolverSettings("lattice:dls", 0.000625f,
                0.0017453293f, 0.7853982f, 256, 4, 0, 32, 0.05f, 0.25f, 0.5f,
                new float[] { 1f }, "previous"));
        assertThrows(IllegalArgumentException.class, () -> new SolverSettings("lattice:dls", 0.000625f,
                0.0017453293f, 0.7853982f, 256, 0, 4, 32, 0.05f, 0.25f, 0.5f,
                new float[] { 1f }, "previous"));
    }

    @Test
    void dlsVariableScalesMustBePositiveAndFinite() {
        assertThrows(IllegalArgumentException.class, () -> new SolverSettings("lattice:dls", 0.000625f,
                0.0017453293f, 0.7853982f, 256, 0, 0, 32, 0.05f, 0.25f, 0.5f,
                new float[] { 1f, 0f }, "previous"));
        assertThrows(IllegalArgumentException.class, () -> new SolverSettings("lattice:dls", 0.000625f,
                0.0017453293f, 0.7853982f, 256, 0, 0, 32, 0.05f, 0.25f, 0.5f,
                new float[] { 1f, Float.NaN }, "previous"));
        assertThrows(IllegalArgumentException.class, () -> new SolverSettings("lattice:dls", 0.000625f,
                0.0017453293f, 0.7853982f, 256, 0, 0, 32, 0.05f, 0.25f, 0.5f,
                new float[] { 1f, -1f }, "previous"));
    }

    @Test
    void unknownAlgorithmOnlyAppliesCommonValidation() {
        SolverSettings custom = new SolverSettings("studio:fabrik", 0.001f, 0.002f, 0.3f, 64,
                0, 0, 0, 0f, 0f, 0f, new float[0], "");
        assertEquals("studio:fabrik", custom.algorithm());
        assertEquals(64, custom.totalStepBudget());
    }

    @Test
    void rejectsInvalidCommonNumbers() {
        assertThrows(IllegalArgumentException.class, () -> new SolverSettings("studio:fabrik", 0f,
                0.002f, 0.3f, 64, 0, 0, 0, 0f, 0f, 0f, new float[0], ""));
        assertThrows(IllegalArgumentException.class, () -> new SolverSettings("studio:fabrik", Float.NaN,
                0.002f, 0.3f, 64, 0, 0, 0, 0f, 0f, 0f, new float[0], ""));
        assertThrows(IllegalArgumentException.class, () -> new SolverSettings("studio:fabrik", 0.001f,
                0f, 0.3f, 64, 0, 0, 0, 0f, 0f, 0f, new float[0], ""));
        assertThrows(IllegalArgumentException.class, () -> new SolverSettings("studio:fabrik", 0.001f,
                0.002f, -0.3f, 64, 0, 0, 0, 0f, 0f, 0f, new float[0], ""));
        assertThrows(IllegalArgumentException.class, () -> new SolverSettings("studio:fabrik", 0.001f,
                0.002f, Float.NaN, 64, 0, 0, 0, 0f, 0f, 0f, new float[0], ""));
        assertThrows(IllegalArgumentException.class, () -> new SolverSettings("studio:fabrik", 0.001f,
                0.002f, 0.3f, 0, 0, 0, 0, 0f, 0f, 0f, new float[0], ""));
        assertThrows(IllegalArgumentException.class, () -> new SolverSettings("studio:fabrik", 0.001f,
                0.002f, 0.3f, 64, -1, 0, 0, 0f, 0f, 0f, new float[0], ""));
        assertThrows(IllegalArgumentException.class, () -> new SolverSettings("studio:fabrik", 0.001f,
                0.002f, 0.3f, 64, 0, -1, 0, 0f, 0f, 0f, new float[0], ""));
        assertThrows(IllegalArgumentException.class, () -> new SolverSettings("studio:fabrik", 0.001f,
                0.002f, 0.3f, 64, 0, 0, -1, 0f, 0f, 0f, new float[0], ""));
        assertThrows(IllegalArgumentException.class, () -> new SolverSettings("", 0.001f,
                0.002f, 0.3f, 64, 0, 0, 0, 0f, 0f, 0f, new float[0], ""));
    }

    @Test
    void defensivelyCopiesVariableScalesAndNormalizesNullSeedStrategy() {
        float[] scales = { 1f, 2f, 3f };
        SolverSettings settings = new SolverSettings("studio:fabrik", 0.000625f, 0.0017453293f, 0.7853982f, 256,
                0, 0, 0, 0f, 0f, 0f, scales, null);
        scales[0] = 99f;
        assertArrayEquals(new float[] { 1f, 2f, 3f }, settings.variableScales(), 0f);
        settings.variableScales()[1] = 42f;
        assertArrayEquals(new float[] { 1f, 2f, 3f }, settings.variableScales(), 0f);
        assertEquals("", settings.seedStrategy());
    }
}
