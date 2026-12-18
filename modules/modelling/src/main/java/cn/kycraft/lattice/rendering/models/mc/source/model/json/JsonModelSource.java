package cn.kycraft.lattice.rendering.models.mc.source.model.json;

import com.google.gson.JsonObject;
import cn.kycraft.lattice.rendering.models.uml.loaders.sources.Source;

public abstract class JsonModelSource<T> implements Source<T, JsonObject> {

    private final String name;

    public JsonModelSource(String name) {
        this.name = name;
    }

    @Override
    public String name() {
        return name;
    }

    @Override
    public Class<JsonObject> getOutputType() {
        return JsonObject.class;
    }
}
