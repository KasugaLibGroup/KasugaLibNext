package cn.kycraft.lattice.registration.data_driven.source;

import net.neoforged.neoforgespi.locating.IModFile;
import cn.kycraft.lattice.core.resource.source.ResourceSnapshot;
import cn.kycraft.lattice.core.resource.source.ResourceSourceDescriptor;

import java.io.IOException;
import java.nio.file.AccessDeniedException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.Locale;
import java.util.Collection;
import java.util.Objects;

/**
 * Factories for the built-in content source adapters.
 */
public final class ContentSourceFactory {
    private ContentSourceFactory() {
    }

    /**
     * Opens an unpacked directory using {@link SourceLimits#DEFAULT}.
     *
     * @param root unpacked directory root
     * @param descriptor source identity and diagnostic metadata
     * @return an open content view; the caller must close it
     * @throws IOException if the source cannot be read or validated
     */
    public static ContentSource directory(Path root, SourceDescriptor descriptor) throws IOException {
        return DirectoryContentSource.open(root, descriptor);
    }

    /**
     * Opens an unpacked directory with explicit limits.
     *
     * @param root unpacked directory root
     * @param descriptor source identity and diagnostic metadata
     * @param limits byte and entry bounds
     * @return an open content view; the caller must close it
     * @throws IOException if the source cannot be read or validated
     */
    public static ContentSource directory(Path root, SourceDescriptor descriptor, SourceLimits limits)
            throws IOException {
        return DirectoryContentSource.open(root, descriptor, limits);
    }

    /**
     * Opens a ZIP-compatible archive using {@link SourceLimits#DEFAULT}.
     *
     * @param archive ZIP-compatible archive file
     * @param descriptor source identity and diagnostic metadata
     * @return an open content view; the caller must close it
     * @throws IOException if the source cannot be read or validated
     */
    public static ContentSource zip(Path archive, SourceDescriptor descriptor) throws IOException {
        return ZipContentSource.open(archive, descriptor);
    }

    /**
     * Opens a ZIP-compatible archive with explicit limits.
     *
     * @param archive ZIP-compatible archive file
     * @param descriptor source identity and diagnostic metadata
     * @param limits byte and entry bounds
     * @return an open content view; the caller must close it
     * @throws IOException if the source cannot be read or validated
     */
    public static ContentSource zip(Path archive, SourceDescriptor descriptor, SourceLimits limits)
            throws IOException {
        return ZipContentSource.open(archive, descriptor, limits);
    }

    /**
     * Opens a NeoForge mod JAR root using {@link SourceLimits#DEFAULT}.
     *
     * @param modFile NeoForge mod file
     * @param descriptor source identity and diagnostic metadata
     * @return an open content view; the caller must close it
     * @throws IOException if the source cannot be read or validated
     */
    public static ContentSource modJar(IModFile modFile, SourceDescriptor descriptor) throws IOException {
        return ModJarContentSource.open(modFile, descriptor);
    }

    /**
     * Opens a NeoForge mod JAR root with explicit limits.
     *
     * @param modFile NeoForge mod file
     * @param descriptor source identity and diagnostic metadata
     * @param limits byte and entry bounds
     * @return an open content view; the caller must close it
     * @throws IOException if the source cannot be read or validated
     */
    public static ContentSource modJar(IModFile modFile, SourceDescriptor descriptor, SourceLimits limits)
            throws IOException {
        return ModJarContentSource.open(modFile, descriptor, limits);
    }

    /**
     * Creates a view that owns the snapshot on success and uses the default index search.
     *
     * @param snapshot captured snapshot; the caller retains it if this factory throws
     * @param resource identity and rank of the represented provider root
     * @param namespaces namespaces used for default index discovery
     * @param diagnosticLabel display label for diagnostics
     * @return an open content view that closes the snapshot
     */
    public static ContentSource snapshot(
            ResourceSnapshot snapshot,
            ResourceSourceDescriptor resource,
            Collection<String> namespaces,
            String diagnosticLabel
    ) {
        return SnapshotContentSource.open(snapshot, resource, namespaces, diagnosticLabel);
    }

