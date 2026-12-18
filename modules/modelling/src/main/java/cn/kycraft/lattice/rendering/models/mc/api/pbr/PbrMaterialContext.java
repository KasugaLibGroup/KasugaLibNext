package cn.kycraft.lattice.rendering.models.mc.api.pbr;

import net.minecraft.resources.ResourceLocation;

/**
 * Immutable snapshot of PMX material data exposed to PBR conversion rules.
 *
 * <p>Rules receive this context per material and return a conversion result without mutating
 * the source model. Components mirror the fields authored in PMX/PMD material sections so rules
 * can match on names, texture identity, colors or texture dimensions.</p>
 *
 * @param modelId source model resource id
 * @param textureId primary texture resource id
 * @param materialIndex index of the material in the source model
 * @param localName authored local material name
 * @param englishName optional English material name
 * @param metadata raw author metadata string
 * @param diffuseRed diffuse red component
 * @param diffuseGreen diffuse green component
 * @param diffuseBlue diffuse blue component
 * @param diffuseAlpha diffuse alpha component
 * @param specularRed specular red component
 * @param specularGreen specular green component
 * @param specularBlue specular blue component
 * @param ambientRed ambient red component
 * @param ambientGreen ambient green component
 * @param ambientBlue ambient blue component
 * @param shininess specular exponent
 * @param noCull whether both faces render
 * @param receivesShadow whether the material receives shadows
 * @param textureWidth source texture width in pixels
 * @param textureHeight source texture height in pixels
 */
public record PbrMaterialContext(
        ResourceLocation modelId,
        ResourceLocation textureId,
        int materialIndex,
        String localName,
        String englishName,
        String metadata,
        float diffuseRed,
        float diffuseGreen,
        float diffuseBlue,
        float diffuseAlpha,
        float specularRed,
        float specularGreen,
        float specularBlue,
        float ambientRed,
        float ambientGreen,
        float ambientBlue,
        float shininess,
        boolean noCull,
        boolean receivesShadow,
        int textureWidth,
        int textureHeight
) {}
