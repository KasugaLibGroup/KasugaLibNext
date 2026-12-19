package cn.kycraft.lattice.scripting.game;

import cn.kycraft.lattice.scripting.ScriptException;
import cn.kycraft.lattice.scripting.security.Api;
import cn.kycraft.lattice.scripting.value.ReusableScriptHandle;
import cn.kycraft.lattice.scripting.value.ScriptFunction;
import cn.kycraft.lattice.scripting.value.ScriptValue;
import net.minecraft.nbt.CompoundTag;

import java.util.LinkedHashMap;
import java.util.Map;

/** A persistent, package-local server workflow with optimistic revision checks. */
public final class ScriptWorkflow implements ReusableScriptHandle {
    private final ScriptGame game;
    private final String id;

    ScriptWorkflow(ScriptGame game, String id) {
        this.game = game;
        this.id = id;
    }

    /**
     * Identifies the workflow within its owning package.
     *
     * @return the workflow name
     */
    @Api public String id() { return id; }

    /**
     * Reads the active or retained completed workflow without creating one.
     *
     * @param done completion receiving id, revision, stage, due and state, or null if absent
     */
    @Api public void get(ScriptFunction done) throws ScriptException {
        game.call(done, () -> {
            CompoundTag current = current();
            return current.isEmpty() ? null : snapshot(current);
        });
    }

    /**
     * Replaces a workflow only if its revision matches and schedules its due tick using overworld
     * game time.
     *
     * @param expected expected revision, zero when no record exists
     * @param stage next stage name
     * @param delay delay in game ticks, from 1 to 72,000
     * @param state serializable state saved with the stage
     * @param done completion receiving false on revision mismatch
     */
    @Api
    public void transition(Number expected, String stage, int delay, ScriptValue state, ScriptFunction done)
            throws ScriptException {
        long revision = revision(expected);
        String nextStage = GameData.name(stage);
        if (delay < 1 || delay > 72_000) throw new IllegalArgumentException("Workflow delay must be 1–72000 ticks");
        String data = GameData.encode(state, ScriptWorldData.MAX_VALUE_LENGTH);
        game.call(done, () -> {
            CompoundTag next = new CompoundTag();
            next.putString("stage", nextStage);
            next.putLong("due", game.runtime.server().overworld().getGameTime() + delay);
            next.putString("state", data);
            return game.data().store().transitionWorkflow(game.packageName, id, revision, next);
        });
    }

    /**
     * Moves the matching active workflow to completion history and clears its due tick.
     *
     * @param expected expected active revision
     * @param done completion receiving false if inactive or the revision differs
     */
    @Api public void finish(Number expected, ScriptFunction done) throws ScriptException {
        long revision = revision(expected);
        game.call(done, () -> game.data().store().finishWorkflow(game.packageName, id, revision));
    }

    /**
     * Replaces the listener for due revisions of this workflow.
     *
     * @param listener listener receiving a due snapshot
     */
    @Api public void onDue(ScriptFunction listener) throws ScriptException {
        game.tasks().watch(this, listener);
    }

    /**
     * Unregisters the listener without changing saved state.
     *
     * @return whether a listener was installed
     */
    @Api public boolean offDue() {
        return game.tasks().unwatch(id);
    }

    long notifyDue(long time, long previous, ScriptGame.Callback listener) {
        CompoundTag current = current();
        long revision = current.getLong("revision");
        if (revision <= previous || current.getLong("due") < 0 || current.getLong("due") > time) return 0;
        return game.events().enqueue(listener, snapshot(current)) ? revision : 0;
    }

    private CompoundTag current() { return game.data().store().workflow(game.packageName, id); }

    private Map<String, Object> snapshot(CompoundTag current) {
        long due = current.getLong("due");
        Map<String, Object> value = new LinkedHashMap<>();
        value.put("id", id);
        value.put("revision", (double) current.getLong("revision"));
        value.put("stage", current.getString("stage"));
        value.put("due", due < 0 ? null : (double) due);
        value.put("state", GameData.decode(current.getString("state")));
        return value;
    }

    private static long revision(Number raw) {
        double value = raw.doubleValue();
        long revision = (long) value;
        if (revision != value || revision < 0 || revision > ScriptWorldData.Store.MAX_WORKFLOW_REVISION) {
            throw new IllegalArgumentException("Invalid workflow revision");
        }
        return revision;
    }
}
