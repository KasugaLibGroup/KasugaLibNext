package lib.kasuga.scripting.game;

import lib.kasuga.scripting.ScriptException;
import lib.kasuga.scripting.security.Api;
import lib.kasuga.scripting.value.ReusableScriptHandle;
import lib.kasuga.scripting.value.ScriptFunction;
import lib.kasuga.scripting.value.ScriptValue;
import net.minecraft.nbt.CompoundTag;

import java.util.LinkedHashMap;
import java.util.Map;

public final class ScriptWorkflow implements ReusableScriptHandle {
    private static final long MAX_REVISION = (1L << 53) - 1;
    private final ScriptGame game;
    private final String id;

    ScriptWorkflow(ScriptGame game, String id) {
        this.game = game;
        this.id = id;
    }

    @Api public String id() { return id; }

    @Api public void get(ScriptFunction done) throws ScriptException {
        game.call(done, () -> {
            CompoundTag current = current();
            return current.isEmpty() ? null : snapshot(current);
        });
    }

    @Api
    public void transition(Number expected, String stage, int delay, ScriptValue state, ScriptFunction done)
            throws ScriptException {
        long revision = revision(expected);
        String nextStage = GameData.name(stage);
        if (delay < 1 || delay > 72_000) throw new IllegalArgumentException("Workflow delay must be 1–72000 ticks");
        String data = GameData.encode(state, ScriptWorldData.MAX_VALUE_LENGTH);
        game.call(done, () -> {
            CompoundTag next = new CompoundTag();
            next.putLong("revision", revision + 1);
            next.putString("stage", nextStage);
            next.putLong("due", game.runtime.server().overworld().getGameTime() + delay);
            next.putString("state", data);
            return game.data().store().transitionWorkflow(game.packageName, id, revision, next);
        });
    }

    @Api public void finish(Number expected, ScriptFunction done) throws ScriptException {
        long revision = revision(expected);
        game.call(done, () -> {
            CompoundTag next = current().copy();
            if (next.isEmpty() || next.getLong("due") < 0) return false;
            next.putLong("revision", revision + 1);
            next.putLong("due", -1);
            return game.data().store().transitionWorkflow(game.packageName, id, revision, next);
        });
    }

    @Api public void onDue(ScriptFunction listener) throws ScriptException {
        game.tasks().watch(this, listener);
    }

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
        if (revision != value || revision < 0 || revision >= MAX_REVISION) {
            throw new IllegalArgumentException("Invalid workflow revision");
        }
        return revision;
    }
}
