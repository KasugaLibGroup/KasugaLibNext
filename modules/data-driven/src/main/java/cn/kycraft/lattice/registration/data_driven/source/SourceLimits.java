package cn.kycraft.lattice.registration.data_driven.source;

/**
 * Byte and entry limits for a directory or archive source.
 *
 * @param maxJsonFileBytes maximum size of one JSON file, in bytes
 * @param maxFileBytes maximum size of one non-JSON file, in bytes
 * @param maxTotalBytes maximum total size of files, in bytes (uncompressed for ZIP)
 * @param maxFiles maximum file count; ZIP also applies this bound to central-directory entries
 */
public record SourceLimits(
        long maxJsonFileBytes,
        long maxFileBytes,
        long maxTotalBytes,
        int maxFiles
) {
    /**
     * Default bounds: 8 MiB per JSON file, 256 MiB per other file,
     * 1 GiB total, and 50,000 files or ZIP entries.
     */
    public static final SourceLimits DEFAULT = new SourceLimits(
            8L * 1024 * 1024,
            256L * 1024 * 1024,
            1024L * 1024 * 1024,
            50_000
    );

    /**
     * Validates positive, nondecreasing byte limits.
     *
     * @param maxJsonFileBytes JSON file limit in bytes
     * @param maxFileBytes non-JSON file limit in bytes
     * @param maxTotalBytes total file limit in bytes
     * @param maxFiles file count limit
     * @throws IllegalArgumentException if a limit is nonpositive, the JSON limit
     *                                  exceeds the file limit, or the file limit exceeds the total
     */
    public SourceLimits {
        if (maxJsonFileBytes <= 0 || maxFileBytes <= 0 || maxTotalBytes <= 0 || maxFiles <= 0) {
            throw new IllegalArgumentException("source limits must all be positive");
        }
        if (maxJsonFileBytes > maxFileBytes) {
            throw new IllegalArgumentException("maxJsonFileBytes must not exceed maxFileBytes");
        }
        if (maxFileBytes > maxTotalBytes) {
            throw new IllegalArgumentException("maxFileBytes must not exceed maxTotalBytes");
        }
    }

    /**
     * Selects the JSON limit by a case-insensitive {@code .json} suffix; it does
     * not inspect file contents.
     *
     * @param path logical file path
     * @return maximum allowed bytes for that path
     */
    public long limitFor(LogicalPath path) {
        return path.value().toLowerCase(java.util.Locale.ROOT).endsWith(".json")
                ? maxJsonFileBytes
                : maxFileBytes;
    }
}
