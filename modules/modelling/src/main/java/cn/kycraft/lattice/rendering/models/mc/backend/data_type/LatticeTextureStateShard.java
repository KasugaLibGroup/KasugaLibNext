package cn.kycraft.lattice.rendering.models.mc.backend.data_type;

import com.mojang.blaze3d.systems.RenderSystem;
import cn.kycraft.lattice.rendering.models.mc.compat.iris.IrisCompat;
import cn.kycraft.lattice.rendering.models.mc.source.texture.CombinedTextureManager;
import net.minecraft.client.renderer.RenderStateShard;
import net.minecraft.client.renderer.ShaderInstance;

import java.util.function.Supplier;

public class LatticeTextureStateShard extends RenderStateShard.EmptyTextureStateShard {

    public LatticeTextureStateShard(Supplier<CombinedTextureManager> textureSup) {
        super(() -> {
            CombinedTextureManager texture = textureSup.get();
            ShaderInstance instance = RenderSystem.getShader();
            if (instance == null) return;
            RenderSystem.setShaderTexture(0, texture.getTextureAtlas().location());
        }, () -> {});
    }
}
