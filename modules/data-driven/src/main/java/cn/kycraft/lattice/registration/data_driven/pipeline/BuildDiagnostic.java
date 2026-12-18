package cn.kycraft.lattice.registration.data_driven.pipeline;

import javax.annotation.Nullable;
import java.util.Objects;

/**
 * One structured diagnostic emitted by preparation, validation, apply, or finalization.
 *
 * @param severity warning or error classification
 * @param stage phase in which the diagnostic was produced
 * @param code machine-readable category
 * @param sourceId source identity, or {@code null} when not known or not applicable
 * @param ownerId source owner, or {@code null} when not known or not applicable
 * @param logicalPath path inside the source, or {@code null} without a file location
 * @param jsonPointer pointer within the document, or {@code null} without a JSON location
 * @param handler handler or type name, or {@code null} when not applicable
 * @param message nonblank human-readable detail
 * @param suggestion optional remediation, or {@code null}
 */
public record BuildDiagnostic(
        Severity severity,
        Stage stage,
        Code code,
        @Nullable String sourceId,
        @Nullable String ownerId,
        @Nullable String logicalPath,
        @Nullable String jsonPointer,
        @Nullable String handler,
        String message,
        @Nullable String suggestion
) {
    /**
     * Creates a diagnostic with optional provenance and remediation.
     *
     * @param severity warning or error classification
     * @param stage phase in which the diagnostic was produced
     * @param code machine-readable category
     * @param sourceId source identity, or {@code null} when not known or not applicable
     * @param ownerId source owner, or {@code null} when not known or not applicable
     * @param logicalPath path inside the source, or {@code null} without a file location
     * @param jsonPointer pointer within the document, or {@code null} without a JSON location
     * @param handler handler or type name, or {@code null} when not applicable
     * @param message nonblank human-readable detail
     * @param suggestion optional remediation, or {@code null}
     * @throws NullPointerException if severity, stage, code, or message is null
     * @throws IllegalArgumentException if the message is blank
     */
    public BuildDiagnostic {
        Objects.requireNonNull(severity, "severity");
        Objects.requireNonNull(stage, "stage");
        Objects.requireNonNull(code, "code");
        Objects.requireNonNull(message, "message");
        if (message.isBlank()) throw new IllegalArgumentException("message must not be blank");
    }

    /**
     * Classifies this diagnostic without consulting the session's build policy.
     * A blocking preparation diagnostic rejects a strict build before apply.
     *
     * @return whether severity is {@link Severity#ERROR}
     */
    public boolean blocking() {
        return severity == Severity.ERROR;
    }

    /** Severity independent of the build policy and when the diagnostic was produced. */
    public enum Severity {
        /** A nonblocking finding. */
        WARNING,
        /** A blocking diagnostic; see {@link BuildDiagnostic#blocking()}. */
        ERROR
    }

    /** Pipeline stage that produced the diagnostic. */
    public enum Stage {
        /** Source discovery, opening, or preparation. */
        SOURCE,
        /** Index discovery or manifest validation. */
        MANIFEST,
        /** Decoding a content file or definition. */
        PARSE,
        /** Choosing definitions from the parsed candidates. */
        SELECTION,
        /** Checking definitions, visibility, or preparation artifacts. */
        VALIDATION,
        /** Declaring or checking occupied final registry keys. */
        CLAIMS,
        /** Creating the registration target or applying selected definitions. */
        APPLY,
        /** Executing callbacks after definition application. */
        FINALIZE
    }

    /** Stable machine-readable category for a build diagnostic. */
    public enum Code {
        /** Source metadata or configuration is invalid. */
        INVALID_SOURCE,
        /** A declared owner dependency is not available. */
        UNKNOWN_DEPENDENCY,
        /** A manifest could not be accepted. */
        MANIFEST_INVALID,
        /** A manifest yields no usable content entries. */
        MANIFEST_EMPTY,
        /** A declared path is not accepted by the loader. */
        INVALID_PATH,
        /** A required file is absent from the source. */
        SOURCE_FILE_MISSING,
        /** A source or source file could not be read. */
        SOURCE_READ_FAILED,
        /** Content did not satisfy its expected structure. */
        CONTENT_INVALID,
        /** No matching handler was found for a declared type. */
        UNKNOWN_TYPE,
        /** A handler or decoder failed to parse content. */
        PARSE_FAILED,
        /** Resolving a definition identity failed. */
        IDENTITY_FAILED,
        /** A definition that needs an identity did not provide one. */
        MISSING_IDENTITY,
        /** A handler lacks the capabilities required by strict mode. */
        HANDLER_NOT_STRICT_READY,
        /** A supplied identity did not satisfy its domain rules. */
        INVALID_IDENTITY,
        /** A referenced object factory was not available. */
        UNKNOWN_FACTORY,
        /** A referenced registry group was not known. */
        UNKNOWN_REGISTRY_GROUP,
        /** A referenced definition was not found. */
        MISSING_REFERENCE,
        /** A referenced definition exists but is outside the owner's visibility. */
        REFERENCE_NOT_DECLARED,
        /** Multiple visible candidates match the same reference. */
        REFERENCE_AMBIGUOUS,
        /** Parent group relationships contain a cycle. */
        GROUP_CYCLE,
        /** Validation or artifact preparation failed. */
        VALIDATION_FAILED,
        /** A final registry key has conflicting claims or is already occupied. */
        CLAIM_CONFLICT,
        /** A handler failed to declare a registry claim. */
        CLAIM_FAILED,
        /** The target, application ordering, or definition apply failed. */
        APPLY_FAILED,
        /** A post-apply callback failed. */
        FINALIZER_FAILED
    }
}
