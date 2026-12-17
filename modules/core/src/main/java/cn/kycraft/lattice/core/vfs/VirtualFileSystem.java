package cn.kycraft.lattice.core.vfs;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Optional;

/**
 * Cross-platform writable Virtual File System abstraction supporting local directories,
 * in-memory mounts, read-only archives, composite overlays, atomic transactions, and
 * dual-origin update hooks.
 */
public interface VirtualFileSystem extends AutoCloseable {
    /** Returns the stable identifier of the underlying source. */
    String sourceId();

    /** Returns whether mutations are rejected by this file system. */
    boolean isReadOnly();

    /** Returns whether {@code path} exists in this file system. */
    boolean exists(VfsPath path);

    default boolean isRegularFile(VfsPath path) {
        try {
            return stat(path).isFile();
        } catch (IOException e) {
            return false;
        }
    }

    default boolean isDirectory(VfsPath path) {
        try {
            return stat(path).isDirectory();
        } catch (IOException e) {
            return false;
        }
    }

    VfsNodeStat stat(VfsPath path) throws IOException;

    /** Explicit content fingerprint; ordinary stat may omit its optional SHA-256. */
    default VfsNodeStat statWithHash(VfsPath path) throws IOException {
        VfsNodeStat stat = stat(path);
        if (!stat.isFile() || stat.sha256().isPresent()) return stat;
        try (InputStream input = openRead(path)) {
            java.security.MessageDigest digest = java.security.MessageDigest.getInstance("SHA-256");
            byte[] buffer = new byte[64 * 1024];
            for (int count; (count = input.read(buffer)) != -1;) if (count > 0) digest.update(buffer, 0, count);
            return VfsNodeStat.file(path, stat.size(), stat.lastModifiedMillis(),
                    Optional.of(java.util.HexFormat.of().formatHex(digest.digest())));
        } catch (java.security.NoSuchAlgorithmException impossible) { throw new IllegalStateException(impossible); }
    }

    InputStream openRead(VfsPath path) throws IOException;

    /** Reads the complete file into memory. */
    default byte[] readBytes(VfsPath path) throws IOException {
        try (InputStream in = openRead(path)) {
            return in.readAllBytes();
        }
    }

    /** Reads a UTF-8 text file. */
    default String readString(VfsPath path) throws IOException {
        return new String(readBytes(path), StandardCharsets.UTF_8);
    }

    /** Lists immediate child names of a directory. */
    List<String> list(VfsPath dir) throws IOException;

    /** Walks every descendant under {@code prefix}. */
    List<VfsPath> walk(VfsPath prefix) throws IOException;

    /** Writes a complete byte array, replacing any previous content. */
    void writeBytes(VfsPath path, byte[] content) throws IOException;

    default void writeString(VfsPath path, String content) throws IOException {
        writeBytes(path, content.getBytes(StandardCharsets.UTF_8));
    }

    OutputStream openWrite(VfsPath path) throws IOException;

    /** Creates a directory and any missing parents. */
    void mkdirs(VfsPath dir) throws IOException;

    /** Deletes a file or directory, returning whether anything was removed. */
    boolean delete(VfsPath path) throws IOException;

    /** Moves a file or directory to {@code to}. */
    void move(VfsPath from, VfsPath to) throws IOException;

    /** Starts a transactional write batch that can be committed or rolled back atomically. */
    VfsWriteTransaction beginTransaction() throws IOException;

    /** Watches changes under {@code prefix}. */
    VfsSubscription watch(VfsPath prefix, VfsWatchListener listener);

    default VfsSubscription watchAll(VfsWatchListener listener) {
        return watch(VfsPath.ROOT, listener);
    }

    /** Polls for changes made outside this file system, if the backend supports it. */
    Optional<VfsChangeEvent> pollExternalChanges() throws IOException;

    @Override
    void close() throws IOException;
}
