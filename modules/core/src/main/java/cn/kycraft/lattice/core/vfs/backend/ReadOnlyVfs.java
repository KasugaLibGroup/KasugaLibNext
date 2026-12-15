package cn.kycraft.lattice.core.vfs.backend;

import cn.kycraft.lattice.core.vfs.VfsChangeEvent;
import cn.kycraft.lattice.core.vfs.VfsNodeStat;
import cn.kycraft.lattice.core.vfs.VfsPath;
import cn.kycraft.lattice.core.vfs.VfsReadOnlyException;
import cn.kycraft.lattice.core.vfs.VfsSubscription;
import cn.kycraft.lattice.core.vfs.VfsWatchListener;
import cn.kycraft.lattice.core.vfs.VfsWriteTransaction;
import cn.kycraft.lattice.core.vfs.VirtualFileSystem;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/** A non-owning read-only view which observes live updates to the underlying VFS. */
public final class ReadOnlyVfs implements VirtualFileSystem {
    private final VirtualFileSystem source;

    public ReadOnlyVfs(VirtualFileSystem source) { this.source = Objects.requireNonNull(source); }

    @Override public String sourceId() { return source.sourceId(); }
    @Override public boolean isReadOnly() { return true; }
    @Override public boolean exists(VfsPath path) { return source.exists(path); }
    @Override public VfsNodeStat stat(VfsPath path) throws IOException { return source.stat(path); }
    @Override public VfsNodeStat statWithHash(VfsPath path) throws IOException { return source.statWithHash(path); }
    @Override public InputStream openRead(VfsPath path) throws IOException { return source.openRead(path); }
    @Override public List<String> list(VfsPath dir) throws IOException { return source.list(dir); }
    @Override public List<VfsPath> walk(VfsPath prefix) throws IOException { return source.walk(prefix); }
    @Override public void writeBytes(VfsPath path, byte[] content) throws IOException { throw readOnly(); }
    @Override public OutputStream openWrite(VfsPath path) throws IOException { throw readOnly(); }
    @Override public void mkdirs(VfsPath dir) throws IOException { throw readOnly(); }
    @Override public boolean delete(VfsPath path) throws IOException { throw readOnly(); }
    @Override public void move(VfsPath from, VfsPath to) throws IOException { throw readOnly(); }
    @Override public VfsWriteTransaction beginTransaction() throws IOException { throw readOnly(); }
    @Override public VfsSubscription watch(VfsPath prefix, VfsWatchListener listener) { return source.watch(prefix, listener); }
    @Override public Optional<VfsChangeEvent> pollExternalChanges() throws IOException { return source.pollExternalChanges(); }
    @Override public void close() { /* The source remains owned by the workspace. */ }

    private VfsReadOnlyException readOnly() { return new VfsReadOnlyException("Read-only VFS: " + sourceId()); }
}
