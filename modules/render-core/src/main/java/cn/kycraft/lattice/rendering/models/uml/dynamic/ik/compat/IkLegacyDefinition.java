package cn.kycraft.lattice.rendering.models.uml.dynamic.ik.compat;

import java.util.List;

/** Direct old-model IK facts supplied by a reader or embedder, without any legacy container type. */
public record IkLegacyDefinition(List<IkLegacyChain> chains, List<IkLegacyDiamond> diamonds) {
    public IkLegacyDefinition {
        chains = List.copyOf(chains);
        diamonds = List.copyOf(diamonds);
    }
    public IkLegacyDefinition(List<IkLegacyChain> chains) {
        this(chains, List.of());
    }
}
