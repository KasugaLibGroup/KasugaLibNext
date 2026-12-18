package cn.kycraft.lattice.scripting.game;

import com.google.gson.JsonElement;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.exceptions.DynamicCommandExceptionType;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import com.mojang.brigadier.tree.ArgumentCommandNode;
import com.mojang.brigadier.tree.CommandNode;
import com.mojang.brigadier.tree.LiteralCommandNode;
import com.mojang.logging.LogUtils;
import cn.kycraft.lattice.Lattice;
import cn.kycraft.lattice.scripting.ScriptException;
import cn.kycraft.lattice.scripting.ScriptingSystem;
import cn.kycraft.lattice.scripting.game.client.ScriptGameClient;
import cn.kycraft.lattice.scripting.security.Api;
import cn.kycraft.lattice.scripting.value.ReusableScriptHandle;
import cn.kycraft.lattice.scripting.value.ScriptFunction;
import cn.kycraft.lattice.scripting.value.ScriptValue;
import net.minecraft.commands.CommandResultCallback;
import net.minecraft.commands.CommandSource;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

/** Live script routes under a stable Brigadier root shared by all script packages. */
public final class ScriptCommands implements ReusableScriptHandle {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final Suggestions NO_SUGGESTIONS = Suggestions.empty().join();
    private static final DynamicCommandExceptionType UNAVAILABLE =
            new DynamicCommandExceptionType(name -> Component.literal("Unknown or unavailable script command: " + name));
    private static final DynamicCommandExceptionType BUSY =
            new DynamicCommandExceptionType(name -> Component.literal("Script command is busy: " + name));

    private final ScriptGame game;
    private final Map<String, Registration> registrations = new LinkedHashMap<>();
    private final Map<UUID, Reply> replies = new ConcurrentHashMap<>();
    private final Map<UUID, Completion> suggestions = new ConcurrentHashMap<>();

    ScriptCommands(ScriptGame game) { this.game = game; }

    @Api
    public void register(String name, int permission, ScriptFunction handler) throws ScriptException {
        game.requireOwner();
        game.runtime.server();
        if (!name.matches("[a-z0-9_][a-z0-9_.-]{0,63}")) throw new IllegalArgumentException("Invalid command name");
        if (permission < 0 || permission > 4) throw new IllegalArgumentException("Command permission must be 0–4");
        register(name, permission, false, handler, null);
    }

    @Api
    public void bind(String name, ScriptFunction handler) throws ScriptException { bind(name, handler, null); }

    @Api
    public void bind(String name, ScriptFunction handler, @Nullable ScriptFunction suggest) throws ScriptException {
        game.requireOwner();
        game.runtime.server();
        ResourceLocation id = ScriptContentKind.BLOCK.id(game.packageName, name);
        ScriptCommandDefinition definition = game.contentOwner ? game.runtime.declaredCommand(id) : null;
        if (definition == null) throw new IllegalArgumentException("Command was not declared by this package: " + id);
        register(id.toString(), definition.permission(), true, handler, suggest);
    }

    private void register(String name, int permission, boolean nativeCommand, ScriptFunction handler,
                          @Nullable ScriptFunction suggest) throws ScriptException {
        ScriptGame.Callback callback = game.retain(handler);
        ScriptGame.Callback completion;
        try {
            completion = suggest == null ? null : game.retain(suggest);
        } catch (ScriptException | RuntimeException failure) {
            callback.close();
            throw failure;
        }
        Registration registration = new Registration(this, permission, nativeCommand, callback, completion);
        if (!game.runtime.registerCommand(name, registration)) {
            registration.release();
            throw new IllegalArgumentException("Script command already registered: " + name);
        }
        registrations.put(name, registration);
    }

    @Api
    public boolean unbind(String name) {
        return unregister(ScriptContentKind.BLOCK.id(game.packageName, name).toString());
    }

    @Api
    public boolean unregister(String name) {
        game.requireOwner();
        Registration registration = registrations.remove(name);
        if (registration == null) return false;
        game.runtime.unregisterCommand(name, registration);
        registration.release();
        return true;
    }

