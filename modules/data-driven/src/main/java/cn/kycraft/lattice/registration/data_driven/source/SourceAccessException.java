package cn.kycraft.lattice.registration.data_driven.source;

import java.io.IOException;
import java.util.Optional;

/**
 * Typed I/O failure while inspecting, validating, or reading a content source.
 * Use the reason for programmatic classification; the message is for diagnostics.
 */
public final class SourceAccessException extends IOException {
    /**
     * Failure categories for content source operations.
     */
    public enum Reason {
        /** The physical source or required logical file was not found. */
        NOT_FOUND,
        /** The underlying source denied access. */
        ACCESS_DENIED,
        /** An entry is outside the designated source root. */
        OUT_OF_BOUNDS,
        /** A source or entry was rejected because it is a symbolic link. */
        SYMLINK_REJECTED,
        /** The archive describes the same logical entry more than once. */
        DUPLICATE_ENTRY,
        /** A source or entry has an unsupported type or invalid representation. */
        INVALID_ENTRY,
        /** The source exceeded a file size, total size, or entry count limit. */
        LIMIT_EXCEEDED,
        /** The archive structure or entry data could not be validated. */
        CORRUPT_ARCHIVE,
        /** The operation requires a source that has not been closed. */
        SOURCE_CLOSED,
        /** An I/O failure not represented by a more specific reason. */
        IO_ERROR
    }

    private final Reason reason;
    private final String sourceId;
    private final LogicalPath logicalPath;

    /**
     * Creates a failure whose message is prefixed with the descriptor's diagnostic label.
     *
     * @param reason failure category
     * @param source descriptor supplying the source ID and display label
     * @param logicalPath affected entry, or {@code null} for a source-level failure
     * @param message diagnostic detail
     */
    public SourceAccessException(
            Reason reason,
            SourceDescriptor source,
            LogicalPath logicalPath,
            String message
    ) {
        this(reason, source.sourceId(), logicalPath, message, null, source.diagnosticLabel());
    }

    /**
     * Creates a failure whose message is prefixed with the descriptor's diagnostic label.
     *
     * @param reason failure category
     * @param source descriptor supplying the source ID and display label
     * @param logicalPath affected entry, or {@code null} for a source-level failure
     * @param message diagnostic detail
     * @param cause underlying failure, or {@code null} if unavailable
     */
    public SourceAccessException(
            Reason reason,
            SourceDescriptor source,
            LogicalPath logicalPath,
            String message,
            Throwable cause
    ) {
        this(reason, source.sourceId(), logicalPath, message, cause, source.diagnosticLabel());
    }

    /**
     * Creates a failure whose message is prefixed with the source ID.
     *
     * @param reason failure category
     * @param sourceId reported source identity and display label
     * @param logicalPath affected entry, or {@code null} for a source-level failure
     * @param message diagnostic detail
     * @param cause underlying failure, or {@code null} if unavailable
     */
    public SourceAccessException(
            Reason reason,
            String sourceId,
            LogicalPath logicalPath,
            String message,
            Throwable cause
    ) {
        this(reason, sourceId, logicalPath, message, cause, sourceId);
    }

    /**
     * Creates a failure whose message is prefixed with the source ID.
     *
     * @param reason failure category
     * @param sourceId reported source identity and display label
     * @param logicalPath affected entry, or {@code null} for a source-level failure
     * @param message diagnostic detail
     */
    public SourceAccessException(
            Reason reason,
            String sourceId,
            LogicalPath logicalPath,
            String message
    ) {
        this(reason, sourceId, logicalPath, message, null, sourceId);
    }

    private SourceAccessException(
            Reason reason,
            String sourceId,
            LogicalPath logicalPath,
            String message,
            Throwable cause,
            String label
    ) {
        super("[" + label + "] " + message, cause);
        this.reason = reason;
        this.sourceId = sourceId;
        this.logicalPath = logicalPath;
    }

    /**
     * Returns the reported failure category.
     *
     * @return the reason supplied at construction
     */
    public Reason reason() {
        return reason;
    }

    /**
     * Returns the source identity, which can differ from its display label.
     *
     * @return the source ID supplied at construction
     */
    public String sourceId() {
        return sourceId;
    }

    /**
     * Returns the affected logical entry, when one was identified.
     *
     * @return the entry path, or empty when no path is available
     */
    public Optional<LogicalPath> logicalPath() {
        return Optional.ofNullable(logicalPath);
    }
}
