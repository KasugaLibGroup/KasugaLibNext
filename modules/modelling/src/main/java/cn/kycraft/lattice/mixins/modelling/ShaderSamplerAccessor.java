package cn.kycraft.lattice.mixins.modelling;

import net.minecraft.client.renderer.ShaderInstance;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

import java.util.List;

@Mixin(ShaderInstance.class)
public interface ShaderSamplerAccessor {
    @Accessor("samplerNames")
    List<String> lattice$getSamplerNames();
}
