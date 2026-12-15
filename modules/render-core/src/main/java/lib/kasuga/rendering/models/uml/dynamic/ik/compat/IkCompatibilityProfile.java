package lib.kasuga.rendering.models.uml.dynamic.ik.compat;

import lib.kasuga.rendering.models.uml.dynamic.ik.*;

/** Internal legacy contract, identified by the explicit finite-partial-solution policy. */
public final class IkCompatibilityProfile {
    private IkCompatibilityProfile() {}

    public static boolean isLegacy(ChainDefinition chain) {
        return chain.failurePolicy() == FailurePolicy.LEGACY_BEST_FINITE;
    }

    /** Preserve both old iteration ceilings; reserve every possible outer pass, without truncation. */
    public static SolverSettings settings(int iterations, float tolerance, float maxRotationStep) {
        return new SolverSettings("kasuga:caliko", tolerance, tolerance, maxRotationStep,
                Math.multiplyExact(iterations, iterations + 1), iterations, iterations,
                0, 0, 0, 0, new float[0], "");
    }
}