    @Api
    public void reply(String invocation, String message, boolean success, ScriptFunction callback) throws ScriptException {
        UUID id = UUID.fromString(invocation);
        if (message.length() > 8192) throw new IllegalArgumentException("Command reply is too long");
        game.call(callback, () -> {
            Reply reply = replies.remove(id);
            if (reply == null || game.runtime.server().getTickCount() - reply.tick() >= 600) return false;
            Component text = Component.literal(message);
            if (success) reply.source().sendSuccess(() -> text, false);
            else reply.source().sendFailure(text);
            return true;
        });
    }

    @Api
    public void suggest(String invocation, ScriptValue values, ScriptFunction callback) throws ScriptException {
        UUID id = UUID.fromString(invocation);
        JsonElement data = GameData.json(values, 16_384);
        if (!data.isJsonArray() || data.getAsJsonArray().size() > 64) {
            throw new IllegalArgumentException("Expected at most 64 command suggestions");
        }
        List<String> choices = new ArrayList<>();
        for (JsonElement entry : data.getAsJsonArray()) {
            if (!entry.isJsonPrimitive() || !entry.getAsJsonPrimitive().isString()) {
                throw new IllegalArgumentException("Expected command suggestion strings");
            }
            String value = entry.getAsString();
            if (value.isEmpty() || value.length() > 256 || value.chars().anyMatch(Character::isISOControl)) {
                throw new IllegalArgumentException("Invalid command suggestion");
            }
            choices.add(value);
        }
        game.call(callback, () -> {
            Completion completion = suggestions.remove(id);
            if (completion == null || completion.future().isDone()) return false;
            String remaining = completion.builder().getRemainingLowerCase();
            for (String choice : choices) {
                if (choice.toLowerCase(Locale.ROOT).startsWith(remaining)) completion.builder().suggest(choice);
            }
            return completion.future().complete(completion.builder().build());
        });
    }

    @Api
    public void execute(String command, ScriptFunction callback) throws ScriptException {
        game.runtime.server();
        checkCommand(command);
        game.call(callback, () -> execute(game.runtime.server().createCommandSourceStack(), command));
    }

    @Api
    public void executeAs(String player, String command, ScriptFunction callback) throws ScriptException {
        game.runtime.server();
        UUID id = UUID.fromString(player);
        checkCommand(command);
        game.call(callback, () -> execute(game.runtime.player(id).createCommandSourceStack(), command));
    }

    @Api
    public void hasPermission(String name, String player, ScriptFunction callback) throws ScriptException {
        game.runtime.server();
        ResourceLocation id = ScriptContentKind.BLOCK.id(game.packageName, name);
        ScriptCommandDefinition definition = game.contentOwner ? game.runtime.declaredCommand(id) : null;
        if (definition == null) throw new IllegalArgumentException("Command was not declared by this package: " + id);
        UUID uuid = UUID.fromString(player);
        game.call(callback, () -> definition.canUse(game.runtime.player(uuid).createCommandSourceStack()));
    }

    @Api
    public void tree(String root, int limit, ScriptFunction callback) throws ScriptException {
        checkTree(root, limit);
        game.call(callback, () -> tree(game.runtime.server().createCommandSourceStack(), root, limit));
    }

    @Api
    public void treeAs(String player, String root, int limit, ScriptFunction callback) throws ScriptException {
        checkTree(root, limit);
        UUID id = UUID.fromString(player);
        game.call(callback, () -> tree(game.runtime.player(id).createCommandSourceStack(), root, limit));
    }

    @Api
    public void send(String command, ScriptFunction callback) throws ScriptException {
        if (game.runtime.isServer()) throw new IllegalStateException("This operation requires a client script");
        String text = command.startsWith("/") ? command.substring(1) : command;
        checkCommand(text);
        game.call(callback, () -> ScriptGameClient.sendCommand(text));
    }

    private static void checkCommand(String command) {
        if (command.isBlank() || command.length() > 8192 || command.indexOf('\n') >= 0 || command.indexOf('\r') >= 0) {
            throw new IllegalArgumentException("Expected a single Minecraft command");
        }
    }

    private static void checkTree(String root, int limit) {
        if (root.length() > 129 || root.chars().anyMatch(Character::isWhitespace)) {
            throw new IllegalArgumentException("Expected a single command root or an empty string");
        }
        if (limit < 1 || limit > 1024) throw new IllegalArgumentException("Command tree limit must be 1–1024");
    }

