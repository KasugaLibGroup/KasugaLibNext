package cn.kycraft.lattice.create.content.train.device;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;

import java.util.Objects;
import java.util.UUID;

/** A stable local key plus current routing metadata. */
public record TrainDeviceLocation(
        UUID trainId, int carriageIndex, UUID carriageId, BlockPos position) {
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

    public boolean sameRouting(TrainDeviceLocation other) {
        return equals(other)
                && trainId.equals(other.trainId)
                && carriageIndex == other.carriageIndex;
    }

    public static TrainDeviceLocation read(CompoundTag tag) {
        return new TrainDeviceLocation(
                tag.getUUID("TrainId"),
                tag.getInt("CarriageIndex"),
                tag.getUUID("CarriageId"),
                BlockPos.of(tag.getLong("Position")));
    }

    public CompoundTag write(CompoundTag tag) {
        tag.putUUID("TrainId", trainId);
        tag.putInt("CarriageIndex", carriageIndex);
        tag.putUUID("CarriageId", carriageId);
        tag.putLong("Position", position.asLong());
        return tag;
    }
}
