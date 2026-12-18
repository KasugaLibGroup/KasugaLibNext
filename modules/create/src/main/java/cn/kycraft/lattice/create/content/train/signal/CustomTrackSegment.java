package cn.kycraft.lattice.create.content.train.signal;

import net.minecraft.nbt.CompoundTag;

import java.util.UUID;

public class CustomTrackSegment {
    protected UUID segmentId;

    public CustomTrackSegment(UUID segmentId){
        this.segmentId = segmentId;
    }

    public CompoundTag write(){
        return new CompoundTag();
    }

    public void read(CompoundTag tag){

    }

    /** Called once after this segment has been removed from the railway topology. */
    public void onRemoved() {}

    public void onEarlyGlobalTick() {}
}
