package cn.kycraft.lattice.registration.data_driven.pipeline;

import java.util.Objects;

/** RFC 6901 helpers for definition-relative JSON pointers. */
public final class JsonPointers {
    private JsonPointers() {
    }

    /**
     * Appends a definition-relative location without validating the base or decoding tokens.
     * A suffix beginning with {@code /} is appended as-is, not interpreted as an absolute replacement.
     * For other nonempty input, the entire string is escaped as one property name.
     *
     * @param base existing pointer, or an empty string for the document root
     * @param relative escaped suffix, single raw property name, or null or empty to leave the base unchanged
     * @return the combined pointer
     * @throws NullPointerException if the base is null
     */
    public static String append(String base, String relative) {
        Objects.requireNonNull(base, "base");
        if (relative == null || relative.isEmpty()) {
            return base;
        }
        return relative.startsWith("/") ? base + relative : base + "/" + escape(relative);
    }

    /**
     * Encodes a single reference token by replacing {@code ~} with {@code ~0}
     * and {@code /} with {@code ~1}, in that order.
     *
     * @param token raw property name or array index string
     * @return the escaped token, without a leading slash
     * @throws NullPointerException if the token is null
     */
    public static String escape(String token) {
        Objects.requireNonNull(token, "token");
        return token.replace("~", "~0").replace("/", "~1");
    }
}
