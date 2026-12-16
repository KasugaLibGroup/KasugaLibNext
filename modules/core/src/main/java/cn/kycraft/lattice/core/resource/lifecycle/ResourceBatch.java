package cn.kycraft.lattice.core.resource.lifecycle;

import cn.kycraft.lattice.core.resource.routing.ResourceRouting;
import cn.kycraft.lattice.core.resource.view.ResourceCatalog;
import java.util.List;

public record ResourceBatch(ResourceCatalog catalog, List<ResourceRouting.Route> routes) {
    public ResourceBatch { routes = List.copyOf(routes); }
}
