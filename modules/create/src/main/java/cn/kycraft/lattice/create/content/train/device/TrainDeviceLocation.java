package cn.kycraft.lattice.create.content.train.device;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;

import java.util.Objects;
import java.util.UUID;

/**
 * Identifies a device position on a carriage. Equality and hashing use the stable carriage ID
 * and carriage-local block position. Use {@link #sameRouting(TrainDeviceLocation)} when a route
 * also depends on the current train and carriage index.
 *
 * @param trainId current train identity
 * @param carriageIndex current zero-based index of the carriage in that train
 * @param carriageId stable carriage identity
 * @param position block position in carriage-local coordinates, stored as an immutable copy
 */
public record TrainDeviceLocation(
        UUID trainId, int carriageIndex, UUID carriageId, BlockPos position) {
    /**
     * Validates the route and captures the block position.
     *
     * @throws IllegalArgumentException if {@code carriageIndex} is negative
     * @throws NullPointerException if an identity or the position is {@code null}
     */
    public TrainDeviceLocation {
        Objects.requireNonNull(trainId);
        Objects.requireNonNull(carriageId, "Stable carriage identity is required");
        position = Objects.requireNonNull(position).immutable();
        if (carriageIndex < 0) throw new IllegalArgumentException("carriageIndex");
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof TrainDeviceLocation p
                && carriageId.equals(p.carriageId)
                && position.equals(p.position);
    }

    @Override
    public int hashCode() {
        return Objects.hash(carriageId, position);
    }

    /**
     * Checks device identity and current routing metadata together.
     *
     * @param other location to compare, possibly {@code null}
     * @return whether both locations identify the same device position, train and carriage index
     */
    public boolean sameRouting(TrainDeviceLocation other) {
        return equals(other)
                && trainId.equals(other.trainId)
                && carriageIndex == other.carriageIndex;
    }

    /**
     * Decodes a location from a tag written by {@link #write(CompoundTag)}.
     *
     * @param tag location tag containing the train and stable carriage IDs
     * @return decoded location
     * @throws IllegalArgumentException if a UUID is missing or malformed, or the index is negative
     */
    public static TrainDeviceLocation read(CompoundTag tag) {
        return new TrainDeviceLocation(
                tag.getUUID("TrainId"),
                tag.getInt("CarriageIndex"),
                tag.getUUID("CarriageId"),
                BlockPos.of(tag.getLong("Position")));
    }

    /**
     * Writes the route and stable device position into a caller-owned tag.
     *
     * @param tag destination tag; location fields overwrite corresponding keys
     * @return the supplied tag
     */
    public CompoundTag write(CompoundTag tag) {
        tag.putUUID("TrainId", trainId);
        tag.putInt("CarriageIndex", carriageIndex);
        tag.putUUID("CarriageId", carriageId);
        tag.putLong("Position", position.asLong());
        return tag;
    }
}
