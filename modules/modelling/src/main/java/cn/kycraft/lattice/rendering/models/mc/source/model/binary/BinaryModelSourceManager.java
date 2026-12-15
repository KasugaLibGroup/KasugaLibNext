package cn.kycraft.lattice.rendering.models.mc.source.model.binary;

import cn.kycraft.lattice.rendering.models.mc.Constants;
import cn.kycraft.lattice.rendering.models.uml.loaders.sources.SourceManager;

public final class BinaryModelSourceManager extends SourceManager<byte[]> {
    public BinaryModelSourceManager(String name) { super(Constants.MODEL_TYPE, name); }
}
