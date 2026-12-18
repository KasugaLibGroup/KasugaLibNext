package cn.kycraft.lattice.rendering.models.mc.java_and_bedrock.data;

import cn.kycraft.lattice.rendering.models.mc.source.texture.LatticeTextureManager;
import cn.kycraft.lattice.rendering.models.uml.structure.material.data.TextureData;
import lombok.Getter;
import lombok.NonNull;
import lombok.Setter;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;

public class MCTextureData implements TextureData, SpriteHolder {

    @NonNull
    @Getter
    private final Object identifier;

    @NonNull
    @Getter
    private final LatticeTextureManager textureManager;

    @Setter
    private boolean dividedByTextureSize;

    public MCTextureData(@NonNull Object identifier, @NonNull LatticeTextureManager textureManager) {
        this(identifier, textureManager, false);
    }

    public MCTextureData(@NonNull Object identifier, @NonNull LatticeTextureManager textureManager, boolean dividedByTextureSize) {
        this.identifier = identifier;
        this.textureManager = textureManager;
        this.dividedByTextureSize = dividedByTextureSize;
    }

    public TextureAtlasSprite getSprite() {
        return textureManager.get(identifier);
    }

    @Override
    public boolean shouldDividedByTextureSize() {
        return dividedByTextureSize;
    }
}
