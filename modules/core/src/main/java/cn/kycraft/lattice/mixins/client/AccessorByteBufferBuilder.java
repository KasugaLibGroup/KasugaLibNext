package cn.kycraft.lattice.mixins.client;

import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
@Mixin(ByteBufferBuilder.class)
public interface AccessorByteBufferBuilder {

    @Accessor("pointer")
    long lattice$getPointer();

    @Accessor("capacity")
    int lattice$getCapacity();

    @Accessor("writeOffset")
    void lattice$setWriteOffset(int writeOffset);
}
