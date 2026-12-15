package cn.kycraft.lattice.resource.category;

import cn.kycraft.lattice.resource.model.SourceResource;
import cn.kycraft.lattice.resource.transformer.Transformer;

import java.nio.file.Path;
import java.util.TreeSet;

public interface ResourceCategory {

    String getFolderName();

    Path getResourceTargetPath(SourceResource source);

    TreeSet<Transformer> getTransformers();
}
