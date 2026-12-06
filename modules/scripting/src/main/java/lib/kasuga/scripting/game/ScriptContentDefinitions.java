package lib.kasuga.scripting.game;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import lib.kasuga.rendering.models.uml.dynamic.fsm.Id;
import lib.kasuga.registration.data_driven.state.StatePropertySet;
import lib.kasuga.registration.minecraft.block.shape.BlockShapePlan;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.effect.MobEffectCategory;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.UseAnim;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.Property;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.ToIntFunction;

final class ScriptContentDefinitions {
    private ScriptContentDefinitions() {}

    record Block(float hardness, float resistance, ToIntFunction<BlockState> light, boolean noCollision,
                 boolean noOcclusion, boolean requiresCorrectTool, boolean randomTicks, int tickInterval,
                 boolean item, StatePropertySet states, Placement placement, Redstone redstone,
                 @Nullable Inventory inventory, BlockShapePlan shapes, boolean waterloggable, @Nullable ModelBinding model) {
        static Block parse(JsonObject json) {
            Options options = new Options(json);
            JsonElement declaredStates = options.values.remove("stateProperties");
            StatePropertySet states = declaredStates == null ? StatePropertySet.empty() : StatePropertySet.parse(declaredStates);
            Block definition = new Block(options.number("hardness", 1.5F, -1, Float.MAX_VALUE),
                    options.number("resistance", 6, 0, Float.MAX_VALUE), level(options.values.remove("light"), states, "light"),
                    options.flag("noCollision", false), options.flag("noOcclusion", false),
                    options.flag("requiresCorrectTool", false), options.flag("randomTicks", false),
                    options.integer("tickInterval", 0, 0, Integer.MAX_VALUE), options.flag("item", true), states,
                    Placement.parse(options.string("placement", "default"), states),
                    Redstone.parse(options.values.remove("redstone"), states),
                    Inventory.parse(options.values.remove("inventory")),
                    ScriptBlockShapes.compile(options.values.remove("shapes"), options.values.remove("shapeOverrides"), states),
                    options.flag("waterloggable", false), ModelBinding.parse(options.values.remove("model"), "scale"));
            if (definition.hardness < 0 && definition.hardness != -1) {
                throw new IllegalArgumentException("hardness must be nonnegative or -1");
            }
            if (definition.waterloggable && states.properties().stream().noneMatch(property -> property == BlockStateProperties.WATERLOGGED)) {
                throw new IllegalArgumentException("waterloggable requires the vanilla WATERLOGGED state property");
            }
            options.finish();
            return definition;
        }

        BlockBehaviour.Properties apply(BlockBehaviour.Properties properties) {
            properties.strength(hardness, resistance).lightLevel(light);
            if (noCollision) properties.noCollission();
            if (noOcclusion) properties.noOcclusion();
            if (requiresCorrectTool) properties.requiresCorrectToolForDrops();
            if (randomTicks) properties.randomTicks();
            return properties;
        }
    }

    record Inventory(int rows, String title, boolean openOnUse) {
        static @Nullable Inventory parse(@Nullable JsonElement json) {
            if (json == null) return null;
            if (!json.isJsonObject()) throw new IllegalArgumentException("Expected object for block inventory");
            Options options = new Options(json.getAsJsonObject());
            Inventory inventory = new Inventory(options.integer("rows", 3, 1, 6), options.string("title", ""),
                    options.flag("openOnUse", true));
            if (inventory.title.length() > 256) throw new IllegalArgumentException("Inventory title is too long");
            options.finish();
            return inventory;
        }
    }

    enum Placement {
        DEFAULT(null), HORIZONTAL_FACING(BlockStateProperties.HORIZONTAL_FACING),
        CLICKED_FACE(BlockStateProperties.FACING), CLICKED_AXIS(BlockStateProperties.AXIS);

        private final @Nullable Property<?> property;

        Placement(@Nullable Property<?> property) { this.property = property; }

