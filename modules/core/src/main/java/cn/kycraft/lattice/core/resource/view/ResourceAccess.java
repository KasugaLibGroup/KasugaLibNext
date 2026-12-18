package cn.kycraft.lattice.core.resource.view;

import cn.kycraft.lattice.core.resource.identity.*;
import cn.kycraft.lattice.core.resource.source.ResourceSnapshot;
import cn.kycraft.lattice.core.vfs.*;
import cn.kycraft.lattice.core.vfs.backend.InMemoryVfs;
import cn.kycraft.lattice.core.vfs.backend.ReadOnlyVfs;
import org.jetbrains.annotations.Nullable;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.atomic.*;

/** Revocable capability view. No global VFS, physical path, mount, manager or engine is exposed. */
public final class ResourceAccess implements AutoCloseable {
    private static final int MAX_WORKSPACE_ENTRIES = 50_000;
    private static final int MAX_WORKSPACE_EDITS = 256;

    public enum Operation { READ, QUERY, WRITE, CREATE, DELETE }
    public record Grant(String owner, String source, String root, String prefix, Set<Operation> operations) {
        public Grant {
            ResourcePaths.id(owner); ResourcePaths.id(source); ResourcePaths.id(root); ResourcePaths.path(prefix, true);
            operations = Set.copyOf(operations);
        }
        private boolean permits(ResourceDescriptor d, Operation operation) {
            return owner.equals(d.source().ownerId()) && source.equals(d.uri().sourceId()) && root.equals(d.uri().rootId())
                    && ResourcePaths.contains(prefix, d.uri().path()) && operations.contains(operation);
        }
        private boolean workspace(Workspace workspace, String path, Operation operation) {
            return owner.equals(workspace.owner) && source.equals(workspace.source) && root.equals(workspace.root)
                    && ResourcePaths.contains(prefix, path) && operations.contains(operation);
        }
    }
    /** Host-owned, bounded memory workspace; it cannot route writes to packs, worlds or other mounts. */
    public static final class Workspace implements AutoCloseable {
        private final String owner, source, root;
        private final long maxBytes;
        private final InMemoryVfs files;
        private final VirtualFileSystem readOnly;
        private Map<VfsPath, Long> sizes = Map.of();
        private long usedBytes;
        private boolean closed;
        public Workspace(String owner, String source, String root, long maxBytes) {
            this.owner = ResourcePaths.id(owner); this.source = ResourcePaths.id(source); this.root = ResourcePaths.id(root);
            if (maxBytes < 1) throw new IllegalArgumentException("Invalid workspace budget");
            this.maxBytes = maxBytes;
            files = new InMemoryVfs("workspace-" + source);
            readOnly = new ReadOnlyVfs(files);
        }
        /** Host access to this workspace's live data without write access or ownership. */
        public synchronized VirtualFileSystem readOnlyView() {
            if (closed) throw new IllegalStateException("Workspace closed");
            return readOnly;
        }
        @Override public synchronized void close() throws IOException { if (!closed) { closed = true; files.close(); } }
    }

    public sealed interface WorkspaceEdit {
        String path();

        record Write(String path, byte[] bytes) implements WorkspaceEdit {}
        record Mkdirs(String path) implements WorkspaceEdit {}
        record Delete(String path) implements WorkspaceEdit {}
        record Move(String path, String target) implements WorkspaceEdit {}
    }

