package cn.kycraft.lattice.rendering.models.mc.source.model.json;

import com.google.gson.JsonObject;
import cn.kycraft.lattice.rendering.models.mc.Constants;
import cn.kycraft.lattice.rendering.models.uml.loaders.sources.SourceManager;
import cn.kycraft.lattice.rendering.models.uml.loaders.sources.SourceType;

public class JsonModelSourceManager extends SourceManager<JsonObject> {

    public JsonModelSourceManager(String name) {
        super(Constants.MODEL_TYPE, name);
    }
}