    /**
     * Creates a view that owns the snapshot on success. Explicit index paths are
     * matched literally against its file list, not resolved from other providers.
     *
     * @param snapshot captured snapshot; the caller retains it if this factory throws
     * @param resource identity and rank of the represented provider root
     * @param namespaces namespaces used for default index discovery
     * @param diagnosticLabel display label for diagnostics
     * @param declaredIndexes exact paths to expose as indexes; {@code null} restores
     *                        the default search and an empty collection hides all indexes
     * @return an open content view that closes the snapshot
     */
    public static ContentSource snapshot(
            ResourceSnapshot snapshot,
            ResourceSourceDescriptor resource,
            Collection<String> namespaces,
            String diagnosticLabel,
            Collection<String> declaredIndexes
    ) {
        return SnapshotContentSource.open(
                snapshot,
                resource,
                namespaces,
                diagnosticLabel,
                declaredIndexes
        );
    }

    /**
     * Opens a directory or a ZIP/JAR archive using {@link SourceLimits#DEFAULT}.
     *
     * @param path source directory or archive
     * @param descriptor source identity and diagnostic metadata
     * @return an open content view; the caller must close it
     * @throws IOException if the source cannot be selected, opened, or validated
     */
    public static ContentSource open(Path path, SourceDescriptor descriptor) throws IOException {
        return open(path, descriptor, SourceLimits.DEFAULT);
    }

    /**
     * Selects a directory adapter or, for a regular file ending in {@code .zip}
     * or {@code .jar} (case-insensitively), the ZIP adapter. It does not select
     * the NeoForge mod-file adapter. A symbolic link at the supplied path is rejected.
     *
     * @param path source directory or archive
     * @param descriptor source identity and diagnostic metadata
     * @param limits byte and entry bounds
     * @return an open content view; the caller must close it
     * @throws IOException if the source cannot be selected, opened, or validated
     */
    public static ContentSource open(Path path, SourceDescriptor descriptor, SourceLimits limits)
            throws IOException {
        Objects.requireNonNull(path, "path");
        Objects.requireNonNull(descriptor, "descriptor");
        Objects.requireNonNull(limits, "limits");

        BasicFileAttributes attributes;
        try {
            attributes = Files.readAttributes(path, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
        } catch (NoSuchFileException exception) {
            throw new SourceAccessException(
                    SourceAccessException.Reason.NOT_FOUND,
                    descriptor,
                    null,
                    "content source does not exist: " + path,
                    exception
            );
        } catch (AccessDeniedException exception) {
            throw new SourceAccessException(
                    SourceAccessException.Reason.ACCESS_DENIED,
                    descriptor,
                    null,
                    "cannot access content source: " + path,
                    exception
            );
        } catch (IOException exception) {
            throw new SourceAccessException(
                    SourceAccessException.Reason.IO_ERROR,
                    descriptor.sourceId(),
                    null,
                    "cannot inspect content source: " + path,
                    exception
            );
        }
        if (attributes.isSymbolicLink()) {
            throw new SourceAccessException(
                    SourceAccessException.Reason.SYMLINK_REJECTED,
                    descriptor,
                    null,
                    "content source must not be a symbolic link: " + path
            );
        }
        if (attributes.isDirectory()) {
            return directory(path, descriptor, limits);
        }
        String name = path.getFileName() == null ? "" : path.getFileName().toString().toLowerCase(Locale.ROOT);
        if (attributes.isRegularFile() && (name.endsWith(".zip") || name.endsWith(".jar"))) {
            return zip(path, descriptor, limits);
        }
        throw new SourceAccessException(
                SourceAccessException.Reason.INVALID_ENTRY,
                descriptor,
                null,
                "content source must be a directory, ZIP, or JAR: " + path
        );
    }
}
