package lib.kasuga.scripting.game;

import lib.kasuga.core.resource.pack.HierarchicalScopedPackResources;
import lib.kasuga.core.resource.pack.ScopedPackResources;
import lib.kasuga.core.resource.view.ResourceAccess;
import lib.kasuga.core.resource.view.ResourceCatalog;
import lib.kasuga.scripting.ScriptEngine;
import lib.kasuga.scripting.discovery.ScriptThread;
import lib.kasuga.scripting.module.ResolvedPackage;
import lib.kasuga.scripting.resource.ScriptResourceWorkspace;
import lib.kasuga.scripting.resource.ScriptVfsFacade;
import lib.kasuga.scripting.security.Api;
import lib.kasuga.scripting.value.ReusableScriptHandle;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;

public final class ScriptResources implements ReusableScriptHandle {
    private static final int MAX_READ = 1_048_576;
    private static final int WORKSPACE_SIZE = 8 * MAX_READ;
    private static final int WORKSPACE_READ_BUDGET = 64 * MAX_READ;
    private final ScriptGame game;
    private final @Nullable ResolvedPackage source;
    private final ScriptThread thread;
    private final ScriptEngine engine;
    private @Nullable ResourceAccess.Workspace scratch;
    private @Nullable ScriptVfsFacade workspaceAccess;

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
        game.requireOwner();
        if (workspaceAccess == null) {
            scratch = new ResourceAccess.Workspace("game", "package", "session", WORKSPACE_SIZE);
            ResourceAccess.Grant grant = new ResourceAccess.Grant("game", "package", "session", "",
                    EnumSet.allOf(ResourceAccess.Operation.class));
            ResourceCatalog catalog = new ResourceCatalog(game.packageName, 0, List.of());
            workspaceAccess = new ScriptVfsFacade(new ResourceAccess(catalog, List.of(grant), Map.of("package", scratch),
                    MAX_READ, WORKSPACE_READ_BUDGET), thread, engine);
        }
        return workspaceAccess.workspace("package");
    }

    void close() {
        if (workspaceAccess != null) workspaceAccess.close();
        if (scratch == null) return;
        try {
            scratch.close();
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
    }

    private byte[] read(String path) {
        ResolvedPackage owner = owner();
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
}
