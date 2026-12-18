package cn.kycraft.lattice.scripting.timer;

import com.mojang.logging.LogUtils;
import jakarta.annotation.Nullable;
import cn.kycraft.lattice.scripting.ScriptEngine;
import cn.kycraft.lattice.scripting.ScriptException;
import cn.kycraft.lattice.scripting.security.Api;
import cn.kycraft.lattice.scripting.module.ScriptModule;
import cn.kycraft.lattice.scripting.module.ScriptModuleFactory;
import cn.kycraft.lattice.scripting.value.ScriptFunction;
import cn.kycraft.lattice.scripting.value.ScriptReference;
import cn.kycraft.lattice.scripting.value.ScriptValue;
import org.slf4j.Logger;

import java.util.HashMap;
import java.util.Map;

/**
 * Exposes tick-based timeout and interval callbacks to scripts.
 *
 * <p>Delays are converted to game ticks, so callbacks run on the script module's tick lifecycle
 * and do not use a background thread.
 */
public class TimerModule implements ScriptModule {
    private static final Logger LOGGER = LogUtils.getLogger();

    /** Factory registered as the {@code lattice:timer} script module. */
    public static final ScriptModuleFactory<TimerModule> FACTORY = new ScriptModuleFactory<>() {
        @Override
        public String name() { return "lattice:timer"; }

        @Override
        public TimerModule create(ScriptEngine engine) { return new TimerModule(); }
    };

    private final LatticeTimer timer = new LatticeTimer();
    private final Map<Integer, Runnable> cleanupActions = new HashMap<>();
    private volatile boolean closed = false;

    @Override
    public void init() throws ScriptException {}

    /**
     * Schedules a callback to repeat until it is cleared or this module closes.
     *
     * @param callback script function to invoke
     * @param ms requested interval in milliseconds; converted to 50 ms game ticks with a one-tick minimum
     * @return timer identifier, or {@code -1} when {@code callback} is not a function
     * @throws ScriptException if the script value cannot be cloned or managed
     */
    @Api
    public int setInterval(ScriptValue callback, int ms) throws ScriptException {
        ScriptFunction func = extractFunction(callback);
        if(func == null) return -1;
        ScriptFunction clone = (ScriptFunction) func.cloneValue();
        if(clone instanceof ScriptReference ref) ref.pin();
        int ticks = Math.max(1, ms / 50);
        int id = timer.register(LatticeTimer.TimerType.INTERVAL, () -> {
            if(closed) return;
            try {
                clone.executeVoid();
            } catch (Exception e) {
                LOGGER.warn("setInterval callback error: ", e);
            }
        }, ticks);
        cleanupActions.put(id, () -> unpinAndClose(clone));
        return id;
    }

    /**
     * Schedules a callback to run once after the requested delay.
     *
     * @param callback script function to invoke
     * @param ms requested delay in milliseconds; converted to 50 ms game ticks with a one-tick minimum
     * @return timer identifier, or {@code -1} when {@code callback} is not a function
     * @throws ScriptException if the script value cannot be cloned or managed
     */
    @Api
    public int setTimeout(ScriptValue callback, int ms) throws ScriptException {
        ScriptFunction func = extractFunction(callback);
        if(func == null) return -1;
        ScriptFunction clone = (ScriptFunction) func.cloneValue();
        if(clone instanceof ScriptReference ref) ref.pin();
        int ticks = Math.max(1, ms / 50);
        int id = timer.register(LatticeTimer.TimerType.TIMEOUT, () -> {
            if(closed) return;
            try {
                clone.executeVoid();
            } catch (Exception e) {
                LOGGER.warn("setTimeout callback error: ", e);
            }
        }, ticks);
        cleanupActions.put(id, () -> unpinAndClose(clone));
        return id;
    }

    /**
     * Cancels a timeout or interval and releases its retained callback.
     *
     * @param id timer identifier returned by {@link #setInterval} or {@link #setTimeout}; null is ignored
     */
    @Api
    public void clearInterval(@Nullable Integer id) throws ScriptException {
        if(id == null) return;
        timer.unregister(id);
        Runnable cleanup = cleanupActions.remove(id);
        if(cleanup != null) cleanup.run();
    }

    /**
     * Cancels a timeout and releases its retained callback.
     *
     * @param id timer identifier returned by {@link #setTimeout}; null is ignored
     */
    @Api
    public void clearTimeout(@Nullable Integer id) throws ScriptException {
        clearInterval(id);
    }

    /** Advances this module's timer scheduler by one game tick. */
    @Override
    public void tick() {
        if(closed) return;
        timer.onTick();
    }

    /** Cancels all pending timers and releases their retained script callbacks. */
    @Override
    public void close() {
        closed = true;
        for(Runnable cleanup : cleanupActions.values()) {
            try { cleanup.run(); } catch (Exception ignored) {}
        }
        cleanupActions.clear();
        timer.close();
    }

    @Nullable
    private ScriptFunction extractFunction(ScriptValue value) {
        if(value instanceof ScriptFunction func) {
            return func;
        }
        return null;
    }

    private void unpinAndClose(ScriptValue value) {
        try {
            if(value instanceof ScriptReference ref) ref.removePin();
        } catch (Exception ignored) {}
        try {
            value.close();
        } catch (Exception ignored) {}
    }
}
