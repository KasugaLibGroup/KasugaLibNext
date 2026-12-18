package cn.kycraft.lattice.resource.model;

import cn.kycraft.lattice.resource.category.ResourceCategory;

import java.io.File;
import java.nio.file.Path;

public record SourceResource(ResourceCategory category, Path relativePath, File file, String namespace) {}
