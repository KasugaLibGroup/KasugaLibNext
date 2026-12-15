package cn.kycraft.lattice.rendering.models.mc.source.model.zip;

import cn.kycraft.lattice.rendering.models.mc.Constants;
import cn.kycraft.lattice.rendering.models.mc.typo.pmx_entry.ZipHelper;
import cn.kycraft.lattice.rendering.models.uml.loaders.sources.SourceManager;
import cn.kycraft.lattice.rendering.models.uml.loaders.sources.SourceType;

public class ZipModelSourceManager extends SourceManager<ZipHelper> {

    public ZipModelSourceManager(String name) {
        super(Constants.MODEL_TYPE, name);
    }
}
