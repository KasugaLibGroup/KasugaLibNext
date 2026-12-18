package cn.kycraft.lattice.scripting.game;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.brigadier.StringReader;
import com.mojang.brigadier.arguments.ArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.exceptions.DynamicCommandExceptionType;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import net.minecraft.commands.CommandBuildContext;
import net.minecraft.commands.synchronization.ArgumentTypeInfo;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.regex.Pattern;

/** An immutable grammar that parses and suggests on either Brigadier side without calling the script runtime. */
final class ScriptCommandArgument implements ArgumentType<ScriptCommandArgument.Value> {
    static final ResourceLocation ID = ResourceLocation.fromNamespaceAndPath("lattice", "script_argument");
    private static final int MAX_TOKEN_LENGTH = 256;
    private static final int MAX_DEFINITION_LENGTH = 16_384;
    private static final Pattern WORD = Pattern.compile("[a-zA-Z0-9_.-]+");
    private static final Pattern INTEGER = Pattern.compile("[+-]?[0-9]+");
    private static final DynamicCommandExceptionType INVALID = new DynamicCommandExceptionType(
            field -> Component.literal("Invalid command argument field: " + field));

    private final String definition;
    private final char separator;
    private final List<Field> fields;

    private ScriptCommandArgument(String definition, char separator, List<Field> fields) {
        this.definition = definition;
        this.separator = separator;
        this.fields = fields;
    }

    static ScriptCommandArgument compile(JsonObject definition) {
        String encoded = definition.toString();
        if (encoded.length() > MAX_DEFINITION_LENGTH) throw new IllegalArgumentException("Command argument definition is too large");
        ScriptContentDefinitions.Options options = new ScriptContentDefinitions.Options(definition.deepCopy());
        String separator = options.string("separator", ",");
        if (separator.length() != 1 || ",:|/+@#".indexOf(separator.charAt(0)) < 0) {
            throw new IllegalArgumentException("Expected one command argument separator from ,:|/+@#");
        }
        JsonElement entries = options.values().remove("fields");
        if (entries == null || !entries.isJsonArray() || entries.getAsJsonArray().isEmpty()
                || entries.getAsJsonArray().size() > 8) {
            throw new IllegalArgumentException("Expected 1 to 8 custom command argument fields");
        }
        List<Field> fields = new ArrayList<>();
        Set<String> names = new LinkedHashSet<>();
        for (JsonElement entry : entries.getAsJsonArray()) {
            if (!entry.isJsonObject()) throw new IllegalArgumentException("Expected a command argument field object");
            Field field = field(new ScriptContentDefinitions.Options(entry.getAsJsonObject()), separator.charAt(0));
            if (!names.add(field.name())) throw new IllegalArgumentException("Duplicate command argument field: " + field.name());
            fields.add(field);
        }
        options.finish();
        return new ScriptCommandArgument(encoded, separator.charAt(0), List.copyOf(fields));
    }

    private static Field field(ScriptContentDefinitions.Options options, char separator) {
        String name = options.string("name", "");
        if (!name.matches("[a-zA-Z_][a-zA-Z_0-9]{0,31}")) throw new IllegalArgumentException("Invalid command argument field: " + name);
        Kind kind = switch (options.string("type", "")) {
            case "word" -> Kind.WORD;
            case "id" -> Kind.ID;
            case "bool" -> Kind.BOOL;
            case "integer" -> Kind.INTEGER;
            case "choice" -> Kind.CHOICE;
            default -> throw new IllegalArgumentException("Unknown command argument field type: " + name);
        };
        int min = Integer.MIN_VALUE;
        int max = Integer.MAX_VALUE;
        if (kind == Kind.INTEGER) {
            min = options.integer("min", min, min, max);
            max = options.integer("max", max, Integer.MIN_VALUE, max);
            if (min > max) throw new IllegalArgumentException("Command argument minimum exceeds maximum: " + name);
        }
        List<String> choices = switch (kind) {
            case CHOICE -> choices(options.values().remove("values"), separator);
            case BOOL -> List.of("false", "true");
            default -> List.of();
        };
        options.finish();
        return new Field(name, kind, choices, min, max);
    }

