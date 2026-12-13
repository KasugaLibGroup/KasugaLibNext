package lib.kasuga.testkit;

import java.util.concurrent.Callable;

/** Schedules bounded work on the client or integrated server tick thread. */
public final class ThreadBridge {
    /** Creates no instances because bridge operations are static. */
    private ThreadBridge() {
        throw new UnsupportedOperationException();
    }

    /** Runs one callback on the client thread within the supplied tick budget. */
    public static <T> T onClient(Callable<T> action, int timeoutTicks) throws Exception {
        throw new UnsupportedOperationException();
    }

    /** Runs one callback on the integrated server thread within the supplied tick budget. */
    public static <T> T onServer(Callable<T> action, int timeoutTicks) throws Exception {
        throw new UnsupportedOperationException();
    }

    /** Runs the callback once on each of the requested client ticks. */
    public static void onClientTicks(int ticks, TickAction action) throws Exception {
        throw new UnsupportedOperationException();
    }

    /** Runs the callback once on each of the requested integrated server ticks. */
    public static void onServerTicks(int ticks, TickAction action) throws Exception {
        throw new UnsupportedOperationException();
    }
}
