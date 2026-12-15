package cn.kycraft.lattice.scripting.resource;

import com.mojang.logging.LogUtils;
import cn.kycraft.lattice.core.resource.script.ScriptContract;
import cn.kycraft.lattice.core.resource.view.ResourceAccess;
import cn.kycraft.lattice.core.resource.view.ResourceAccess.WorkspaceEdit;
import cn.kycraft.lattice.core.vfs.VfsChangeEvent;
import cn.kycraft.lattice.core.vfs.VfsNodeStat;
import cn.kycraft.lattice.core.vfs.VfsSubscription;
import cn.kycraft.lattice.scripting.ScriptEngine;
import cn.kycraft.lattice.scripting.ScriptException;
import cn.kycraft.lattice.scripting.security.Api;
import cn.kycraft.lattice.scripting.value.ReusableScriptHandle;
import cn.kycraft.lattice.scripting.value.ScriptFunction;
import cn.kycraft.lattice.scripting.value.ScriptReference;
import cn.kycraft.lattice.scripting.value.ScriptValue;
import cn.kycraft.lattice.scripting.value.ScriptValues;
import org.slf4j.Logger;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** One script wrapper for the lifetime of an authorized writable workspace. */
public final class ScriptResourceWorkspace implements ReusableScriptHandle, AutoCloseable {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final ScriptContract WATCH_EVENT = new ScriptContract(List.of(), ScriptContract.Type.VOID);
    private static final int MAX_WATCHES = 32;
    private final ResourceAccess access;
    private final String id;
    private final ScriptEngine engine;
    private final ScriptSubmissionRing events;
    private final Map<Integer, Watch> watches = new HashMap<>();
    private int nextWatch;

    ScriptResourceWorkspace(ResourceAccess access, String id, ScriptEngine engine, ScriptSubmissionRing events) {
        this.access = access;
        this.id = id;
        this.engine = engine;
        this.events = events;
    }

    @Api public Map<String, Object> stat(String path) throws IOException {
        return snapshot(access.workspaceStat(id, path));
    }

    @Api public List<String> list(String path) throws IOException { return access.listWorkspace(id, path); }

    @Api public String readText(String path, int limit) throws IOException {
        return new String(access.readWorkspace(id, path, limit), StandardCharsets.UTF_8);
    }

    @Api public String readBase64(String path, int limit) throws IOException {
        return Base64.getEncoder().encodeToString(access.readWorkspace(id, path, limit));
    }

    @Api public void writeText(String path, String text) throws IOException { access.writeText(id, path, text); }

    @Api public boolean delete(String path) throws IOException { return access.delete(id, path); }

    @Api
    public Map<String, Object> transaction(ScriptValue operations) throws ScriptException, IOException {
        if (!(ScriptValues.toData(operations) instanceof List<?> values) || values.size() > 256) {
            throw new IllegalArgumentException("Expected an array of up to 256 workspace edits");
        }
        List<WorkspaceEdit> edits = new ArrayList<>(values.size());
        for (Object value : values) edits.add(edit(value));
        return snapshot(access.editWorkspace(id, edits));
    }

    private static WorkspaceEdit edit(Object value) {
        if (!(value instanceof Map<?, ?> fields)) throw new IllegalArgumentException("Expected a workspace edit object");
        String path = text(fields, "path");
        return switch (text(fields, "type")) {
            case "write_text" -> {
                requireFields(fields, "type", "path", "text");
                yield new WorkspaceEdit.Write(path, text(fields, "text").getBytes(StandardCharsets.UTF_8));
            }
            case "write_base64" -> {
                requireFields(fields, "type", "path", "base64");
                yield new WorkspaceEdit.Write(path, Base64.getDecoder().decode(text(fields, "base64")));
            }
            case "mkdirs" -> {
                requireFields(fields, "type", "path");
                yield new WorkspaceEdit.Mkdirs(path);
            }
            case "delete" -> {
                requireFields(fields, "type", "path");
                yield new WorkspaceEdit.Delete(path);
            }
            case "move" -> {
                requireFields(fields, "type", "path", "target");
                yield new WorkspaceEdit.Move(path, text(fields, "target"));
            }
            default -> throw new IllegalArgumentException("Unknown workspace edit: " + fields.get("type"));
        };
    }

