package cn.kycraft.lattice.testkit;

import java.util.concurrent.Callable;

/** Schedules bounded work on the client or integrated server tick thread. */
public final class ThreadBridge {
    /** Creates no instances because bridge operations are static. */
    private ThreadBridge() {
    }

    /** Runs one callback on the client thread within the supplied tick budget. */
    public static <T> T onClient(Callable<T> action, int timeoutTicks) throws Exception {
        return cn.kycraft.lattice.testkit.internal.ThreadBridgeRuntime.call(
                cn.kycraft.lattice.testkit.internal.ThreadBridgeRuntime.Target.CLIENT, action, timeoutTicks);
    }

    /** Runs one callback on the integrated server thread within the supplied tick budget. */
    public static <T> T onServer(Callable<T> action, int timeoutTicks) throws Exception {
        return cn.kycraft.lattice.testkit.internal.ThreadBridgeRuntime.call(
                cn.kycraft.lattice.testkit.internal.ThreadBridgeRuntime.Target.SERVER, action, timeoutTicks);
    }

    /** Runs the callback once on each of the requested client ticks. */
    public static void onClientTicks(int ticks, TickAction action) throws Exception {
        cn.kycraft.lattice.testkit.internal.ThreadBridgeRuntime.ticks(
                cn.kycraft.lattice.testkit.internal.ThreadBridgeRuntime.Target.CLIENT, ticks, action);
    }

    /** Runs the callback once on each of the requested integrated server ticks. */
    public static void onServerTicks(int ticks, TickAction action) throws Exception {
        cn.kycraft.lattice.testkit.internal.ThreadBridgeRuntime.ticks(
                cn.kycraft.lattice.testkit.internal.ThreadBridgeRuntime.Target.SERVER, ticks, action);
    }
}