        static Placement parse(String value, StatePropertySet states) {
            Placement behavior = switch (value) {
                case "default" -> DEFAULT;
                case "horizontal_facing" -> HORIZONTAL_FACING;
                case "clicked_face" -> CLICKED_FACE;
                case "clicked_axis" -> CLICKED_AXIS;
                default -> throw new IllegalArgumentException("Unknown block placement behavior: " + value);
            };
            if (behavior.property != null && !states.properties().contains(behavior.property)) {
                throw new IllegalArgumentException("Block placement " + value + " requires vanilla property " + behavior.property);
            }
            return behavior;
        }

        BlockState place(BlockState state, BlockPlaceContext context) {
            return switch (this) {
                case DEFAULT -> state;
                case HORIZONTAL_FACING -> state.setValue(BlockStateProperties.HORIZONTAL_FACING, context.getHorizontalDirection().getOpposite());
                case CLICKED_FACE -> state.setValue(BlockStateProperties.FACING, context.getClickedFace());
                case CLICKED_AXIS -> state.setValue(BlockStateProperties.AXIS, context.getClickedFace().getAxis());
            };
        }

        BlockState rotate(BlockState state, Rotation rotation) {
            return switch (this) {
                case DEFAULT -> state;
                case HORIZONTAL_FACING -> state.setValue(BlockStateProperties.HORIZONTAL_FACING,
                        rotation.rotate(state.getValue(BlockStateProperties.HORIZONTAL_FACING)));
                case CLICKED_FACE -> state.setValue(BlockStateProperties.FACING, rotation.rotate(state.getValue(BlockStateProperties.FACING)));
                case CLICKED_AXIS -> state.setValue(BlockStateProperties.AXIS, rotation.rotate(
                        Direction.get(Direction.AxisDirection.POSITIVE, state.getValue(BlockStateProperties.AXIS))).getAxis());
            };
        }

        BlockState mirror(BlockState state, Mirror mirror) {
            return switch (this) {
                case DEFAULT, CLICKED_AXIS -> state;
                case HORIZONTAL_FACING -> state.setValue(BlockStateProperties.HORIZONTAL_FACING,
                        mirror.mirror(state.getValue(BlockStateProperties.HORIZONTAL_FACING)));
                case CLICKED_FACE -> state.setValue(BlockStateProperties.FACING, mirror.mirror(state.getValue(BlockStateProperties.FACING)));
            };
        }
    }

    record Redstone(@Nullable ToIntFunction<BlockState> signal, @Nullable ToIntFunction<BlockState> directSignal,
                    @Nullable ToIntFunction<BlockState> comparator, Set<Direction> faces) {
        private static final Set<Direction> ALL_FACES = Set.copyOf(EnumSet.allOf(Direction.class));
        private static final Redstone NONE = new Redstone(null, null, null, ALL_FACES);

        static Redstone parse(@Nullable JsonElement json, StatePropertySet states) {
            if (json == null) return NONE;
            if (!json.isJsonObject()) throw new IllegalArgumentException("Expected object for redstone");
            Options options = new Options(json.getAsJsonObject());
            JsonElement signal = options.values.remove("signal");
            JsonElement directSignal = options.values.remove("directSignal");
            JsonElement comparator = options.values.remove("comparator");
            Set<Direction> faces = faces(options.values.remove("faces"));
            options.finish();
            return new Redstone(signal == null ? null : level(signal, states, "redstone.signal"),
                    directSignal == null ? null : level(directSignal, states, "redstone.directSignal"),
                    comparator == null ? null : level(comparator, states, "redstone.comparator"), faces);
        }

        private static Set<Direction> faces(@Nullable JsonElement json) {
            if (json == null) return ALL_FACES;
            if (!json.isJsonArray()) throw new IllegalArgumentException("Expected array for redstone.faces");
            Set<Direction> faces = EnumSet.noneOf(Direction.class);
            for (JsonElement entry : json.getAsJsonArray()) {
                Direction face = entry.isJsonPrimitive() && entry.getAsJsonPrimitive().isString()
                        ? Direction.byName(entry.getAsString()) : null;
                if (face == null || !face.getName().equals(entry.getAsString()) || !faces.add(face)) {
                    throw new IllegalArgumentException("Expected distinct block faces in redstone.faces: " + entry);
                }
            }
            return Set.copyOf(faces);
        }

        boolean emitsSignal() { return !faces.isEmpty() && (signal != null || directSignal != null); }

        int weak(BlockState state, Direction face) {
            if (!faces.contains(face)) return 0;
            return signal == null ? directStrength(state) : signal.applyAsInt(state);
        }

        int direct(BlockState state, Direction face) {
            return faces.contains(face) ? directStrength(state) : 0;
        }

        int directStrength(BlockState state) { return directSignal == null ? 0 : directSignal.applyAsInt(state); }

        int analog(BlockState state) { return comparator == null ? 0 : comparator.applyAsInt(state); }
    }

