package cn.kycraft.lattice.scripting.resource;

import cn.kycraft.lattice.core.resource.identity.ResourceUri;
import cn.kycraft.lattice.core.resource.view.ResourceAccess;
import cn.kycraft.lattice.core.resource.view.ResourceQuery;
import cn.kycraft.lattice.scripting.ScriptEngine;
import cn.kycraft.lattice.scripting.discovery.ScriptThread;
import cn.kycraft.lattice.scripting.security.Api;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** Data-only script surface. Java Path, streams and writable source backends cannot escape. */
public final class ScriptVfsFacade implements AutoCloseable {
    private final ResourceAccess access;
    private final @Nullable ScriptEngine engine;
    private final @Nullable ScriptSubmissionRing events;
    private final Map<String, ScriptResourceWorkspace> workspaces = new HashMap<>();

    public ScriptVfsFacade(ResourceAccess access) { this(access, null, null); }

    public ScriptVfsFacade(ResourceAccess access, @Nullable ScriptThread thread, @Nullable ScriptEngine engine) {
        this.access = access;
        this.engine = engine;
        events = thread == null ? null : thread.createSubmissionRing("resources", 0, 256);
    }

    @Api public List<Map<String, Object>> query(String prefix, String type, int limit) {
        ResourceQuery query = new ResourceQuery(prefix, type, "", Set.of(), Set.of(), Set.of(), true, 0, limit);
        return access.query(query).stream().map(d -> Map.<String, Object>of("uri", d.uri().toString(), "path", d.logicalPath(),
                "type", d.type(), "subtype", d.subtype(), "evidence", d.typeEvidence().name().toLowerCase(Locale.ROOT), "size", (double) d.size())).toList();
    }
    @Api public String readText(String uri, int maximumBytes) throws IOException { return access.readText(ResourceUri.parse(uri), maximumBytes); }
    @Api public String readBase64(String uri, int maximumBytes) throws IOException {
        return Base64.getEncoder().encodeToString(access.read(ResourceUri.parse(uri), maximumBytes));
    }

    @Api public void writeText(String workspace, String path, String text) throws IOException { access.writeText(workspace, path, text); }
    @Api public boolean delete(String workspace, String path) throws IOException { return access.delete(workspace, path); }

    @Api public List<String> workspaces() { return access.workspaceIds().stream().sorted().toList(); }

    @Api public ScriptResourceWorkspace workspace(String id) {
        if (engine == null || events == null) throw new IllegalStateException("Workspace handles require a script session");
        if (!access.workspaceIds().contains(id)) throw new SecurityException("PERMISSION_DENIED: workspace unavailable");
        return workspaces.computeIfAbsent(id, key -> new ScriptResourceWorkspace(access, key, engine, events));
    }

    @Override public void close() {
        access.close();
        if (events != null) events.close();
        for (ScriptResourceWorkspace workspace : workspaces.values()) workspace.close();
        workspaces.clear();
    }
}
