package cn.kycraft.lattice.rendering.models.mc.typo.bbmodel;

import cn.kycraft.lattice.rendering.models.uml.structure.material.data.MaterialAlphaMode;
import cn.kycraft.lattice.rendering.models.uml.structure.material.data.MaterialData;
import org.jetbrains.annotations.Nullable;

import java.awt.image.BufferedImage;

/**
 * Alpha contract inferred from a Blockbench texture.
 *
 * <p>Native BBModel texture entries commonly leave {@code render_mode} at {@code default}, so that
 * field cannot distinguish opaque and cutout content. Inspect the decoded image instead: transparent
 * texels must discard or blend or they render as black holes.
 *
 * @param alphaMode renderer-facing alpha mode
 * @param alphaCutoff cutout threshold
 */
record BbModelMaterialData(MaterialAlphaMode alphaMode, float alphaCutoff) implements MaterialData {

    static final float DEFAULT_ALPHA_CUTOFF = 0.5f;

    record EmissiveMaps(BufferedImage albedo, BufferedImage specular) {}

    /** Blockbench reserves alpha zero for holes. Remaining texels are solid, with 255 fully lit by the scene. */
    static EmissiveMaps splitEmission(BufferedImage source) {
        int width = source.getWidth();
        int height = source.getHeight();
        BufferedImage albedo = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        BufferedImage specular = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                int argb = source.getRGB(x, y);
                int alpha = argb >>> 24;
                int emission = alpha == 0 ? 0 : 255 - alpha;
                albedo.setRGB(x, y, alpha == 0 ? argb : argb | 0xff000000);
                // Match RenderState.getSpecularMapDefaultImage for the three non-emission channels.
                specular.setRGB(x, y, (emission << 24) | 0x000a0a00);
            }
        }
        return new EmissiveMaps(albedo, specular);
    }

    static BbModelMaterialData from(@Nullable BufferedImage image) {
        if (image == null) {
            return new BbModelMaterialData(MaterialAlphaMode.OPAQUE, DEFAULT_ALPHA_CUTOFF);
        }
        boolean transparent = false;
        for (int y = 0; y < image.getHeight(); y++) {
            for (int x = 0; x < image.getWidth(); x++) {
                int alpha = image.getRGB(x, y) >>> 24;
                if (alpha == 255) continue;
                transparent = true;
                if (alpha != 0) {
                    return new BbModelMaterialData(MaterialAlphaMode.BLEND, DEFAULT_ALPHA_CUTOFF);
                }
            }
        }
        return new BbModelMaterialData(
                transparent ? MaterialAlphaMode.MASK : MaterialAlphaMode.OPAQUE,
                DEFAULT_ALPHA_CUTOFF
        );
    }
}