    private static void requireFields(Map<?, ?> fields, String... names) {
        if (!fields.keySet().equals(Set.of(names))) throw new IllegalArgumentException("Unexpected workspace edit fields");
    }

    private static String text(Map<?, ?> fields, String key) {
        if (fields.get(key) instanceof String text) return text;
        throw new IllegalArgumentException("Expected a string workspace edit field: " + key);
    }

    @Api
    public int watch(String path, ScriptFunction listener) throws ScriptException {
        if (watches.size() >= MAX_WATCHES) throw new IllegalStateException("Too many workspace subscriptions");
        ScriptFunction pinned = listener.cloneValue();
        try {
            ScriptReference.pinFor(pinned);
            Watch watch = new Watch(pinned);
            watch.subscription = access.watchWorkspace(id, path, change -> events.submit(WATCH_EVENT, List.of(), ignored -> {
                watch.deliver(change);
                return null;
            }));
            int token = ++nextWatch;
            watches.put(token, watch);
            return token;
        } catch (RuntimeException | ScriptException failure) {
            release(pinned);
            throw failure;
        }
    }

    @Api
    public boolean unwatch(int token) {
        Watch watch = watches.remove(token);
        if (watch == null) return false;
        watch.close();
        return true;
    }

    @Override public void close() {
        for (Watch watch : watches.values()) watch.close();
        watches.clear();
    }

    private static Map<String, Object> snapshot(VfsNodeStat stat) {
        return Map.of("kind", lower(stat.kind()), "size", (double) stat.size(), "modifiedAt", (double) stat.lastModifiedMillis());
    }

    private static Map<String, Object> snapshot(VfsChangeEvent event) {
        List<Map<String, Object>> changes = new ArrayList<>();
        for (VfsChangeEvent.EntryChange entry : event.changes()) {
            Map<String, Object> change = new HashMap<>();
            change.put("kind", lower(entry.kind()));
            change.put("path", entry.path().asString());
            if (entry.previousPath() != null) change.put("previousPath", entry.previousPath().asString());
            if (entry.stat() != null) change.put("stat", snapshot(entry.stat()));
            changes.add(change);
        }
        return Map.of("generation", (double) event.generation(), "origin", lower(event.origin()),
                "timestamp", (double) event.timestampMillis(), "changes", changes);
    }

    private static String lower(Enum<?> value) { return value.name().toLowerCase(Locale.ROOT); }

    private static void release(ScriptFunction callback) {
        try {
            ScriptReference.removePinFor(callback);
        } catch (ScriptException error) {
            LOGGER.warn("Could not unpin workspace callback", error);
        } finally {
            try {
                callback.close();
            } catch (ScriptException error) {
                LOGGER.warn("Could not release workspace callback", error);
            }
        }
    }

    private final class Watch {
        private final ScriptFunction function;
        private VfsSubscription subscription;
        private boolean disposed;
        private boolean delivering;

        private Watch(ScriptFunction function) { this.function = function; }

        private void deliver(VfsChangeEvent event) {
            if (disposed || subscription.isClosed()) return;
            delivering = true;
            ScriptValue argument = null;
            try {
                argument = engine.createValue(snapshot(event));
                function.executeVoid(argument);
            } catch (ScriptException | RuntimeException error) {
                LOGGER.error("Workspace callback failed for {}", id, error);
            } finally {
                if (argument != null) {
                    try {
                        argument.close();
                    } catch (ScriptException error) {
                        LOGGER.warn("Could not release workspace event for {}", id, error);
                    }
                }
                delivering = false;
                if (disposed) release(function);
            }
        }

        private void close() {
            if (disposed) return;
            disposed = true;
            subscription.close();
            if (!delivering) release(function);
        }
    }
}
