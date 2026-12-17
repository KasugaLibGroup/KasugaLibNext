package cn.kycraft.lattice.scripting.game;

import cn.kycraft.lattice.Lattice;
import cn.kycraft.lattice.core.resource.ResourceSystem;
import cn.kycraft.lattice.core.resource.pack.HierarchicalScopedPackResources;
import cn.kycraft.lattice.core.resource.pack.ScopedPackResources;
import cn.kycraft.lattice.core.resource.view.ResourceAccess;
import cn.kycraft.lattice.core.resource.view.ResourceCatalog;
import cn.kycraft.lattice.core.vfs.VfsPath;
import cn.kycraft.lattice.core.vfs.VfsSubscription;
import cn.kycraft.lattice.scripting.ScriptEngine;
import cn.kycraft.lattice.scripting.ScriptException;
import cn.kycraft.lattice.scripting.discovery.ScriptThread;
import cn.kycraft.lattice.scripting.module.ResolvedPackage;
import cn.kycraft.lattice.scripting.resource.ScriptResourceWorkspace;
import cn.kycraft.lattice.scripting.resource.ScriptVfsFacade;
import cn.kycraft.lattice.scripting.security.Api;
import cn.kycraft.lattice.scripting.value.ReusableScriptHandle;
import cn.kycraft.lattice.scripting.value.ScriptFunction;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Provides package resource reads and registration of virtual resources. */
public final class ScriptResources implements ReusableScriptHandle {
    private static final int MAX_READ = 1_048_576;
    private static final int WORKSPACE_SIZE = 8 * MAX_READ;
    private static final int WORKSPACE_READ_BUDGET = 64 * MAX_READ;
    private final ScriptGame game;
    private final @Nullable ResolvedPackage source;
    private final ScriptThread thread;
    private final ScriptEngine engine;
    private @Nullable WorkspaceSession scratch;
    private @Nullable VfsPath mountPath;
    private @Nullable MountedWorkspace mounted;

    ScriptResources(ScriptGame game, @Nullable ResolvedPackage source, ScriptThread thread, ScriptEngine engine) {
        this.game = game;
        this.source = source;
        this.thread = thread;
        this.engine = engine;
    }

    @Api public boolean exists(String path) {
        ResolvedPackage owner = owner();
        return owner.packResources().exists(owner.packRelativeRoot(), path(path, true));
    }

    @Api public List<String> list(String path) {
        ResolvedPackage owner = owner();
        if (!(owner.packResources() instanceof HierarchicalScopedPackResources files)) {
            throw new IllegalStateException("Package resource source cannot list directories");
        }
        try {
            return files.list(owner.packRelativeRoot(), path(path, true)).stream().sorted().toList();
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
    }

    @Api public String readText(String path) {
        return new String(read(path), StandardCharsets.UTF_8);
    }

    @Api public String readBase64(String path) {
        return Base64.getEncoder().encodeToString(read(path));
    }

    @Api public ScriptResourceWorkspace workspace() {
        return workspaceSession().access().workspace("package");
    }

    @Api public void mountWorkspace(ScriptFunction callback) throws ScriptException {
        ResourceAccess.Workspace files = workspaceSession().files();
        game.call(callback, () -> {
            if (mountPath == null) mountPath = VfsPath.ofSegments(List.of("script-workspaces", game.side(), UUID.randomUUID().toString()));
            if (mounted == null || mounted.isClosed()) {
                ResourceSystem resources = Lattice.getBean(ResourceSystem.class);
                mounted = new MountedWorkspace(resources.getUnifiedVfs().mount(mountPath, files.readOnlyView()));
                game.hostResources.add(mounted);
            }
            return mountPath.asString();
        });
    }

    @Api public void unmountWorkspace(ScriptFunction callback) throws ScriptException {
        game.call(callback, () -> {
            if (mounted == null || mounted.isClosed()) return false;
            mounted.close();
            mounted = null;
            return true;
        });
    }

    private WorkspaceSession workspaceSession() {
        game.requireOwner();
        if (scratch != null) return scratch;
        ResourceAccess.Workspace files = new ResourceAccess.Workspace("game", "package", "session", WORKSPACE_SIZE);
        ResourceAccess.Grant grant = new ResourceAccess.Grant("game", "package", "session", "",
                EnumSet.allOf(ResourceAccess.Operation.class));
        ResourceCatalog catalog = new ResourceCatalog(game.packageName, 0, List.of());
        ScriptVfsFacade access = new ScriptVfsFacade(new ResourceAccess(catalog, List.of(grant), Map.of("package", files),
                MAX_READ, WORKSPACE_READ_BUDGET), thread, engine);
        scratch = new WorkspaceSession(files, access);
        return scratch;
    }

    void close() {
        if (scratch == null) return;
        try (ResourceAccess.Workspace files = scratch.files()) {
            scratch.access().close();
        } catch (IOException error) {
            throw new UncheckedIOException(error);
        }
    }

    private byte[] read(String path) {
        return read(owner(), path);
    }

    static byte[] read(ResolvedPackage owner, String path) {
        try (InputStream input = owner.packResources().open(owner.packRelativeRoot(), path(path, false))) {
            return read(input, MAX_READ);
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
    }

    static byte[] read(InputStream input, int limit) throws IOException {
        byte[] bytes = input.readNBytes(limit + 1);
        if (bytes.length > limit) throw new IllegalArgumentException("Script resource exceeds the byte limit");
        return bytes;
    }

    private ResolvedPackage owner() {
        game.requireOwner();
        if (source == null) throw new IllegalStateException("No package resources are attached");
        return source;
    }

    private static String path(String value, boolean directory) {
        String normalized = ScopedPackResources.toLogicalPath(value).requirePortable().asString();
        if (normalized.isEmpty() && !directory) throw new IllegalArgumentException("Expected a file path");
        return normalized;
    }

    private record MountedWorkspace(VfsSubscription subscription) implements ScriptHostResources.Resource {
        @Override public boolean isClosed() { return subscription.isClosed(); }
        @Override public void close() { subscription.close(); }
    }

    private record WorkspaceSession(ResourceAccess.Workspace files, ScriptVfsFacade access) {}
}
