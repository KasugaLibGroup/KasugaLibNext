package cn.kycraft.lattice.registration.data_driven.source;

import cn.kycraft.lattice.core.resource.identity.ResourceUri;

import java.util.Set;
import java.util.Objects;

/**
 * One immutable entry in a source's logical file view. The recorded size and
 * metadata do not constitute a copy of the file contents.
 *
 * @param source descriptor of the owning source
 * @param path path relative to that source's root
 * @param size recorded size in bytes
 * @param uri concrete resource URI, or {@code null} for entries without one
 * @param revision provider revision, or an empty string if unavailable
 * @param tags resource tags copied into an unmodifiable set
 */
public record LocatedFile(
        SourceDescriptor source,
        LogicalPath path,
        long size,
        ResourceUri uri,
        String revision,
        Set<String> tags
) {
    /**
     * Copies the tags and validates the size and optional URI.
     *
     * @throws NullPointerException if source, path, revision, tags, or a tag is null
     * @throws IllegalArgumentException if the size is negative or the URI's source
     *                                  or root ID differs from the source descriptor
     */
    public LocatedFile {
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(path, "path");
        Objects.requireNonNull(revision, "revision");
        tags = Set.copyOf(tags);
        if (size < 0) {
            throw new IllegalArgumentException("file size must not be negative");
        }
        if (uri != null && (!uri.sourceId().equals(source.sourceId())
                || !uri.rootId().equals(source.rootId()))) {
            throw new IllegalArgumentException("Located file URI does not match its source");
        }
    }

    /**
     * Creates an entry without a URI, revision, or tags.
     *
     * @param source descriptor of the owning source
     * @param path path relative to the root
     * @param size recorded size in bytes
     */
    public LocatedFile(
            SourceDescriptor source,
            LogicalPath path,
            long size
    ) {
        this(
                source,
                path,
                size,
                null,
                "",
                Set.of()
        );
    }
}
