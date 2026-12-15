package cn.kycraft.lattice.rendering.models.mc.java_and_bedrock.loader;

import com.google.gson.JsonObject;
import com.google.gson.reflect.TypeToken;
import cn.kycraft.lattice.utils.json.GsonBindings;
import cn.kycraft.lattice.rendering.models.mc.Constants;
import cn.kycraft.lattice.rendering.models.mc.backend.RenderState;
import cn.kycraft.lattice.rendering.models.mc.java_and_bedrock.IdentifierHelper;
import cn.kycraft.lattice.rendering.models.mc.java_and_bedrock.data.MCTextureData;
import cn.kycraft.lattice.rendering.models.mc.source.texture.LatticeTextureManager;
import cn.kycraft.lattice.rendering.models.uml.loaders.sources.SourceManager;
import cn.kycraft.lattice.rendering.models.uml.loaders.structural.Context;
import cn.kycraft.lattice.rendering.models.uml.loaders.structural.Layer;
import cn.kycraft.lattice.rendering.models.uml.loaders.structural.Loader;
import cn.kycraft.lattice.structure.Pair;
import net.minecraft.client.resources.model.Material;
import net.minecraft.resources.ResourceLocation;

import java.nio.file.Path;
import java.util.HashMap;
import java.util.Objects;

public class TextureLayer extends Layer<JsonObject> {

    @Override
    public void process(JsonObject input, Context context) {
        Loader loader = context.getLoader();
        HashMap<String, Pair<Material, MCTextureData>> textures = new HashMap<>();
        java.util.Map<String, String> references = GsonBindings.GSON.fromJson(input,
                new TypeToken<java.util.Map<String, String>>() {}.getType());
        for (var entry : references.entrySet()) {
            String key = entry.getKey(), val = entry.getValue();
            Object identifier;
            ResourceLocation rl;
            Pair<ResourceLocation, Path> resolved = IdentifierHelper.getRLAndPath(val);
            Objects.requireNonNull(resolved);
            rl = resolved.getFirst();
            identifier = resolved.getSecond() == null ? rl : resolved.getSecond();
            Material material = new Material(RenderState.KSG_LAYER_0, rl);
            loader.loadType("texture", "mc_layer_0", identifier);
            LatticeTextureManager textureManager = (LatticeTextureManager)
                    ((HashMap<String, SourceManager>) loader.getSidedSources().get(Constants.TEXTURE_TYPE))
                    .get("mc_layer_0");
            textureManager.load(identifier);
            MCTextureData mcTextureData = new MCTextureData(
                    identifier,
                    textureManager
            );
            textures.put(key, Pair.of(material, mcTextureData));
        }
        context.setData("textures", textures);
    }
}
