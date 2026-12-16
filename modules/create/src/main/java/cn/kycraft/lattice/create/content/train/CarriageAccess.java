package cn.kycraft.lattice.create.content.train;

import com.simibubi.create.content.trains.entity.CarriageBogey;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;

import java.util.Collection;
import java.util.List;

/**
 * Access to the extra interior bogeys and their carriage-relative positions stored on a
 * {@code Carriage} by {@code CarriageMixin}.
 *
 * <p>Declared outside the mixin package because Mixin forbids referencing classes in a package
 * owned by its config; the mixin implements it and ordinary code casts the target to it. The two
 * lists are index-aligned, use the carriage-local block frame of {@code Contraption#toLocalPos},
 * and are empty for a normal one/two-bogey carriage. They are filled during server assembly,
 * restored by {@code CarriageMixin#write}/{@code read}, and replaced wholesale by
 * {@code CarriageExtraBogeySync} on the client.
 */
public interface CarriageAccess {

    /** Create's saved carriage entity, replaced on serialization. Treat the returned tag as read-only. */
    CompoundTag lattice$getSavedEntity();

    /** Appends interior bogeys to the live list; does not clear it first. */
    void lattice$addRedundantBogeys(Collection<CarriageBogey> bogeys);

    /** The registered interior bogeys, in track order. Live and mutable. */
    List<CarriageBogey> lattice$getRedundantBogeys();

    /** Appends the matching carriage-local positions to the live list. */
    void lattice$addRedundantBogeyPositions(Collection<BlockPos> positions);

    /** The registered interior bogey positions, in the carriage-local block frame. */
    List<BlockPos> lattice$getRedundantBogeyPositions();

    /**
     * The offset used for gameplay on this side: the authoritative plain value on the server, the
     * smoothed value on the client.
     */
    float lattice$getYOffset();

    /** The offset for rendering: the plain value on the server, interpolated on the client. */
    float lattice$getInterpolatedYOffset(float partialTicks);

    /** Restores the server-authoritative value from disk, without interpolation. */
    void lattice$restoreYOffset(float value);

    /**
     * Client side: starts (or re-targets) the interpolation towards a freshly synced server value.
     * The client eases its rendered offset towards it instead of snapping.
     */
    void lattice$applySyncedYOffset(float value);

    /** Client side: advances the sync interpolation by one tick. */
    void lattice$tickYOffsetInterpolation();
}