    private final ResourceCatalog catalog;
    private final List<Grant> grants;
    private final Map<String, Workspace> workspaces;
    private final long maxReadBytes, maxTotalReadBytes;
    private final AtomicLong bytesRead = new AtomicLong();
    private final AtomicBoolean closed = new AtomicBoolean();
    private final Set<WorkspaceWatch> watches = new HashSet<>();
    public ResourceAccess(ResourceCatalog catalog, List<Grant> grants, Map<String, Workspace> workspaces,
                          long maxReadBytes, long maxTotalReadBytes) {
        this.catalog = catalog; this.grants = List.copyOf(grants); this.workspaces = Map.copyOf(workspaces);
        if (maxReadBytes < 1 || maxReadBytes >= Integer.MAX_VALUE || maxTotalReadBytes < maxReadBytes) throw new IllegalArgumentException("Invalid access budget");
        this.maxReadBytes = maxReadBytes; this.maxTotalReadBytes = maxTotalReadBytes;
    }
    private void live() { if (closed.get()) throw new IllegalStateException("STALE_REFERENCE: resource access revoked"); }
    private boolean permitted(ResourceDescriptor descriptor, Operation operation) {
        return !closed.get() && grants.stream().anyMatch(grant -> grant.permits(descriptor, operation));
    }
    public List<ResourceDescriptor> query(ResourceQuery query) {
        live(); return catalog.query(query, descriptor -> permitted(descriptor, Operation.QUERY));
    }
    public byte[] read(ResourceUri uri, int requestedLimit) throws IOException {
        live();
        checkReadLimit(requestedLimit);
        var file = catalog.concrete(uri).filter(f -> permitted(f.descriptor(), Operation.READ))
                .orElseThrow(() -> new SecurityException("PERMISSION_DENIED: resource unavailable"));
        reserveRead(file.descriptor().size(), requestedLimit);
        return read(file.open(), requestedLimit);
    }

    private void checkReadLimit(int requestedLimit) {
        if (requestedLimit < 1 || requestedLimit > maxReadBytes) throw new IllegalArgumentException("LIMIT_EXCEEDED: resource read");
    }

    private void reserveRead(long count, int requestedLimit) throws IOException {
        if (count > requestedLimit) throw new IOException("LIMIT_EXCEEDED: resource read");
        while (true) {
            long previous = bytesRead.get();
            if (count > maxTotalReadBytes - previous) throw new IOException("LIMIT_EXCEEDED: total resource reads");
            if (bytesRead.compareAndSet(previous, previous + count)) break;
        }
    }

    private byte[] read(InputStream input, int requestedLimit) throws IOException {
        try (input) {
            live(); byte[] bytes = input.readNBytes(requestedLimit + 1); live();
            if (bytes.length > requestedLimit) throw new IOException("LIMIT_EXCEEDED: resource read");
            return bytes;
        }
    }
    public String readText(ResourceUri uri, int limit) throws IOException { return new String(read(uri, limit), StandardCharsets.UTF_8); }
    public void writeText(String workspaceId, String path, String text) throws IOException {
        live();
        Workspace workspace = workspace(workspaceId);
        if (text.length() > workspace.maxBytes) throw new IOException("LIMIT_EXCEEDED: workspace bytes");
        editWorkspace(workspaceId, List.of(new WorkspaceEdit.Write(path, text.getBytes(StandardCharsets.UTF_8))));
    }

    public boolean delete(String workspaceId, String path) throws IOException {
        return !editWorkspace(workspaceId, List.of(new WorkspaceEdit.Delete(path))).changes().isEmpty();
    }

    public VfsNodeStat workspaceStat(String workspaceId, String path) throws IOException {
        Workspace workspace = workspace(workspaceId);
        VfsPath name = workspacePath(path, true);
        synchronized (workspace) {
            ready(workspace);
            check(workspace, path, Operation.QUERY);
            return workspace.files.stat(name);
        }
    }

    public List<String> listWorkspace(String workspaceId, String path) throws IOException {
        Workspace workspace = workspace(workspaceId);
        VfsPath name = workspacePath(path, true);
        synchronized (workspace) {
            ready(workspace);
            check(workspace, path, Operation.QUERY);
            return workspace.files.list(name);
        }
    }

    public byte[] readWorkspace(String workspaceId, String path, int limit) throws IOException {
        Workspace workspace = workspace(workspaceId);
        checkReadLimit(limit);
        VfsPath name = workspacePath(path, false);
        synchronized (workspace) {
            ready(workspace);
            check(workspace, path, Operation.READ);
            reserveRead(workspace.files.stat(name).size(), limit);
            return read(workspace.files.openRead(name), limit);
        }
    }

