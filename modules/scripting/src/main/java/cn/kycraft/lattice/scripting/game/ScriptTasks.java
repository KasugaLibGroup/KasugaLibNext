package cn.kycraft.lattice.scripting.game;

import cn.kycraft.lattice.scripting.ScriptException;
import cn.kycraft.lattice.scripting.security.Api;
import cn.kycraft.lattice.scripting.value.ReusableScriptHandle;
import cn.kycraft.lattice.scripting.value.ScriptFunction;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Schedules package-owned delayed and repeating script callbacks. */
public final class ScriptTasks implements ReusableScriptHandle {
    private final ScriptGame game;
    private final Map<Integer, Task> tasks = new ConcurrentHashMap<>();
    private final GameHandles<String, ScriptWorkflow> workflows = new GameHandles<>();
    private final Map<String, Watch> workflowWatches = new ConcurrentHashMap<>();
    private int serial;

    ScriptTasks(ScriptGame game) { this.game = game; }

    /**
     * Returns the reusable handle for a named workflow in this package.
     *
     * @param id workflow identifier
     * @return the workflow handle
     */
    @Api public ScriptWorkflow workflow(String id) {
        game.requireOwner();
        game.runtime.server();
        return workflows.get(GameData.name(id), key -> new ScriptWorkflow(game, key));
    }

    void watch(ScriptWorkflow workflow, ScriptFunction listener) throws ScriptException {
        game.requireOwner();
        ScriptGame.Callback callback = game.retain(listener);
        Watch previous = workflowWatches.put(workflow.id(), new Watch(workflow, callback));
        if (previous != null) previous.callback.close();
    }

    boolean unwatch(String id) {
        game.requireOwner();
        Watch previous = workflowWatches.remove(id);
        if (previous == null) return false;
        previous.callback.close();
        return true;
    }

    /**
     * Schedules a single callback after the package is ready. The callback receives
     * an object with the task {@code id} and its dispatch {@code tick}, followed by
     * a null error argument on successful completion.
     *
     * @param ticks delay in host ticks, from 1 to 72,000 inclusive
     * @param callback function to retain until it fires or is cancelled
     * @return the package-owned task ID
     * @throws IllegalArgumentException if the delay is out of bounds
     * @throws ScriptException if the callback cannot be retained
     */
    @Api public int after(int ticks, ScriptFunction callback) throws ScriptException {
        return schedule(ticks, false, callback);
    }

    /**
     * Schedules a repeating callback after the package is ready. The next interval
     * is measured from the dispatch tick; missed intervals are not replayed.
     * The listener receives the task {@code id} and dispatch {@code tick}.
     *
     * @param ticks interval in host ticks, from 1 to 72,000 inclusive
     * @param listener function to retain until the task is cancelled or its owner closes
     * @return the package-owned task ID
     * @throws IllegalArgumentException if the interval is out of bounds
     * @throws ScriptException if the listener cannot be retained
     */
    @Api public int every(int ticks, ScriptFunction listener) throws ScriptException {
        return schedule(ticks, true, listener);
    }

    /**
     * Removes a scheduled task and releases its retained callback.
     *
     * @param id package-owned task ID returned by a scheduling method
     * @return whether the task was still registered
     */
    @Api public boolean cancel(int id) {
        game.requireOwner();
        Task task = tasks.remove(id);
        if (task == null) return false;
        task.callback.close();
        return true;
    }

    private int schedule(int delay, boolean repeat, ScriptFunction function) throws ScriptException {
        game.requireOwner();
        if (delay < 1 || delay > 72_000) throw new IllegalArgumentException("Task delay must be 1–72000 ticks");
        if (serial == Integer.MAX_VALUE) throw new IllegalStateException("Script task IDs exhausted");
        ScriptGame.Callback callback = game.retain(function);
        int id = ++serial;
        Task task = new Task(delay, repeat, callback);
        tasks.put(id, task);
        try {
            game.whenReady(() -> game.runtime.execute(() -> {
                if (game.isReady()) task.next = game.runtime.hostTick() + delay;
            }));
        } catch (RuntimeException failure) {
            tasks.remove(id, task);
            callback.close();
            throw failure;
        }
        return id;
    }

    void tick(long tick) {
        if (!workflowWatches.isEmpty() && game.runtime.server().overworld() != null) {
            long time = game.runtime.server().overworld().getGameTime();
            for (Watch watch : workflowWatches.values()) {
                long revision = watch.workflow.notifyDue(time, watch.revision, watch.callback);
                if (revision != 0) watch.revision = revision;
            }
        }
        for (Map.Entry<Integer, Task> entry : tasks.entrySet()) {
            int id = entry.getKey();
            Task task = entry.getValue();
            if (task.next > tick) continue;
            Map<String, Object> payload = Map.of("id", id, "tick", (double) tick);
            if (task.repeat) {
                task.next = tick + task.delay;
                game.events().enqueue(task.callback, payload);
            } else if (tasks.remove(id, task)) {
                task.callback.complete(payload, null);
            }
        }
    }

    void close() {
        tasks.clear();
        workflowWatches.clear();
    }

    private static final class Watch {
        private final ScriptWorkflow workflow;
        private final ScriptGame.Callback callback;
        private long revision;

        private Watch(ScriptWorkflow workflow, ScriptGame.Callback callback) {
            this.workflow = workflow;
            this.callback = callback;
        }
    }

    private static final class Task {
        private final int delay;
        private final boolean repeat;
        private final ScriptGame.Callback callback;
        private long next = Long.MAX_VALUE;

        private Task(int delay, boolean repeat, ScriptGame.Callback callback) {
            this.delay = delay;
            this.repeat = repeat;
            this.callback = callback;
        }
    }
}
