package cn.kycraft.lattice.rendering.models.uml.dynamic.proxy;

import java.util.Objects;

/**
 * Immutable registration entry. Per-element state belongs to its session, not this definition.
 * @param <T> host element type
 * @param <I> observed input type
 * @param <O> committed output type
 * @param <C> host command type
 * @param <F> visual frame input type
 * @param key typed key used for exact registration lookup
 * @param template factory called for each new attachment
 */
public record ProxyDefinition<T, I, O, C, F>(
        ProxyKey<T> key,
        ProxyTemplate<T, I, O, C, F> template
) {

    /**
     * Creates a registerable definition without attaching any host.
     * @throws NullPointerException if the key or template is null
     */
    public ProxyDefinition {
        key = Objects.requireNonNull(key, "key");
        template = Objects.requireNonNull(template, "template");
    }
}