    public VfsChangeEvent editWorkspace(String workspaceId, List<? extends WorkspaceEdit> edits) throws IOException {
        if (edits.size() > MAX_WORKSPACE_EDITS) throw new IllegalArgumentException("LIMIT_EXCEEDED: workspace edits");
        Workspace workspace = workspace(workspaceId);
        VfsPreparedTransaction applied;
        synchronized (workspace) {
            ready(workspace);
            try (VfsWriteTransaction tx = workspace.files.beginTransaction()) {
                long stagedBytes = 0;
                for (WorkspaceEdit edit : edits) {
                    VfsPath path = workspacePath(edit.path(), false);
                    switch (edit) {
                        case WorkspaceEdit.Write write -> {
                            if (!allowed(workspace, edit.path(), Operation.CREATE)) check(workspace, edit.path(), Operation.WRITE);
                            stagedBytes += write.bytes().length;
                            if (stagedBytes > workspace.maxBytes) throw new IOException("LIMIT_EXCEEDED: staged workspace bytes");
                            tx.putBytes(path, write.bytes());
                        }
                        case WorkspaceEdit.Mkdirs mkdirs -> {
                            check(workspace, mkdirs.path(), Operation.CREATE);
                            tx.mkdirs(path);
                        }
                        case WorkspaceEdit.Delete delete -> {
                            check(workspace, delete.path(), Operation.DELETE);
                            tx.delete(path);
                        }
                        case WorkspaceEdit.Move move -> {
                            VfsPath target = workspacePath(move.target(), false);
                            check(workspace, move.path(), Operation.DELETE);
                            check(workspace, move.target(), Operation.CREATE);
                            tx.move(path, target);
                        }
                    }
                }
                try (VfsPreparedTransaction prepared = tx.prepare()) {
                    prepared.apply();
                    validateWorkspaceChanges(workspace, prepared.previewChanges());
                    prepared.release();
                    applied = prepared;
                }
            }
        }
        return applied.publish();
    }

    private void validateWorkspaceChanges(Workspace workspace, List<VfsChangeEvent.EntryChange> changes) throws IOException {
        Map<VfsPath, Long> sizes = new HashMap<>(workspace.sizes);
        long usedBytes = workspace.usedBytes;
        for (VfsChangeEvent.EntryChange change : changes) {
            String path = change.path().asString();
            if (change.kind() == VfsChangeEvent.ChangeKind.MOVED) {
                VfsPath from = Objects.requireNonNull(change.previousPath());
                check(workspace, from.asString(), Operation.DELETE);
                usedBytes -= sizes.remove(from);
            }
            usedBytes -= sizes.getOrDefault(change.path(), 0L);
            if (change.kind() == VfsChangeEvent.ChangeKind.DELETED) {
                check(workspace, path, Operation.DELETE);
                sizes.remove(change.path());
                continue;
            }
            VfsNodeStat stat = Objects.requireNonNull(change.stat());
            if (change.kind() == VfsChangeEvent.ChangeKind.MODIFIED) {
                check(workspace, path, Operation.WRITE);
            } else if (!stat.isDirectory() || change.kind() != VfsChangeEvent.ChangeKind.CREATED || !createAncestor(workspace, path)) {
                check(workspace, path, Operation.CREATE);
            }
            sizes.put(change.path(), stat.size());
            usedBytes += stat.size();
        }
        if (usedBytes > workspace.maxBytes || sizes.size() > MAX_WORKSPACE_ENTRIES) {
            throw new IOException("LIMIT_EXCEEDED: workspace bytes/entries");
        }
        live();
        workspace.sizes = sizes;
        workspace.usedBytes = usedBytes;
    }

