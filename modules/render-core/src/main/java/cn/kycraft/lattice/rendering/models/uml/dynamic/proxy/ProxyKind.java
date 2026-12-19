package cn.kycraft.lattice.rendering.models.uml.dynamic.proxy;

/** Explicit host families accepted by the element-agnostic proxy runtime. */
public enum ProxyKind {
    /**
     * A block entity host.
     */
    BLOCK_ENTITY,
    /**
     * An entity host.
     */
    ENTITY,
    /**
     * An item host.
     */
    ITEM,
    /**
     * A host supplied by an external adapter.
     */
    EXTERNAL
}