    private static Map<String, Object> tree(CommandSourceStack source, String root, int limit) {
        CommandDispatcher<CommandSourceStack> dispatcher = source.getServer().getCommands().getDispatcher();
        Deque<CommandPath> pending = new ArrayDeque<>();
        if (root.isEmpty()) {
            addChildren(source, dispatcher.getRoot(), List.of(), pending);
        } else {
            CommandNode<CommandSourceStack> node = dispatcher.getRoot().getChild(root);
            if (node != null && node.canUse(source)) pending.add(new CommandPath(node, List.of(root)));
        }
        List<Map<String, Object>> nodes = new ArrayList<>();
        while (!pending.isEmpty() && nodes.size() < limit) {
            CommandPath current = pending.removeFirst();
            CommandNode<CommandSourceStack> node = current.node();
            CommandNode<CommandSourceStack> redirect = node.getRedirect();
            Map<String, Object> entry = new LinkedHashMap<>();
            entry.put("path", current.path());
            entry.put("type", node instanceof ArgumentCommandNode<?, ?> ? "argument" : "literal");
            entry.put("executable", node.getCommand() != null);
            entry.put("redirect", redirect == null ? null : List.copyOf(dispatcher.getPath(redirect)));
            nodes.add(entry);
            addChildren(source, node, current.path(), pending);
        }
        return Map.of("nodes", nodes, "truncated", !pending.isEmpty());
    }

    private static void addChildren(CommandSourceStack source, CommandNode<CommandSourceStack> node,
                                    List<String> path, Deque<CommandPath> pending) {
        List<CommandNode<CommandSourceStack>> children = new ArrayList<>(node.getChildren());
        children.sort(Comparator.comparing(CommandNode::getName));
        for (CommandNode<CommandSourceStack> child : children) {
            if (!child.canUse(source)) continue;
            List<String> next = new ArrayList<>(path);
            next.add(child.getName());
            pending.addLast(new CommandPath(child, next));
        }
    }

    private Map<String, Object> execute(CommandSourceStack source, String command) {
        CommandOutput output = new CommandOutput();
        CommandSourceStack captured = source.withSource(output).withCallback(output);
        source.getServer().getCommands().performPrefixedCommand(captured, command);
        Map<String, Object> result = Map.of("success", output.success, "result", output.result, "messages", List.copyOf(output.messages));
        String event = "command.result";
        if (game.runtime.listens(event)) {
            Map<String, Object> snapshot = sourceSnapshot(source);
            snapshot.putAll(result);
            snapshot.put("event", event);
            snapshot.put("command", command);
            snapshot.put("package", game.packageName);
            snapshot.put("origin", "script");
            game.runtime.emit(event, null, snapshot);
        }
        return result;
    }

