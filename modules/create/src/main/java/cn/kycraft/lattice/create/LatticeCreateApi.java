package cn.kycraft.lattice.create;

/**
 * Public API for mods integrating with the Create module.
 */
public final class LatticeCreateApi {

    private static volatile boolean multiBogeyCarriageDefault = false;

    private static volatile boolean carriageYOffsetDefault = false;

    private static volatile boolean derailedOnBogeyOffsetDefault = false;

    private static volatile boolean contraptionWeatherFilterDefault = true;

    private LatticeCreateApi() {
    }

    /**
     * Overrides the generated default of the {@code enable_multi_bogey_carriage} common config
     * entry. Only the default is affected: a value already present in the config file still wins.
     * Call during mod construction, before configs are loaded.
     */
    public static void setMultiBogeyCarriageDefault(boolean enabled) {
        multiBogeyCarriageDefault = enabled;
    }

    /**
     * Sets the default for {@code enable_carriage_y_offset}. Call before common config
     * loads; an explicit value in the config file takes precedence.
     *
     * @param enabled whether carriages may use the Y offset by default
     */
    public static void setCarriageYOffsetDefault(boolean enabled) {
        carriageYOffsetDefault = enabled;
    }

    /**
     * Sets the default for {@code derailed_on_bogey_offset_overflow}. Call before common
     * config loads; an explicit value in the config file takes precedence.
     *
     * @param enabled whether bogey offset overflow causes derailment by default
     */
    public static void setDerailedOnBogeyOffsetDefault(boolean enabled) {
        derailedOnBogeyOffsetDefault = enabled;
    }

    /**
     * Overrides the default of the {@code enable_contraption_weather_filter} common config entry.
     * Call during mod construction, before configs load. An explicit config value takes priority.
     */
    public static void setContraptionWeatherFilterDefault(boolean enabled) {
        contraptionWeatherFilterDefault = enabled;
    }

    /** Current default used when the config entry is absent. */
    public static boolean getMultiBogeyCarriageDefault() {
        return multiBogeyCarriageDefault;
    }

    /**
     * @return the configured default, initially false, not the active common config value
     */
    public static boolean getCarriageYOffsetDefault() {return carriageYOffsetDefault;}

    /**
     * @return the configured default, initially false, not the active common config value
     */
    public static boolean getDerailedOnBogeyOffsetDefault() { return derailedOnBogeyOffsetDefault; }

    /**
     * @return the configured default, initially true, not the active common config value
     */
    public static boolean getContraptionWeatherFilterDefault() {
        return contraptionWeatherFilterDefault;
    }
}