    private static List<String> choices(JsonElement entries, char separator) {
        if (entries == null || !entries.isJsonArray() || entries.getAsJsonArray().isEmpty()
                || entries.getAsJsonArray().size() > 64) {
            throw new IllegalArgumentException("Expected 1 to 64 custom command argument choices");
        }
        Set<String> choices = new LinkedHashSet<>();
        for (JsonElement entry : entries.getAsJsonArray()) {
            if (!entry.isJsonPrimitive() || !entry.getAsJsonPrimitive().isString()) {
                throw new IllegalArgumentException("Expected a command argument choice string");
            }
            String choice = entry.getAsString();
            if (choice.isEmpty() || choice.length() > 64 || choice.indexOf(separator) >= 0
                    || choice.chars().anyMatch(c -> Character.isWhitespace(c) || Character.isISOControl(c))
                    || !choices.add(choice)) {
                throw new IllegalArgumentException("Invalid or duplicate command argument choice: " + choice);
            }
        }
        return List.copyOf(choices);
    }

    @Override
    public Value parse(StringReader reader) throws CommandSyntaxException {
        int start = reader.getCursor();
        while (reader.canRead() && !Character.isWhitespace(reader.peek()) && reader.getCursor() - start < MAX_TOKEN_LENGTH) {
            reader.skip();
        }
        int end = reader.getCursor();
        if (reader.canRead() && !Character.isWhitespace(reader.peek())) {
            reader.setCursor(start);
            throw INVALID.createWithContext(reader, "input exceeds " + MAX_TOKEN_LENGTH + " characters");
        }
        Map<String, Object> values = new LinkedHashMap<>();
        String source = reader.getString();
        for (int index = 0; index < fields.size(); index++) {
            Field field = fields.get(index);
            boolean last = index == fields.size() - 1;
            int delimiter = source.indexOf(separator, start);
            boolean hasSeparator = delimiter >= 0 && delimiter < end;
            int next = hasSeparator ? delimiter : end;
            Object value = field.read(source.substring(start, next));
            if (value == null || hasSeparator == last) {
                reader.setCursor(start);
                throw INVALID.createWithContext(reader, field.name());
            }
            values.put(field.name(), value);
            start = next + 1;
        }
        return new Value(Map.copyOf(values));
    }

    @Override
    public <S> CompletableFuture<Suggestions> listSuggestions(CommandContext<S> context, SuggestionsBuilder builder) {
        String input = builder.getRemaining();
        if (input.length() >= MAX_TOKEN_LENGTH) return builder.buildFuture();
        int start = 0;
        for (Field field : fields) {
            int end = input.indexOf(separator, start);
            if (end < 0) {
                String remaining = input.substring(start);
                for (String choice : field.choices()) {
                    if (choice.startsWith(remaining)) builder.suggest(input.substring(0, start) + choice);
                }
                break;
            }
            if (field.read(input.substring(start, end)) == null) break;
            start = end + 1;
        }
        return builder.buildFuture();
    }

    private enum Kind { WORD, ID, BOOL, INTEGER, CHOICE }

    private record Field(String name, Kind kind, List<String> choices, int min, int max) {
        Object read(String text) {
            if (text.isEmpty()) return null;
            return switch (kind) {
                case WORD -> WORD.matcher(text).matches() ? text : null;
                case ID -> {
                    ResourceLocation id = ResourceLocation.tryParse(text);
                    yield id == null || id.getPath().isEmpty() ? null : id.toString();
                }
                case BOOL -> choices.contains(text) ? Boolean.valueOf(text) : null;
                case CHOICE -> choices.contains(text) ? text : null;
                case INTEGER -> readInteger(text);
            };
        }

        private Integer readInteger(String text) {
            if (!INTEGER.matcher(text).matches()) return null;
            try {
                int value = Integer.parseInt(text);
                return value >= min && value <= max ? value : null;
            } catch (NumberFormatException overflow) {
                return null;
            }
        }
    }

    record Value(Map<String, Object> fields) {}

    static final class Info implements ArgumentTypeInfo<ScriptCommandArgument, Info.Template> {
        @Override public void serializeToNetwork(Template template, FriendlyByteBuf buffer) {
            buffer.writeUtf(template.argument().definition, MAX_DEFINITION_LENGTH);
        }

        @Override public Template deserializeFromNetwork(FriendlyByteBuf buffer) {
            return new Template(compile(JsonParser.parseString(buffer.readUtf(MAX_DEFINITION_LENGTH)).getAsJsonObject()));
        }

        @Override public void serializeToJson(Template template, JsonObject json) {
            json.add("grammar", JsonParser.parseString(template.argument().definition));
        }

        @Override public Template unpack(ScriptCommandArgument argument) { return new Template(argument); }

        record Template(ScriptCommandArgument argument) implements ArgumentTypeInfo.Template<ScriptCommandArgument> {
            @Override public ScriptCommandArgument instantiate(CommandBuildContext context) { return argument; }
            @Override public Info type() { return INFO; }
        }
    }

    static final Info INFO = new Info();
}
