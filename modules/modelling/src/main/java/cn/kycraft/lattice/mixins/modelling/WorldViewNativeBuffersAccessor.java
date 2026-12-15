package cn.kycraft.lattice.mixins.modelling;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import java.util.SequencedMap;
@Mixin(MultiBufferSource.BufferSource.class) public interface WorldViewNativeBuffersAccessor {
    @Accessor("sharedBuffer") ByteBufferBuilder lattice$shared();
    @Accessor("fixedBuffers") SequencedMap<RenderType, ByteBufferBuilder> lattice$fixed();
}
