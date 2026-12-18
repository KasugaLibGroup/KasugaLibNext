package cn.kycraft.lattice.scripting.timer;

import java.util.HashMap;
import java.util.PriorityQueue;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Schedules callbacks against a monotonically increasing tick counter.
 *
 * <p>Each {@link #onTick()} advances time by one unit. This scheduler does not measure wall-clock
 * time and expects its owner to call {@link #close()} when the owning runtime is disposed.
 */
public class LatticeTimer {

    /** Distinguishes callbacks that are removed after firing from callbacks that repeat. */
    public enum TimerType {
        /** Runs once after its delay. */
        TIMEOUT,
        /** Runs again after each delay until it is unregistered or the timer is closed. */
        INTERVAL
    }

    /** Callback invoked when a scheduled timer becomes due. */
    @FunctionalInterface
    public interface Callback {
        /** Runs the scheduled action. */
        void tick();
    }

    public static class CallbackEntry implements Comparable<CallbackEntry> {
        final int id;
        final TimerType type;
        final Callback callback;
        long nextTicks;
        final long duration;

        CallbackEntry(int timerId, TimerType type, Callback callback, long duration, long ticks) {
            this.id = timerId;
            this.type = type;
            this.callback = callback;
            this.duration = duration;
            this.nextTicks = ticks;
        }

        @Override
        public int compareTo(CallbackEntry target) {
            return Long.compare(this.nextTicks, target.nextTicks);
        }
    }

    /** Pending timers ordered by their next due tick. Updated by the scheduling methods. */
    public final PriorityQueue<CallbackEntry> queue = new PriorityQueue<>();
    /** Active timers indexed by the identifier returned from {@link #register}. */
    public final HashMap<Integer, CallbackEntry> queryMap = new HashMap<>();

    private final AtomicInteger counter = new AtomicInteger(1);
    private long ticksCounter = 0;

    /** Advances the scheduler by one tick and invokes every callback that is due. */
    public void onTick() {
        ticksCounter++;
        while(!queue.isEmpty() && queue.peek().nextTicks <= ticksCounter) {
            CallbackEntry entry = queue.poll();
            if(entry.type == TimerType.INTERVAL) {
                entry.nextTicks = ticksCounter + Math.max(entry.duration, 1);
                this.queue.add(entry);
            } else {
                this.queryMap.remove(entry.id);
            }
            entry.callback.tick();
        }
    }

    /**
     * Registers a callback relative to the current tick.
     *
     * @param type whether the callback runs once or repeats
     * @param callback action invoked when the timer becomes due
     * @param ticks delay in scheduler ticks; repeating timers use at least one tick per interval
     * @return identifier used to cancel the timer
     */
    public int register(TimerType type, Callback callback, int ticks) {
        int id = counter.incrementAndGet();
        enqueue(new CallbackEntry(id, type, callback, ticks, ticksCounter + ticks));
        return id;
    }

    /**
     * Removes a pending timer from the scheduler.
     *
     * @param id identifier returned by {@link #register}
     * @return removed entry, or {@code null} when the identifier is not active
     */
    public CallbackEntry unregister(int id) {
        CallbackEntry entry = this.queryMap.remove(id);
        if(entry != null) {
            this.queue.remove(entry);
        }
        return entry;
    }

    protected void enqueue(CallbackEntry entry) {
        this.queryMap.put(entry.id, entry);
        this.queue.add(entry);
    }

    /** Clears all scheduled timers and resets the active identifier index. */
    public void close() {
        this.queue.clear();
        this.queryMap.clear();
    }
}
