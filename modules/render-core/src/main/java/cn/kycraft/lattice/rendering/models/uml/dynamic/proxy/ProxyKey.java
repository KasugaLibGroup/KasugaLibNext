package cn.kycraft.lattice.rendering.models.uml.dynamic.proxy;

import java.util.Objects;

/**
 * Typed registration key. The generic parameter prevents a caller from accidentally attaching a
 * definition to the wrong element family while the domain/kind/path remain serializable
 * diagnostics.
 * @param <T> host element type
 * @param domain nonblank registration domain, retained verbatim
 * @param kind host family; part of the key identity
 * @param path nonblank definition path, retained verbatim
 */
public record ProxyKey<T>(String domain, ProxyKind kind, String path) {

    /**
     * Creates a key without normalizing its domain or path.
     * @throws IllegalArgumentException if the domain or path is blank
     * @throws NullPointerException if any component is null
     */
    public ProxyKey {
        domain = requirePart(domain, "domain");
        kind = Objects.requireNonNull(kind, "kind");
        path = requirePart(path, "path");
    }

    /**
     * Creates a key in the block entity family.
     * @param <T> host element type
     * @param domain nonblank registration domain
     * @param path nonblank definition path
     * @return typed registration key
     */
    public static <T> ProxyKey<T> blockEntity(String domain, String path) {
        return new ProxyKey<>(domain, ProxyKind.BLOCK_ENTITY, path);
    }

    /**
     * Creates a key in the entity family.
     * @param <T> host element type
     * @param domain nonblank registration domain
     * @param path nonblank definition path
     * @return typed registration key
     */
    public static <T> ProxyKey<T> entity(String domain, String path) {
        return new ProxyKey<>(domain, ProxyKind.ENTITY, path);
    }

    /**
     * Creates a key in the item family.
     * @param <T> host element type
     * @param domain nonblank registration domain
     * @param path nonblank definition path
     * @return typed registration key
     */
    public static <T> ProxyKey<T> item(String domain, String path) {
        return new ProxyKey<>(domain, ProxyKind.ITEM, path);
    }

    /**
     * Creates a key in the external host family.
     * @param <T> host element type
     * @param domain nonblank registration domain
     * @param path nonblank definition path
     * @return typed registration key
     */
    public static <T> ProxyKey<T> external(String domain, String path) {
        return new ProxyKey<>(domain, ProxyKind.EXTERNAL, path);
    }

    /**
     * Formats the key as {@code domain:kind/path} with a lowercased kind.
     * @return formatted key for diagnostics
     */
    public String id() {
        return domain + ":" + kind.name().toLowerCase() + "/" + path;
    }

    private static String requirePart(String value, String name) {
        Objects.requireNonNull(value, name);
        if (value.isBlank()) {
            throw new IllegalArgumentException(name + " must not be blank");
        }
        return value;
    }
}
