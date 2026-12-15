package cn.kycraft.lattice.rendering.models.mc.source.model.zip;

import cn.kycraft.lattice.rendering.models.mc.typo.pmx_entry.ZipHelper;
import cn.kycraft.lattice.rendering.models.uml.loaders.sources.Source;

import java.util.Optional;

public abstract class ZipModelSource<T> implements Source<T, ZipHelper> {

    private final String name;

    public ZipModelSource(String name) {
        this.name = name;
    }

    @Override
    public String name() {
        return name;
    }

    @Override
    public Class<ZipHelper> getOutputType() {
        return null;
    }
}
