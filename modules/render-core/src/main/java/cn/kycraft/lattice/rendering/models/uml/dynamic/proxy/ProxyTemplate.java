package cn.kycraft.lattice.rendering.models.uml.dynamic.proxy;

/**
 * Stateless content-side factory called during attachment, before the session is published.
 * @param <T> host element type
 * @param <I> observed input type
 * @param <O> committed output type
 * @param <C> host command type
 * @param <F> visual frame input type
 */
@FunctionalInterface
public interface ProxyTemplate<T, I, O, C, F> {

    /**
     * Creates the logical ports and visual subtree for one attachment.
     * @param element host to bind
     * @return non-null composition for that attachment
     */
    ProxyComposition<T, I, O, C, F> create(T element);
}
