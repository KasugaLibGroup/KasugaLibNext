package cn.kycraft.lattice.core.resource.identity;

import java.util.Objects;

/** Validation before the deliberately permissive legacy VfsPath adapter. */
public final class ResourcePaths {
    private ResourcePaths() {}

    /**
     * Validates a relative, slash-separated path without rewriting or percent-decoding it.
     * Empty components, dot components, forbidden characters and malformed UTF-16 are rejected.
     *
     * @param value unencoded path to validate
     * @param allowRoot whether an empty path may represent the root
     * @return the input unchanged
     * @throws NullPointerException if the path is null
     * @throws IllegalArgumentException if the path is invalid for the requested mode
     */
    public static String path(String value, boolean allowRoot) {
        Objects.requireNonNull(value, "path");
        if (value.isEmpty() && allowRoot) return value;
        if (value.isEmpty() || value.startsWith("/") || value.endsWith("/"))
            throw new IllegalArgumentException("UNSAFE_PATH: expected a relative path: " + value);
        for (String part : value.split("/", -1)) {
            if (part.isEmpty() || part.equals(".") || part.equals(".."))
                throw new IllegalArgumentException("UNSAFE_PATH: empty or dot segment");
            for (int i = 0; i < part.length(); i++) {
                char c = part.charAt(i);
                if (c < 32 || c == 127 || c == '\\' || c == ':' || c == '?' || c == '#')
                    throw new IllegalArgumentException("UNSAFE_PATH: forbidden character");
                if (Character.isSurrogate(c)) {
                    if (!Character.isHighSurrogate(c) || i + 1 == part.length()
                            || !Character.isLowSurrogate(part.charAt(++i)))
                        throw new IllegalArgumentException("UNSAFE_PATH: malformed Unicode");
                }
            }
        }
        return value;
    }

    /**
     * Validates a source, root or owner identifier.
     *
     * @param value identifier with 1–128 ASCII letters, digits, underscores, hyphens or periods; it
     * may not start with a period
     * @return the input unchanged
     * @throws IllegalArgumentException if the identifier is null or invalid
     */
    public static String id(String value) {
        if (value == null || !value.matches("[A-Za-z0-9_-][A-Za-z0-9._-]{0,127}")
                || value.equals(".") || value.equals(".."))
            throw new IllegalArgumentException("Invalid source/root/owner ID: " + value);
        return value;
    }

    /**
     * Tests containment on a slash boundary without validating or normalizing the arguments.
     *
     * @param prefix validated relative path, or the empty root path
     * @param path validated relative path to test
     * @return whether the paths are equal, the prefix is the root, or the path is below the prefix
     */
    public static boolean contains(String prefix, String path) {
        return prefix.isEmpty() || path.equals(prefix) || path.startsWith(prefix + "/");
    }

    /**
     * Joins already validated relative paths without revalidating them.
     *
     * @param prefix parent path, which may be empty
     * @param relative path to append, which may be empty
     * @return the paths joined by one slash, or the nonempty argument if the other is empty
     */
    public static String join(String prefix, String relative) {
        return prefix.isEmpty() ? relative : relative.isEmpty() ? prefix : prefix + "/" + relative;
    }
}