    private boolean createAncestor(Workspace workspace, String path) {
        for (Grant grant : grants) {
            if (ResourcePaths.contains(path, grant.prefix()) && grant.workspace(workspace, grant.prefix(), Operation.CREATE)) return true;
        }
        return false;
    }

    public VfsSubscription watchWorkspace(String workspaceId, String path, VfsWatchListener listener) {
        Workspace workspace = workspace(workspaceId);
        VfsPath prefix = workspacePath(path, true);
        Objects.requireNonNull(listener);
        synchronized (workspace) {
            ready(workspace);
            check(workspace, path, Operation.QUERY);
            synchronized (watches) {
                live();
                VfsSubscription subscription = workspace.files.watch(prefix, event -> {
                    if (closed.get()) return;
                    List<VfsChangeEvent.EntryChange> visible = new ArrayList<>();
                    for (VfsChangeEvent.EntryChange change : event.changes()) {
                        VfsChangeEvent.EntryChange entry = visibleChange(workspace, prefix, change);
                        if (entry != null) visible.add(entry);
                    }
                    if (!visible.isEmpty() && !closed.get()) {
                        listener.onChange(new VfsChangeEvent(event.sourceId(), event.origin(), event.generation(), event.timestampMillis(), visible));
                    }
                });
                WorkspaceWatch watch = new WorkspaceWatch(subscription);
                watches.add(watch);
                return watch;
            }
        }
    }

    private @Nullable VfsChangeEvent.EntryChange visibleChange(Workspace workspace, VfsPath prefix,
                                                               VfsChangeEvent.EntryChange change) {
        VfsPath path = change.path();
        VfsPath previous = change.previousPath();
        boolean currentVisible = path.startsWith(prefix) && allowed(workspace, path.asString(), Operation.QUERY);
        if (previous == null) return currentVisible ? change : null;
        boolean previousVisible = previous.startsWith(prefix) && allowed(workspace, previous.asString(), Operation.QUERY);
        if (currentVisible && previousVisible) return change;
        if (currentVisible) return new VfsChangeEvent.EntryChange(VfsChangeEvent.ChangeKind.CREATED, path, null, change.stat());
        if (previousVisible) {
            return new VfsChangeEvent.EntryChange(VfsChangeEvent.ChangeKind.DELETED, previous, null, VfsNodeStat.missing(previous));
        }
        return null;
    }

    private static VfsPath workspacePath(String path, boolean allowRoot) {
        return VfsPath.of(ResourcePaths.path(path, allowRoot));
    }

    private void ready(Workspace workspace) {
        live();
        if (workspace.closed) throw new IllegalStateException("Workspace closed");
    }

    private Workspace workspace(String id) {
        live();
        Workspace workspace = workspaces.get(id);
        if (workspace == null) throw new SecurityException("PERMISSION_DENIED: workspace unavailable");
        return workspace;
    }

    public Set<String> workspaceIds() {
        live();
        return workspaces.keySet();
    }

    private boolean allowed(Workspace workspace, String path, Operation operation) {
        for (Grant grant : grants) {
            if (grant.workspace(workspace, path, operation)) return true;
        }
        return false;
    }

    private void check(Workspace workspace, String path, Operation operation) {
        if (!allowed(workspace, path, operation)) throw new SecurityException("PERMISSION_DENIED: workspace operation");
    }

    @Override public void close() {
        if (!closed.compareAndSet(false, true)) return;
        synchronized (watches) {
            for (WorkspaceWatch watch : watches) watch.subscription.close();
            watches.clear();
        }
    }

    private final class WorkspaceWatch implements VfsSubscription {
        private final VfsSubscription subscription;

        private WorkspaceWatch(VfsSubscription subscription) { this.subscription = subscription; }
        @Override public VfsPath watchedPrefix() { return subscription.watchedPrefix(); }
        @Override public boolean isClosed() { return subscription.isClosed(); }
        @Override public void close() {
            subscription.close();
            synchronized (watches) { watches.remove(this); }
        }
    }
}
