package cn.kycraft.lattice.scripting.game;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.brigadier.arguments.ArgumentType;
import com.mojang.brigadier.arguments.BoolArgumentType;
import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.arguments.DimensionArgument;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.commands.arguments.ResourceLocationArgument;
import net.minecraft.commands.arguments.coordinates.BlockPosArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.neoforged.neoforge.server.permission.PermissionAPI;
import net.neoforged.neoforge.server.permission.nodes.PermissionNode;
import net.neoforged.neoforge.server.permission.nodes.PermissionTypes;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

record ScriptCommandDefinition(ResourceLocation id, String root, List<String> aliases, int permission,
                               boolean playerOnly, @Nullable PermissionNode<Boolean> permissionNode, List<Route> routes) {
    static ScriptCommandDefinition parse(ResourceLocation id, JsonObject json, Map<ResourceLocation, ScriptCommandArgument> arguments) {
        ScriptContentDefinitions.Options options = new ScriptContentDefinitions.Options(json);
        String root = root(options.string("root", id.toString()));
        int permission = options.integer("permission", 0, 0, 4);
        PermissionNode<Boolean> node = options.flag("permissionNode", false)
                ? new PermissionNode<>(id, PermissionTypes.BOOLEAN,
                        (player, uuid, context) -> player != null && player.hasPermissions(permission)) : null;
        ScriptCommandDefinition definition = new ScriptCommandDefinition(id, root,
                aliases(options.values().remove("aliases"), root), permission, options.flag("playerOnly", false),
                node, routes(id, options.values().remove("parameters"), options.values().remove("branches"), arguments));
        options.finish();
        return definition;
    }

    private static List<Route> routes(ResourceLocation id, @Nullable JsonElement main, @Nullable JsonElement branches,
                                      Map<ResourceLocation, ScriptCommandArgument> arguments) {
        List<Route> result = new ArrayList<>();
        if (main != null || branches == null) result.add(new Route(List.of(), parameters(id, main, arguments)));
        if (branches == null) return List.copyOf(result);
        if (!branches.isJsonArray() || branches.getAsJsonArray().isEmpty() || branches.getAsJsonArray().size() > 32) {
            throw new IllegalArgumentException("Expected between 1 and 32 command branches");
        }
        Set<List<String>> paths = new HashSet<>();
        for (JsonElement branch : branches.getAsJsonArray()) {
            if (!branch.isJsonObject()) throw new IllegalArgumentException("Expected a command branch object");
            ScriptContentDefinitions.Options options = new ScriptContentDefinitions.Options(branch.getAsJsonObject());
            JsonElement pathValue = options.values().remove("path");
            if (pathValue == null || !pathValue.isJsonArray() || pathValue.getAsJsonArray().isEmpty()
                    || pathValue.getAsJsonArray().size() > 8) {
                throw new IllegalArgumentException("Expected between 1 and 8 branch literals");
            }
            List<String> path = new ArrayList<>();
            for (JsonElement value : pathValue.getAsJsonArray()) {
                if (!value.isJsonPrimitive() || !value.getAsJsonPrimitive().isString()
                        || !value.getAsString().matches("[a-z0-9_][a-z0-9_.-]{0,63}")) {
                    throw new IllegalArgumentException("Invalid command branch literal");
                }
                path.add(value.getAsString());
            }
            if (!paths.add(path)) throw new IllegalArgumentException("Duplicate command branch: " + path);
            result.add(new Route(List.copyOf(path), parameters(id, options.values().remove("parameters"), arguments)));
            options.finish();
        }
        for (Route parent : result) {
            if (parent.parameters().isEmpty()) continue;
            int depth = parent.path().size();
            String firstParameter = parent.parameters().getFirst().name();
            for (Route child : result) {
                if (child.path().size() > depth && child.path().get(depth).equals(firstParameter)
                        && child.path().subList(0, depth).equals(parent.path())) {
                    throw new IllegalArgumentException("Command literal collides with a parameter: " + firstParameter);
                }
            }
        }
        return List.copyOf(result);
    }

    private static String root(String root) {
        if (!root.matches("[a-z0-9_][a-z0-9_.-]{0,63}(:[a-z0-9_][a-z0-9_.-]{0,63})?") || root.equals("lattice_script")) {
            throw new IllegalArgumentException("Invalid or reserved command root: " + root);
        }
        return root;
    }

    private static List<String> aliases(JsonElement value, String root) {
        if (value == null) return List.of();
        if (!value.isJsonArray() || value.getAsJsonArray().size() > 8) {
            throw new IllegalArgumentException("Expected at most 8 command aliases");
        }
        Set<String> names = new HashSet<>();
        names.add(root);
        List<String> aliases = new ArrayList<>();
        for (JsonElement entry : value.getAsJsonArray()) {
            if (!entry.isJsonPrimitive() || !entry.getAsJsonPrimitive().isString()) {
                throw new IllegalArgumentException("Expected a command alias string");
            }
            String name = root(entry.getAsString());
            if (!names.add(name)) throw new IllegalArgumentException("Duplicate command alias: " + name);
            aliases.add(name);
        }
        return List.copyOf(aliases);
    }

    private static List<Parameter> parameters(ResourceLocation command, @Nullable JsonElement value,
                                              Map<ResourceLocation, ScriptCommandArgument> arguments) {
        if (value == null) return List.of();
        if (!value.isJsonArray() || value.getAsJsonArray().size() > 16) {
            throw new IllegalArgumentException("Expected at most 16 command parameters");
        }
        Set<String> names = new HashSet<>();
        List<Parameter> result = new ArrayList<>();
        boolean requiresOptional = false;
        for (JsonElement entry : value.getAsJsonArray()) {
            if (!entry.isJsonObject()) throw new IllegalArgumentException("Expected a command parameter object");
            ScriptContentDefinitions.Options options = new ScriptContentDefinitions.Options(entry.getAsJsonObject());
            String name = options.string("name", "");
            if (!name.matches("[a-zA-Z_][a-zA-Z_0-9]{0,31}") || !names.add(name)) {
                throw new IllegalArgumentException("Invalid or duplicate command parameter: " + name);
            }
            ParameterType type = ParameterType.valueOf(options.string("type", "").toUpperCase(Locale.ROOT));
            boolean optional = options.flag("optional", false);
            if (requiresOptional && !optional) throw new IllegalArgumentException("Required parameters must precede optional parameters");
            if (type == ParameterType.GREEDY && result.size() + 1 < value.getAsJsonArray().size()) {
                throw new IllegalArgumentException("A greedy command parameter must be last");
            }
            ArgumentType<?> argument;
            if (type == ParameterType.CUSTOM) {
                ResourceLocation id = ScriptContentKind.BLOCK.id(command.getNamespace(), options.string("argument", ""));
                argument = arguments.get(id);
                if (argument == null) throw new IllegalArgumentException("Unknown custom command argument: " + id);
            } else {
                argument = type.argument(options);
            }
            options.finish();
            result.add(new Parameter(name, type, argument, optional));
            requiresOptional |= optional;
        }
        return List.copyOf(result);
    }

    boolean canUse(CommandSourceStack source) {
        ServerPlayer player = source.getPlayer();
        if (permissionNode != null && player != null && PermissionAPI.getActivePermissionHandler() != null) {
            return PermissionAPI.getPermission(player, permissionNode);
        }
        return source.hasPermission(permission) && (!playerOnly || source.isPlayer());
    }

    record Route(List<String> path, List<Parameter> parameters) {}

    record Parameter(String name, ParameterType type, ArgumentType<?> argument, boolean optional) {
        Object read(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
            return type.read(context, name);
        }
    }

    enum ParameterType {
        BOOL, INTEGER, DOUBLE, WORD, STRING, GREEDY, RESOURCE_ID, BLOCK_POS, DIMENSION, ENTITY, ENTITIES, PLAYER, PLAYERS, CUSTOM;

        ArgumentType<?> argument(ScriptContentDefinitions.Options options) {
            return switch (this) {
                case BOOL -> BoolArgumentType.bool();
                case INTEGER -> {
                    int minimum = options.integer("min", Integer.MIN_VALUE, Integer.MIN_VALUE, Integer.MAX_VALUE);
                    int maximum = options.integer("max", Integer.MAX_VALUE, Integer.MIN_VALUE, Integer.MAX_VALUE);
                    if (minimum > maximum) throw new IllegalArgumentException("Command parameter min exceeds max");
                    yield IntegerArgumentType.integer(minimum, maximum);
                }
                case DOUBLE -> {
                    double minimum = options.numberInRange("min", -Double.MAX_VALUE, -Double.MAX_VALUE, Double.MAX_VALUE);
                    double maximum = options.numberInRange("max", Double.MAX_VALUE, -Double.MAX_VALUE, Double.MAX_VALUE);
                    if (minimum > maximum) throw new IllegalArgumentException("Command parameter min exceeds max");
                    yield DoubleArgumentType.doubleArg(minimum, maximum);
                }
                case WORD -> StringArgumentType.word();
                case STRING -> StringArgumentType.string();
                case GREEDY -> StringArgumentType.greedyString();
                case RESOURCE_ID -> ResourceLocationArgument.id();
                case BLOCK_POS -> BlockPosArgument.blockPos();
                case DIMENSION -> DimensionArgument.dimension();
                case ENTITY -> EntityArgument.entity();
                case ENTITIES -> EntityArgument.entities();
                case PLAYER -> EntityArgument.player();
                case PLAYERS -> EntityArgument.players();
                case CUSTOM -> throw new IllegalArgumentException("Custom command argument requires a declared grammar");
            };
        }

        Object read(CommandContext<CommandSourceStack> context, String name) throws CommandSyntaxException {
            return switch (this) {
                case BOOL -> BoolArgumentType.getBool(context, name);
                case INTEGER -> IntegerArgumentType.getInteger(context, name);
                case DOUBLE -> DoubleArgumentType.getDouble(context, name);
                case WORD, STRING, GREEDY -> StringArgumentType.getString(context, name);
                case RESOURCE_ID -> ResourceLocationArgument.getId(context, name).toString();
                case BLOCK_POS -> {
                    BlockPos pos = BlockPosArgument.getBlockPos(context, name);
                    yield List.of(pos.getX(), pos.getY(), pos.getZ());
                }
                case DIMENSION -> DimensionArgument.getDimension(context, name).dimension().location().toString();
                case ENTITY -> EntityArgument.getEntity(context, name).getStringUUID();
                case ENTITIES -> EntityArgument.getEntities(context, name).stream().limit(256).map(Entity::getStringUUID).toList();
                case PLAYER -> EntityArgument.getPlayer(context, name).getStringUUID();
                case PLAYERS -> EntityArgument.getPlayers(context, name).stream().limit(256).map(Entity::getStringUUID).toList();
                case CUSTOM -> context.getArgument(name, ScriptCommandArgument.Value.class).fields();
            };
        }
    }
}
