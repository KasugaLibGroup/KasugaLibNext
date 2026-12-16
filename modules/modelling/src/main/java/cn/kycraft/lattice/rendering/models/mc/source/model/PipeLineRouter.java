package cn.kycraft.lattice.rendering.models.mc.source.model;

import cn.kycraft.lattice.rendering.models.uml.dynamic.ModelPipeLine;
import net.minecraft.resources.ResourceLocation;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;
import java.util.function.Supplier;

public interface PipeLineRouter {
    
    void registerRoute(Predicate<ResourceLocation> matcher, Supplier<ModelPipeLine<ResourceLocation, ResourceLocation>> pipelineSupplier);
    
    Map<ModelPipeLine<ResourceLocation, ResourceLocation>, List<ResourceLocation>> route(Collection<ResourceLocation> resources);
}