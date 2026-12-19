package cn.kycraft.lattice.registration.data_driven.source;

import java.io.IOException;
import java.io.InputStream;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * A stable, read-only logical view of one content source.
 *
 * <p>The file list is fixed when the source is opened. Callers own every returned stream and must
 * close it before closing the source. Adapters may read file bytes on demand; the fixed listing
 * does not guarantee that backing files cannot change. Use an open source for file operations.
 */
public interface ContentSource extends AutoCloseable {
    /**
     * Returns the identity and provenance of this source.
     *
     * @return source metadata
     */
    SourceDescriptor descriptor();

    /**
     * Opens a file from the source's fixed file list.
     *
     * @param path logical file path
     * @return a caller-owned stream, or empty when the path is not listed
     * @throws IOException if opening a listed file fails
     */
    Optional<InputStream> open(LogicalPath path) throws IOException;

    /**
     * Checks membership in the source's captured file list without opening a stream.
     *
     * @param path logical file path
     * @return whether the file is listed
     */
    boolean exists(LogicalPath path);

    /**
     * Lists the logical files captured at open time.
     *
     * @return the immutable file list sorted by logical path
     */
    List<LocatedFile> files();

    /**
     * Finds JSON index manifests directly below
     * {@code data/<declared-namespace>/lattice/data_driven/}; nested files are excluded
     * and the suffix match is case-insensitive. Snapshot adapters may override selection.
     *
     * @return the immutable manifest list sorted by logical path
     */
    default List<LocatedFile> indexes() {
        return files().stream()
                .filter(file -> isIndex(file))
                .sorted(Comparator.comparing(file -> file.path().value()))
                .toList();
    }

    /**
     * Opens a listed file, treating absence as an error.
     *
     * @param path logical file path
     * @return a stream that the caller must close before closing the source
     * @throws IOException if opening fails
     * @throws SourceAccessException if the path is absent, with reason
     *                               {@link SourceAccessException.Reason#NOT_FOUND}
     */
    default InputStream requireOpen(LogicalPath path) throws IOException {
        return open(path).orElseThrow(() -> new SourceAccessException(
                SourceAccessException.Reason.NOT_FOUND,
                descriptor(),
                path,
                "logical file does not exist: " + path
        ));
    }

    /**
     * Releases resources owned by this source; the default implementation owns none.
     *
     * @throws IOException if a backing resource cannot be closed
     */
    @Override
    default void close() throws IOException {
    }

    private boolean isIndex(LocatedFile file) {
        List<String> segments = file.path().segments();
        return segments.size() == 5
                && segments.get(0).equals("data")
                && descriptor().namespaces().contains(segments.get(1))
                && segments.get(2).equals("lattice")
                && segments.get(3).equals("data_driven")
                && segments.get(4).toLowerCase(Locale.ROOT).endsWith(".json");
    }
}