    private static ToIntFunction<BlockState> level(@Nullable JsonElement value, StatePropertySet states, String name) {
        if (value == null) return state -> 0;
        if (value.isJsonPrimitive() && value.getAsJsonPrimitive().isNumber()) {
            double strength = value.getAsDouble();
            if (strength >= 0 && strength <= 15 && strength == Math.rint(strength)) return state -> (int) strength;
        }
        if (value.isJsonPrimitive() && value.getAsJsonPrimitive().isString()) {
            for (Property<?> property : states.properties()) {
                if (!property.getName().equals(value.getAsString())) continue;
                if (property.getValueClass() == Boolean.class) {
                    return state -> Boolean.TRUE.equals(state.getValue(property)) ? 15 : 0;
                }
                if (property.getValueClass() == Integer.class
                        && property.getPossibleValues().stream().allMatch(level -> level instanceof Integer i && i >= 0 && i <= 15)) {
                    return state -> (Integer) state.getValue(property);
                }
                break;
            }
        }
        throw new IllegalArgumentException(name + " requires an integer in [0, 15] or a boolean or [0, 15] integer state property");
    }

    record Entity(float width, float height, float health, float speed, float followRange, float attackDamage,
                  int trackingRange, boolean fireImmune, ResourceLocation displayItem, float displayScale,
                  @Nullable ModelBinding model, ScriptMobGoals ai) {
        static Entity parse(JsonObject json) {
            Options options = new Options(json);
            Entity definition = new Entity(options.number("width", 0.6F, 0.01F, 32),
                    options.number("height", 1.0F, 0.01F, 32), options.number("health", 20, 1, 1024),
                    options.number("speed", 0.25F, 0, 16), options.number("followRange", 16, 0, 2048),
                    options.number("attackDamage", 2, 0, 2048), options.integer("trackingRange", 8, 1, 32),
                    options.flag("fireImmune", false),
                    GameData.id(options.string("displayItem", "minecraft:armor_stand")),
                    options.number("displayScale", 1, 0.01F, 32),
                    ModelBinding.parse(options.values.remove("model"), "scale"),
                    ScriptMobGoals.parse(options.values.remove("goals"), options.values.remove("targetGoals")));
            options.finish();
            return definition;
        }
    }

    record ModelBinding(ResourceLocation id, @Nullable String member, float scale, @Nullable Id stateMachine) {
        static @Nullable ModelBinding parse(@Nullable JsonElement value, String scaleProperty) {
            if (value == null) return null;
            if (!value.isJsonObject()) throw new IllegalArgumentException("Expected a model binding object");
            Options options = new Options(value.getAsJsonObject());
            String resource = options.string("id", "");
            if (resource.isEmpty()) throw new IllegalArgumentException("Model binding requires an id");
            ResourceLocation id = GameData.id(resource);
            String member = options.string("member", "");
            if (member.length() > 256) throw new IllegalArgumentException("Model member is too long");
            float scale = options.number(scaleProperty, 1, 0.01F, 32);
            String machine = options.string("stateMachine", "");
            if (!machine.isEmpty() && scaleProperty.equals("guiScale")) {
                throw new IllegalArgumentException("State machines bind to block and entity models");
            }
            options.finish();
            return new ModelBinding(id, member.isEmpty() ? null : member, scale, machine.isEmpty() ? null : Id.parse(machine));
        }
    }

