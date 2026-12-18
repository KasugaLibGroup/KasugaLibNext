package cn.kycraft.lattice.scripting.game;

import com.mojang.brigadier.context.ParsedCommandNode;
import cn.kycraft.lattice.Lattice;
import cn.kycraft.lattice.scripting.ScriptingSystem;
import net.minecraft.commands.CommandResultCallback;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Map;

/** Observes the Minecraft command queue while retaining the source's own result consumer. */
public final class ScriptCommandResults {
    private static final String EVENT = "command.result";

    private ScriptCommandResults() {}

    public static @Nullable Result observe(CommandSourceStack source, String command,
                                           List<? extends ParsedCommandNode<?>> nodes, boolean functionLine) {
        if (!Lattice.isRunning() || source.getServer() == null
                || source.callback() instanceof ScriptCommands.CommandOutput) return null;
        ScriptGameRuntime runtime = Lattice.getBean(ScriptingSystem.class).gameRuntime(source.getServer());
        if (runtime == null || !runtime.listens(EVENT)) return null;
        String root = nodes.isEmpty() ? null : nodes.getFirst().getNode().getName();
        ResourceLocation location = root == null ? null : ResourceLocation.tryParse(root);
        String id = location == null ? null : location.toString();
        if (!runtime.listens(EVENT, id)) return null;
        return new Result(runtime, source, command, root, id, functionLine);
    }

    public interface Queue {
        void lattice$trackResult(Result result);
    }

    public static final class Result implements CommandResultCallback {
        private final ScriptGameRuntime runtime;
        private final CommandSourceStack source;
        private final String command;
        private final @Nullable String root;
        private final @Nullable String id;
        private final boolean functionLine;
        private boolean queued;
        private boolean reported;
        private boolean success;
        private int result;

        private Result(ScriptGameRuntime runtime, CommandSourceStack source, String command,
                       @Nullable String root, @Nullable String id, boolean functionLine) {
            this.runtime = runtime;
            this.source = source;
            this.command = command;
            this.root = root;
            this.id = id;
            this.functionLine = functionLine;
        }

        @Override
        public void onResult(boolean success, int value) {
            reported = true;
            this.success |= success;
            if (success) result += value;
            source.callback().onResult(success, value);
        }

        public void enqueue(Queue queue) {
            if (queued) return;
            queued = true;
            queue.lattice$trackResult(this);
        }

        public void afterDispatch() {
            // Parse errors and cancelled CommandEvents never enter the execution queue.
            if (!queued) publish();
        }

        public void publish() {
            Map<String, Object> snapshot = ScriptCommands.sourceSnapshot(source);
            snapshot.put("event", EVENT);
            snapshot.put("origin", functionLine ? "function" : "native");
            snapshot.put("command", command);
            snapshot.put("root", root);
            if (id != null) snapshot.put("id", id);
            snapshot.put("reported", reported);
            snapshot.put("success", success);
            snapshot.put("result", result);
            snapshot.put("messages", List.of());
            runtime.emit(EVENT, id, snapshot);
        }
    }
}
