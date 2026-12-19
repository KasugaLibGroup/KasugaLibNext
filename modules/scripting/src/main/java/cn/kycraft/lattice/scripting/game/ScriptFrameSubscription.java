package cn.kycraft.lattice.scripting.game;

import cn.kycraft.lattice.scripting.ScriptException;
import cn.kycraft.lattice.scripting.security.Api;
import cn.kycraft.lattice.scripting.value.ReusableScriptHandle;
import cn.kycraft.lattice.scripting.value.ScriptFunction;

import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

/** One bounded consumer of an existing camera output. */
public final class ScriptFrameSubscription implements ReusableScriptHandle, ScriptHostResources.Resource {
    private final ScriptGame game;
    private final ScriptCamera camera;
    private final ScriptGame.Callback listener;
    private final ScriptCamera.FrameFeed feed;
    private final AtomicBoolean pending = new AtomicBoolean();
    private volatile boolean closed;

    ScriptFrameSubscription(ScriptGame game, ScriptCamera camera, int interval, ScriptGame.Callback listener) {
        this.game = game;
        this.camera = camera;
        this.listener = listener;
        this.feed = camera.subscribe(interval, () -> !closed && !pending.get(), this::accept);
    }

    private void accept(Map<String, Object> frame) {
        if (closed || !pending.compareAndSet(false, true)) return;
        boolean queued = game.queueOnOwner(() -> {
            try {
                if (!closed) listener.deliver(frame);
            } finally {
                pending.set(false);
            }
        });
        if (!queued) pending.set(false);
    }

    /**
     * Stops the frame feed without closing its camera.
     *
     * @param callback completion receiving whether the subscription was removed
     */
    @Api public void remove(ScriptFunction callback) throws ScriptException {
        game.call(callback, () -> {
            if (isClosed()) return false;
            close();
            return true;
        });
    }

    @Override public boolean isClosed() {
        if (!closed && (camera.isClosed() || feed.isClosed())) close();
        return closed;
    }

    @Override public void close() {
        if (closed) return;
        closed = true;
        try {
            feed.close();
        } finally {
            game.queueOnOwner(listener::close);
        }
    }
}
