package cn.kycraft.lattice.rendering.models.uml.dynamic.ik.solver;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** The damping diagonal load is formed in double so tiny finite settings stay meaningful. */
class DlsSolverDampingTest {

    @Test
    void tinyPositiveFactorPairDoesNotUnderflowToTheFallback() {
        double load = DlsSolver.diagonalLoad(1.0e-30f, 1.0e-30f);
        assertEquals(1.0e-60d, load, 1.0e-66d);
        assertTrue(load > 0d && load < 1.0e-50d,
                "must not be replaced by the 1e-6 fallback, was " + load);
    }

    @Test
    void normalValuesStayInBlockUnits() {
        assertEquals(0.05d, DlsSolver.diagonalLoad(0.05f, 1f), 1.0e-7d);
        assertEquals(0.2d, DlsSolver.diagonalLoad(0.1f, 2f), 1.0e-7d);
    }
}
