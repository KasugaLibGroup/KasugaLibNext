package cn.kycraft.lattice.mixins.client;

import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.blaze3d.vertex.VertexFormatElement;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(BufferBuilder.class)
public interface AccessorBufferBuilder {

    @Invoker("beginElement")
    long lattice$beginElement(VertexFormatElement element);

    @Accessor("buffer")
    ByteBufferBuilder getBuffer();

    @Accessor("vertexSize")
    int getVertexSize();

    @Accessor("vertices")
    int getVertices();

    @Accessor("vertices")
    void setVertices(int vertices);

    @Accessor("format")
    VertexFormat getVertexFormat();
}
