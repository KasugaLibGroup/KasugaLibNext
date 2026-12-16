package cn.kycraft.lattice.rendering.output.mc;

import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import cn.kycraft.lattice.mixins.modelling.*;
import cn.kycraft.lattice.rendering.models.mc.compat.iris.IrisCompat;
import net.minecraft.client.renderer.*;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Set;

final class CameraNativeResources {
    static void close(LevelRenderer renderer, RenderBuffers buffers) {
        if (renderer != null) {
            var sky = (WorldViewSkyBuffersAccessor) renderer;
            for (var buffer : new com.mojang.blaze3d.vertex.VertexBuffer[]{sky.lattice$stars(), sky.lattice$sky(), sky.lattice$dark(), sky.lattice$clouds()})
                if (buffer != null) buffer.close();
        }
        Set<ByteBufferBuilder> nativeBuffers = Collections.newSetFromMap(new IdentityHashMap<>());
        for (var type : RenderType.chunkBufferLayers()) nativeBuffers.add(buffers.fixedBufferPack().buffer(type));
        collect(buffers.bufferSource(), nativeBuffers);
        collect(buffers.crumblingBufferSource(), nativeBuffers);
        collect(((WorldViewOutlineBuffersAccessor) buffers.outlineBufferSource()).lattice$outline(), nativeBuffers);
        nativeBuffers.remove(null); nativeBuffers.forEach(ByteBufferBuilder::close);
        ((CameraBufferPool) buffers.sectionBufferPool()).lattice$close();
    }
    private static void collect(MultiBufferSource.BufferSource source, Set<ByteBufferBuilder> nativeBuffers) {
        IrisCompat.closeCameraBuffers(source);
        var access = (WorldViewNativeBuffersAccessor) source;
        nativeBuffers.add(access.lattice$shared());
        if (access.lattice$fixed() != null) nativeBuffers.addAll(access.lattice$fixed().values());
    }
}