    record Effect(MobEffectCategory category, int color, int tickInterval, List<EffectModifier> modifiers) {
        static Effect parse(JsonObject json) {
            Options options = new Options(json);
            MobEffectCategory category = switch (options.string("category", "neutral")) {
                case "beneficial" -> MobEffectCategory.BENEFICIAL;
                case "harmful" -> MobEffectCategory.HARMFUL;
                case "neutral" -> MobEffectCategory.NEUTRAL;
                default -> throw new IllegalArgumentException("Unknown status effect category");
            };
            Effect effect = new Effect(category, options.integer("color", 0xffffff, 0, 0xffffff),
                    options.integer("tickInterval", 0, 0, Integer.MAX_VALUE - 1),
                    EffectModifier.parseAll(options.values.remove("attributeModifiers")));
            options.finish();
            return effect;
        }
    }

    record EffectModifier(ResourceLocation attribute, AttributeModifier.Operation operation, double amount) {
        static List<EffectModifier> parseAll(@Nullable JsonElement value) {
            if (value == null) return List.of();
            if (!value.isJsonObject()) throw new IllegalArgumentException("Expected an object of effect attribute modifiers");
            List<EffectModifier> modifiers = new ArrayList<>();
            Set<ResourceLocation> attributes = new HashSet<>();
            for (Map.Entry<String, JsonElement> entry : value.getAsJsonObject().entrySet()) {
                if (!entry.getValue().isJsonObject()) throw new IllegalArgumentException("Expected an effect attribute modifier");
                ResourceLocation attribute = GameData.id(entry.getKey());
                if (!attributes.add(attribute)) throw new IllegalArgumentException("Duplicate effect attribute modifier: " + attribute);
                Options options = new Options(entry.getValue().getAsJsonObject());
                AttributeModifier.Operation operation = switch (options.string("operation", "add_value")) {
                    case "add_value" -> AttributeModifier.Operation.ADD_VALUE;
                    case "add_multiplied_base" -> AttributeModifier.Operation.ADD_MULTIPLIED_BASE;
                    case "add_multiplied_total" -> AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL;
                    default -> throw new IllegalArgumentException("Unknown effect attribute modifier operation");
                };
                double limit = Double.MAX_VALUE / 256;
                double amount = options.numberInRange("amount", Double.NaN, -limit, limit);
                if (Double.isNaN(amount)) throw new IllegalArgumentException("Effect attribute modifier amount is required");
                options.finish();
                modifiers.add(new EffectModifier(attribute, operation, amount));
            }
            return List.copyOf(modifiers);
        }
    }

