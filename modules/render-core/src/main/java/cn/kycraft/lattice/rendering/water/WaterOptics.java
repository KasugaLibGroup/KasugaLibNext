package cn.kycraft.lattice.rendering.water;

/**
 * Per-surface light absorption, in-scattering and near-shore foam settings.
 *
 * @param absorptionRed red-channel absorption per world-space unit
 * @param absorptionGreen green-channel absorption per world-space unit
 * @param absorptionBlue blue-channel absorption per world-space unit
 * @param scatterRed red-channel in-scattering strength
 * @param scatterGreen green-channel in-scattering strength
 * @param scatterBlue blue-channel in-scattering strength
 * @param shorelineFoam near-shore foam strength
 */
public record WaterOptics(float absorptionRed, float absorptionGreen, float absorptionBlue,
                          float scatterRed, float scatterGreen, float scatterBlue, float shorelineFoam) {
    /** Default absorption and scattering values with shoreline foam disabled. */
    public static final WaterOptics DEFAULT = new WaterOptics(3.6f, 1.6f, .24f, .008f, .075f, .46f, 0);
    /** Lower-absorption palette intended for clear coastal water. */
    public static final WaterOptics CLEAR_COAST = new WaterOptics(.42f, .20f, .075f, .018f, .085f, .22f, .24f);

    /**
     * Validates the optical coefficients.
     *
     * @param absorptionRed red-channel absorption per world-space unit
     * @param absorptionGreen green-channel absorption per world-space unit
     * @param absorptionBlue blue-channel absorption per world-space unit
     * @param scatterRed red-channel in-scattering strength
     * @param scatterGreen green-channel in-scattering strength
     * @param scatterBlue blue-channel in-scattering strength
     * @param shorelineFoam near-shore foam strength
     * @throws IllegalArgumentException if an absorption coefficient is outside [0, 20]
     *         or another coefficient is outside [0, 1]
     */
    public WaterOptics {
        check(absorptionRed, 20, "absorptionRed");
        check(absorptionGreen, 20, "absorptionGreen");
        check(absorptionBlue, 20, "absorptionBlue");
        check(scatterRed, 1, "scatterRed");
        check(scatterGreen, 1, "scatterGreen");
        check(scatterBlue, 1, "scatterBlue");
        check(shorelineFoam, 1, "shorelineFoam");
    }

    private static void check(float value, float maximum, String name) {
        if (!Float.isFinite(value) || value < 0 || value > maximum)
            throw new IllegalArgumentException(name + " must be finite and in [0, " + maximum + "]");
    }
}