    public static void registerRoot(RegisterCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("lattice_script")
                .then(Commands.argument("name", StringArgumentType.word())
                        .suggests((context, builder) -> {
                            ScriptGameRuntime runtime = runtime(context.getSource());
                            if (runtime != null) runtime.suggestCommands(context.getSource(), builder);
                            return builder.buildFuture();
                        })
                        .executes(context -> dispatch(context.getSource(), StringArgumentType.getString(context, "name"), ""))
                        .then(Commands.argument("arguments", StringArgumentType.greedyString())
                                .executes(context -> dispatch(context.getSource(), StringArgumentType.getString(context, "name"),
                                        StringArgumentType.getString(context, "arguments"))))));
    }

    static void install(CommandDispatcher<CommandSourceStack> dispatcher, ScriptCommandDefinition definition) {
        if (dispatcher.getRoot().getChild(definition.root()) != null) {
            LOGGER.error("Cannot install script command {} because /{} is already registered", definition.id(), definition.root());
            return;
        }
        LiteralArgumentBuilder<CommandSourceStack> root = Commands.literal(definition.root()).requires(definition::canUse);
        for (ScriptCommandDefinition.Route route : definition.routes()) {
            attachRoute(root, definition, route);
        }
        LiteralCommandNode<CommandSourceStack> installed = dispatcher.register(root);
        for (String alias : definition.aliases()) {
            if (dispatcher.getRoot().getChild(alias) != null) {
                LOGGER.warn("Cannot install alias /{} for {} because it is already registered", alias, definition.id());
                continue;
            }
            LiteralArgumentBuilder<CommandSourceStack> redirect = Commands.literal(alias).requires(definition::canUse).redirect(installed);
            if (installed.getCommand() != null) redirect.executes(installed.getCommand());
            dispatcher.register(redirect);
        }
    }

    private static void attachRoute(LiteralArgumentBuilder<CommandSourceStack> root, ScriptCommandDefinition definition,
                                    ScriptCommandDefinition.Route route) {
        List<String> path = route.path();
        LiteralArgumentBuilder<CommandSourceStack> terminal = path.isEmpty() ? root : Commands.literal(path.getLast());
        List<ScriptCommandDefinition.Parameter> parameters = route.parameters();
        if (parameters.isEmpty() || parameters.getFirst().optional()) {
            terminal.executes(context -> dispatchNative(definition, route, context, 0));
        }
        RequiredArgumentBuilder<CommandSourceStack, ?> next = null;
        for (int index = parameters.size() - 1; index >= 0; index--) {
            int count = index + 1;
            ScriptCommandDefinition.Parameter parameter = parameters.get(index);
            RequiredArgumentBuilder<CommandSourceStack, ?> node = Commands.argument(parameter.name(), parameter.argument());
            if (count == parameters.size() || parameters.get(count).optional()) {
                node.executes(context -> dispatchNative(definition, route, context, count));
            }
            node.suggests((context, builder) -> suggestNative(definition, route, parameter, context, builder));
            if (next != null) node.then(next);
            next = node;
        }
        if (next != null) terminal.then(next);
        if (!path.isEmpty()) {
            for (int index = path.size() - 2; index >= 0; index--) {
                terminal = Commands.literal(path.get(index)).then(terminal);
            }
            root.then(terminal);
        }
    }

    private static int dispatchNative(ScriptCommandDefinition definition, ScriptCommandDefinition.Route route,
                                      CommandContext<CommandSourceStack> context, int count) throws CommandSyntaxException {
        CommandSourceStack source = context.getSource();
        String name = definition.id().toString();
        Registration command = lookup(source, name);
        if (command == null || !definition.canUse(source)) throw UNAVAILABLE.create(name);
        Map<String, Object> values = new LinkedHashMap<>();
        for (int index = 0; index < count; index++) {
            ScriptCommandDefinition.Parameter parameter = route.parameters().get(index);
            values.put(parameter.name(), parameter.read(context));
        }
        String arguments = count == 0 ? "" : context.getNodes().stream()
                .filter(node -> node.getNode() instanceof ArgumentCommandNode<?, ?>).findFirst()
                .map(node -> context.getInput().substring(node.getRange().getStart(), context.getRange().getEnd())).orElse("");
        if (!command.owner().invoke(command, source, name, route.path(), arguments, values)) throw BUSY.create(name);
        return 1;
    }

    private static CompletableFuture<Suggestions> suggestNative(ScriptCommandDefinition definition,
            ScriptCommandDefinition.Route route, ScriptCommandDefinition.Parameter parameter, CommandContext<CommandSourceStack> context,
            SuggestionsBuilder builder) throws CommandSyntaxException {
        CommandSourceStack source = context.getSource();
        if (!definition.canUse(source)) return Suggestions.empty();
        String name = definition.id().toString();
        Registration command = lookup(source, name);
        if (command == null || command.suggest() == null) return parameter.argument().listSuggestions(context, builder);
        return command.owner().requestSuggestions(command.suggest(), name, route.path(), parameter.name(), source, builder);
    }

    private static @Nullable Registration lookup(CommandSourceStack source, String name) {
        ScriptGameRuntime runtime = runtime(source);
        return runtime == null ? null : runtime.command(name);
    }

    private static ScriptGameRuntime runtime(CommandSourceStack source) {
        return Lattice.getBean(ScriptingSystem.class).gameRuntime(source.getServer());
    }

    private static int dispatch(CommandSourceStack source, String name, String arguments) throws CommandSyntaxException {
        Registration command = lookup(source, name);
        if (command == null || !source.hasPermission(command.permission())) {
            throw UNAVAILABLE.create(name);
        }
        if (!command.owner().invoke(command, source, name, List.of(), arguments, Map.of())) throw BUSY.create(name);
        return 1;
    }

    private boolean invoke(Registration registration, CommandSourceStack source, String name, List<String> branch, String arguments,
                           Map<String, Object> values) {
        int tick = source.getServer().getTickCount();
        if (replies.size() >= 256) return false;
        UUID invocation = UUID.randomUUID();
        replies.put(invocation, new Reply(source, tick));
        Map<String, Object> event = sourceSnapshot(source);
        event.put("name", name);
        event.put("branch", branch);
        event.put("arguments", arguments);
        event.put("values", values);
        event.put("invocation", invocation.toString());
        if (game.events().enqueue(registration.callback(), event)) return true;
        replies.remove(invocation);
        return false;
    }

    private CompletableFuture<Suggestions> requestSuggestions(ScriptGame.Callback callback, String name,
                                                               List<String> branch, String parameter,
                                                               CommandSourceStack source, SuggestionsBuilder builder) {
        if (suggestions.size() >= 64) return Suggestions.empty();
        UUID invocation = UUID.randomUUID();
        CompletableFuture<Suggestions> future = new CompletableFuture<>();
        Completion completion = new Completion(builder, future);
        suggestions.put(invocation, completion);
        future.completeOnTimeout(NO_SUGGESTIONS, 1, TimeUnit.SECONDS)
                .whenComplete((result, error) -> suggestions.remove(invocation, completion));
        Map<String, Object> event = sourceSnapshot(source);
        event.put("name", name);
        event.put("branch", branch);
        event.put("parameter", parameter);
        event.put("input", builder.getInput());
        event.put("remaining", builder.getRemaining());
        event.put("invocation", invocation.toString());
        if (!game.events().enqueue(callback, event)) future.complete(NO_SUGGESTIONS);
        return future;
    }

    static Map<String, Object> sourceSnapshot(CommandSourceStack source) {
        Map<String, Object> event = new LinkedHashMap<>();
        event.put("source", source.getTextName());
        event.put("displayName", source.getDisplayName().getString());
        event.put("dimension", source.getLevel().dimension().location().toString());
        event.put("position", List.of(source.getPosition().x, source.getPosition().y, source.getPosition().z));
        event.put("rotation", List.of(source.getRotation().y, source.getRotation().x));
        int permission = 4;
        while (permission > 0 && !source.hasPermission(permission)) permission--;
        event.put("permission", permission);
        if (source.getEntity() != null) event.put("entity", source.getEntity().getStringUUID());
        if (source.isPlayer()) event.put("player", source.getEntity().getStringUUID());
        return event;
    }

    void expireReplies(int tick) {
        if (!replies.isEmpty()) replies.values().removeIf(reply -> tick - reply.tick() >= 600);
    }

    boolean isReady() { return game.isReady(); }

    void close() {
        registrations.forEach(game.runtime::unregisterCommand);
        registrations.clear();
        replies.clear();
        for (Completion completion : suggestions.values()) completion.future().complete(NO_SUGGESTIONS);
        suggestions.clear();
    }

    record Registration(ScriptCommands owner, int permission, boolean nativeCommand, ScriptGame.Callback callback,
                        @Nullable ScriptGame.Callback suggest) {
        void release() {
            callback.close();
            if (suggest != null) suggest.close();
        }
    }
    private record Reply(CommandSourceStack source, int tick) {}
    private record Completion(SuggestionsBuilder builder, CompletableFuture<Suggestions> future) {}
    private record CommandPath(CommandNode<CommandSourceStack> node, List<String> path) {}

    static final class CommandOutput implements CommandSource, CommandResultCallback {
        private final List<String> messages = new ArrayList<>();
        private boolean success;
        private int result;

        @Override public void sendSystemMessage(Component text) {
            if (messages.size() < 64) {
                String message = text.getString();
                messages.add(message.substring(0, Math.min(message.length(), 4096)));
            }
        }
        @Override public boolean acceptsSuccess() { return true; }
        @Override public boolean acceptsFailure() { return true; }
        @Override public boolean shouldInformAdmins() { return false; }

        @Override
        public void onResult(boolean successful, int value) {
            success |= successful;
            if (successful) result += value;
        }
    }
}