    record ItemType(int maxStackSize, int durability, boolean fireResistant, @Nullable FoodProperties food,
                    @Nullable ItemUse use, Map<ResourceLocation, JsonElement> components, @Nullable ModelBinding model, boolean document) {
        static ItemType parse(JsonObject json) {
            Options options = new Options(json);
            int durability = options.integer("durability", 0, 0, Integer.MAX_VALUE);
            int maxStackSize = options.integer("maxStackSize", durability == 0 ? 64 : 1, 1, 99);
            if (durability > 0 && maxStackSize != 1) {
                throw new IllegalArgumentException("Damageable items require maxStackSize 1");
            }
            ItemType definition = new ItemType(maxStackSize, durability, options.flag("fireResistant", false),
                    food(options.values.remove("food")), ItemUse.parse(options.values.remove("use")),
                    components(options.values.remove("components")), ModelBinding.parse(options.values.remove("model"), "guiScale"),
                    options.flag("document", false));
            if (definition.document() && (definition.use() != null || definition.food() != null || definition.model() != null)) {
                throw new IllegalArgumentException("Document items use their document renderer and cannot declare food or use");
            }
            options.finish();
            return definition;
        }

        private static Map<ResourceLocation, JsonElement> components(@Nullable JsonElement value) {
            if (value == null) return Map.of();
            if (!value.isJsonObject() || value.getAsJsonObject().size() > 64) {
                throw new IllegalArgumentException("Expected up to 64 item data components");
            }
            Map<ResourceLocation, JsonElement> values = new LinkedHashMap<>();
            for (Map.Entry<String, JsonElement> entry : value.getAsJsonObject().entrySet()) {
                ResourceLocation id = GameData.id(entry.getKey());
                if (values.putIfAbsent(id, entry.getValue()) != null) {
                    throw new IllegalArgumentException("Duplicate item data component: " + id);
                }
            }
            return Map.copyOf(values);
        }

        @Nullable
        private static FoodProperties food(@Nullable JsonElement value) {
            if (value == null) return null;
            if (!value.isJsonObject()) throw new IllegalArgumentException("Expected object for food");
            Options options = new Options(value.getAsJsonObject());
            FoodProperties.Builder builder = new FoodProperties.Builder()
                    .nutrition(options.integer("nutrition", 0, 0, 20))
                    .saturationModifier(options.number("saturationModifier", 0, 0, 1));
            if (options.flag("alwaysEdible", false)) builder.alwaysEdible();
            if (options.flag("fast", false)) builder.fast();
            options.finish();
            return builder.build();
        }

        Item.Properties apply(Item.Properties properties) {
            properties.stacksTo(maxStackSize);
            if (durability > 0) properties.durability(durability);
            if (fireResistant) properties.fireResistant();
            if (food != null) properties.food(food);
            ScriptItemComponents.defaults(properties, components);
            return properties;
        }
    }

    record ItemUse(UseAnim animation, int duration) {
        static @Nullable ItemUse parse(@Nullable JsonElement value) {
            if (value == null) return null;
            if (!value.isJsonObject()) throw new IllegalArgumentException("Expected object for sustained item use");
            Options options = new Options(value.getAsJsonObject());
            UseAnim animation = UseAnim.valueOf(options.string("animation", "none").toUpperCase(Locale.ROOT));
            ItemUse use = new ItemUse(animation, options.integer("duration", 32, 1, 72_000));
            options.finish();
            return use;
        }
    }

    record Options(JsonObject values) {
        boolean flag(String key, boolean fallback) {
            JsonElement value = values.remove(key);
            if (value == null) return fallback;
            if (!value.isJsonPrimitive() || !value.getAsJsonPrimitive().isBoolean()) {
                throw new IllegalArgumentException("Expected boolean for " + key);
            }
            return value.getAsBoolean();
        }

        String string(String key, String fallback) {
            JsonElement value = values.remove(key);
            if (value == null) return fallback;
            if (!value.isJsonPrimitive() || !value.getAsJsonPrimitive().isString()) {
                throw new IllegalArgumentException("Expected string for " + key);
            }
            return value.getAsString();
        }

        int integer(String key, int fallback, int minimum, int maximum) {
            double value = numberInRange(key, fallback, minimum, maximum);
            if (value != Math.rint(value)) throw new IllegalArgumentException("Expected integer for " + key);
            return (int) value;
        }

        float number(String key, float fallback, float minimum, float maximum) {
            return (float) numberInRange(key, fallback, minimum, maximum);
        }

        double numberInRange(String key, double fallback, double minimum, double maximum) {
            JsonElement value = values.remove(key);
            if (value == null) return fallback;
            if (!value.isJsonPrimitive() || !value.getAsJsonPrimitive().isNumber()) {
                throw new IllegalArgumentException("Expected number for " + key);
            }
            double number = value.getAsDouble();
            if (!Double.isFinite(number) || number < minimum || number > maximum) {
                throw new IllegalArgumentException(key + " must be in [" + minimum + ", " + maximum + "]");
            }
            return number;
        }

        void finish() {
            if (!values.isEmpty()) throw new IllegalArgumentException("Unknown content options: " + values.keySet());
        }
    }
}
