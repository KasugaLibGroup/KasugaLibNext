package cn.kycraft.lattice.scripting.game;

import com.google.gson.JsonElement;
import com.mojang.brigadier.StringReader;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.GameRules;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.TreeMap;

final class ScriptGameRules {
    private record Rule<T extends GameRules.Value<T>>(GameRules.Key<T> key, GameRules.Type<T> type) {}
    private static final Map<String, Rule<?>> RULES = discover();

    private ScriptGameRules() {}

    static Map<String, Object> snapshot(GameRules rules) {
        Map<String, Object> values = new LinkedHashMap<>();
        for (Map.Entry<String, Rule<?>> entry : RULES.entrySet()) {
            GameRules.Value<?> value = rules.getRule(entry.getValue().key());
            if (value instanceof GameRules.BooleanValue bool) values.put(entry.getKey(), bool.get());
            if (value instanceof GameRules.IntegerValue number) values.put(entry.getKey(), number.get());
        }
        return values;
    }

    static boolean set(MinecraftServer server, String name, JsonElement input) {
        Rule<?> rule = RULES.get(name);
        if (rule == null) throw new IllegalArgumentException("Unknown game rule: " + name);
        if (!input.isJsonPrimitive()) throw new IllegalArgumentException("Game rule values must be boolean or integer");
        GameRules.Value<?> value = server.getGameRules().getRule(rule.key());
        if (value instanceof GameRules.BooleanValue bool && input.getAsJsonPrimitive().isBoolean()) {
            boolean previous = bool.get();
            bool.set(input.getAsBoolean(), server);
            return bool.get() != previous;
        }
        if (value instanceof GameRules.IntegerValue number && input.getAsJsonPrimitive().isNumber()) {
            double numeric = input.getAsDouble();
            if (!Double.isFinite(numeric) || numeric != Math.rint(numeric) || numeric < Integer.MIN_VALUE || numeric > Integer.MAX_VALUE) {
                throw new IllegalArgumentException("Expected an integer game rule value");
            }
            int requested = (int) numeric;
            try {
                rule.type().createArgument("value").getType().parse(new StringReader(Integer.toString(requested)));
            } catch (CommandSyntaxException invalid) {
                throw new IllegalArgumentException(invalid.getMessage(), invalid);
            }
            int previous = number.get();
            number.set(requested, server);
            return number.get() != previous;
        }
        throw new IllegalArgumentException("Game rule value has the wrong type: " + name);
    }

    private static Map<String, Rule<?>> discover() {
        Map<String, Rule<?>> rules = new TreeMap<>();
        GameRules.visitGameRuleTypes(new GameRules.GameRuleTypeVisitor() {
            @Override
            public <T extends GameRules.Value<T>> void visit(GameRules.Key<T> key, GameRules.Type<T> type) {
                rules.put(key.getId(), new Rule<>(key, type));
            }
        });
        return rules;
    }
}
