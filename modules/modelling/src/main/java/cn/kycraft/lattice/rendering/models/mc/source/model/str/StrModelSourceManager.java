package cn.kycraft.lattice.rendering.models.mc.source.model.str;

import cn.kycraft.lattice.rendering.models.mc.Constants;
import cn.kycraft.lattice.rendering.models.uml.loaders.sources.SourceManager;
import cn.kycraft.lattice.rendering.models.uml.loaders.sources.SourceType;

public class StrModelSourceManager extends SourceManager<String> {

    public StrModelSourceManager(String name) {
        super(Constants.MODEL_TYPE, name);
    }
}
