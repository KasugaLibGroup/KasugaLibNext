package cn.kycraft.lattice.mixins.modelling;
import com.mojang.blaze3d.vertex.VertexBuffer;
import net.minecraft.client.renderer.LevelRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
@Mixin(LevelRenderer.class) public interface WorldViewSkyBuffersAccessor {
    @Accessor("starBuffer") VertexBuffer lattice$stars();
    @Accessor("skyBuffer") VertexBuffer lattice$sky();
    @Accessor("darkBuffer") VertexBuffer lattice$dark();
    @Accessor("cloudBuffer") VertexBuffer lattice$clouds();
}
