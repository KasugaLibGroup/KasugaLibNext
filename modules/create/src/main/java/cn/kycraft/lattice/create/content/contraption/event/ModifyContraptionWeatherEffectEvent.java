package cn.kycraft.lattice.create.content.contraption.event;

import com.simibubi.create.content.contraptions.AbstractContraptionEntity;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;
import net.neoforged.bus.api.Event;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Fired on the NeoForge game bus each running client tick for nearby, render-ready contraptions.
 * The initial values come from local weather and entity speed, including in clear weather and at rest.
 * Listeners may override the values for the current tick.
 */
public final class ModifyContraptionWeatherEffectEvent extends Event {
    public enum Mode {
        OFF, WATER_MIST, SNOW_MIST, BLOWING_SAND
    }

    private final AbstractContraptionEntity entity;
    private final double speed;
    private Mode mode;
    private float fogAmount;
    private float particleAmount;
    private float snowWakeAmount;
    private boolean requiresSkyExposure = true;
    private Direction fogWakeDirection;

    public ModifyContraptionWeatherEffectEvent(AbstractContraptionEntity entity, double speed, Mode mode,
                                               float fogAmount, float particleAmount) {
        this.entity = Objects.requireNonNull(entity, "entity");
        this.speed = speed;
        setMode(mode);
        setFogAmount(fogAmount);
        setParticleAmount(particleAmount);
    }

    public AbstractContraptionEntity getEntity() {
        return entity;
    }

    public Level getLevel() {
        return entity.level();
    }

    /** The entity's translational speed, in blocks per tick. */
    public double getSpeed() {
        return speed;
    }

    public Mode getMode() {
        return mode;
    }

    public void setMode(Mode mode) {
        this.mode = Objects.requireNonNull(mode, "mode");
    }

    public float getFogAmount() {
        return fogAmount;
    }

    /** Controls mist density for the selected mode. */
    public void setFogAmount(float fogAmount) {
        this.fogAmount = normalize(fogAmount);
    }

    public float getParticleAmount() {
        return particleAmount;
    }

    /** Controls vanilla particles in {@link Mode#SNOW_MIST} and {@link Mode#BLOWING_SAND}. */
    public void setParticleAmount(float particleAmount) {
        this.particleAmount = normalize(particleAmount);
    }

    public float getSnowWakeAmount() {
        return snowWakeAmount;
    }

    /** Controls how much trackside snow a moving train lifts, independently of the precipitation mode. */
    public void setSnowWakeAmount(float snowWakeAmount) {
        this.snowWakeAmount = normalize(snowWakeAmount);
    }

    public boolean requiresSkyExposure() {
        return requiresSkyExposure;
    }

    public void setRequiresSkyExposure(boolean requiresSkyExposure) {
        this.requiresSkyExposure = requiresSkyExposure;
    }

    public @Nullable Direction getFogWakeDirection() {
        return fogWakeDirection;
    }

    /**
     * Emits additional, longer-lived water mist from the selected horizontal face in contraption-local coordinates.
     * {@code null} disables the extra emission. The wake shares the surface mist's density and exposure rules.
     */
    public void setFogWakeDirection(@Nullable Direction direction) {
        if (direction != null && !direction.getAxis().isHorizontal()) {
            throw new IllegalArgumentException("Fog wake direction must be horizontal");
        }
        fogWakeDirection = direction;
    }

    private static float normalize(float amount) {
        return Float.isFinite(amount) ? Mth.clamp(amount, 0f, 1f) : 0f;
    }
}
