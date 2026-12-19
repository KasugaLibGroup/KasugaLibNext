package cn.kycraft.lattice.registration.data_driven.source;

import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * A path relative to a content source root.
 *
 * <p>The value is slash-separated and is deliberately kept literal. Invalid paths are rejected
 * instead of normalized. A logical spelling is not a filesystem canonical path.
 *
 * @param value literal case-sensitive path relative to the source root
 */
public record LogicalPath(String value) implements Comparable<LogicalPath> {
    private static final Pattern WINDOWS_DRIVE_PREFIX = Pattern.compile("^[A-Za-z]:.*$");

    /**
     * Checks that the spelling is nonblank and relative, with no drive prefix,
     * backslash, control character, empty segment, or dot traversal segment.
     *
     * @param value literal case-sensitive path relative to the source root
     * @throws NullPointerException if the path is null
     * @throws IllegalArgumentException if the path spelling is invalid
     */
    public LogicalPath {
        Objects.requireNonNull(value, "value");
        if (value.isBlank()) {
            throw new IllegalArgumentException("logical path must not be blank");
        }
        if (value.startsWith("/")) {
            throw new IllegalArgumentException("logical path must be relative: '" + value + "'");
        }
        if (value.indexOf('\\') >= 0) {
            throw new IllegalArgumentException("logical path must use '/' separators: '" + value + "'");
        }
        if (WINDOWS_DRIVE_PREFIX.matcher(value).matches()) {
            throw new IllegalArgumentException("logical path must not contain a drive prefix: '" + value + "'");
        }

        for (String segment : value.split("/", -1)) {
            if (segment.isEmpty()) {
                throw new IllegalArgumentException("logical path contains an empty segment: '" + value + "'");
            }
            if (segment.equals(".") || segment.equals("..")) {
                throw new IllegalArgumentException("logical path contains a traversal segment: '" + value + "'");
            }
            for (int index = 0; index < segment.length(); index++) {
                char character = segment.charAt(index);
                if (character == 0 || Character.isISOControl(character)) {
                    throw new IllegalArgumentException("logical path contains a control character: '" + value + "'");
                }
            }
        }
    }

    /**
     * Validates and wraps a literal source-relative path.
     *
     * @param value slash-separated relative spelling
     * @return the logical path
     * @throws NullPointerException if the path is null
     * @throws IllegalArgumentException if the path spelling is invalid
     */
    public static LogicalPath of(String value) {
        return new LogicalPath(value);
    }

    /**
     * Returns the literal path segments in order.
     *
     * @return an immutable list of path segments
     */
    public List<String> segments() {
        return List.copyOf(Arrays.asList(value.split("/", -1)));
    }

    /**
     * Resolves the path against an absolute, normalized root. The containment check is
     * lexical: it does not access the filesystem, follow symlinks, or prove that the file exists.
     *
     * @param root filesystem root supplied by the caller
     * @return absolute, normalized candidate path
     * @throws NullPointerException if the root is null
     * @throws IllegalArgumentException if the path cannot be represented below the root
     */
    public Path resolve(Path root) {
        Objects.requireNonNull(root, "root");
        Path normalizedRoot = root.toAbsolutePath().normalize();
        Path resolved = normalizedRoot;
        for (String segment : segments()) {
            resolved = resolved.resolve(segment);
        }
        resolved = resolved.normalize();
        if (!resolved.startsWith(normalizedRoot)) {
            throw new IllegalArgumentException("logical path escapes its source root: '" + value + "'");
        }
        return resolved;
    }

    /**
     * Compares the literal path strings, case-sensitively.
     *
     * @param other the path to compare with
     * @return a negative value, zero, or a positive value according to string order
     */
    @Override
    public int compareTo(LogicalPath other) {
        return value.compareTo(other.value);
    }

    /**
     * Returns the original spelling.
     *
     * @return the literal path string
     */
    @Override
    public String toString() {
        return value;
    }
}
