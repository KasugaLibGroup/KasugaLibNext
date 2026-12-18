package cn.kycraft.lattice.scripting.game;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import cn.kycraft.lattice.geometry.Box;
import cn.kycraft.lattice.geometry.Shape;
import cn.kycraft.lattice.registration.data_driven.state.StatePropertySet;
import cn.kycraft.lattice.registration.minecraft.block.shape.BlockShapePlan;
import cn.kycraft.lattice.registration.minecraft.block.shape.BlockStateKey;
import cn.kycraft.lattice.registration.minecraft.block.shape.BlockStateShapeBinding;
import cn.kycraft.lattice.registration.minecraft.block.shape.ShapeSelection;
import cn.kycraft.lattice.registration.minecraft.block.shape.ShapeSlot;
import net.minecraft.world.level.block.state.properties.Property;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

final class ScriptBlockShapes {
    private ScriptBlockShapes() {}

    private record Variant(Map<String, String> when, Map<ShapeSlot, ShapeSelection> shapes) {}

    static BlockShapePlan compile(@Nullable JsonElement shapes, @Nullable JsonElement variants, StatePropertySet states) {
        Map<ShapeSlot, ShapeSelection> base = shapes == null ? Map.of() : selections(shapes);
        List<Property<?>> properties = states.properties();
        List<Variant> overrides = new ArrayList<>();
        if (variants != null) {
            if (!variants.isJsonArray() || variants.getAsJsonArray().size() > 64) {
                throw new IllegalArgumentException("Expected at most 64 shapeOverrides");
            }
            for (JsonElement override : variants.getAsJsonArray()) {
                if (!override.isJsonObject()) throw new IllegalArgumentException("Expected a shape override object");
                ScriptContentDefinitions.Options fields = new ScriptContentDefinitions.Options(override.getAsJsonObject());
                JsonElement when = fields.values().remove("when");
                JsonElement slots = fields.values().remove("shapes");
                if (when == null || !when.isJsonObject() || when.getAsJsonObject().size() == 0 || slots == null) {
                    throw new IllegalArgumentException("Shape overrides need 'when' properties and 'shapes'");
                }
                fields.finish();
                Map<String, String> selector = new LinkedHashMap<>();
                for (Map.Entry<String, JsonElement> condition : when.getAsJsonObject().entrySet()) {
                    String name = condition.getKey();
                    JsonElement value = condition.getValue();
                    Property<?> property = properties.stream().filter(entry -> entry.getName().equals(name)).findFirst().orElse(null);
                    if (property == null || !value.isJsonPrimitive() || property.getValue(value.getAsString()).isEmpty()) {
                        throw new IllegalArgumentException("Invalid shape override state: " + name + "=" + value);
                    }
                    selector.put(name, value.getAsString());
                }
                overrides.add(new Variant(Map.copyOf(selector), selections(slots)));
            }
        }
        if (base.isEmpty() && overrides.isEmpty()) return BlockShapePlan.empty();
        BlockShapePlan.Builder plan = BlockShapePlan.builder();
        addStates(plan, properties, 0, new LinkedHashMap<>(), base, overrides);
        return plan.build();
    }

    private static void addStates(BlockShapePlan.Builder plan, List<Property<?>> properties, int index,
                                  Map<String, String> values, Map<ShapeSlot, ShapeSelection> base, List<Variant> overrides) {
        if (index == properties.size()) {
            Map<ShapeSlot, ShapeSelection> selected = new EnumMap<>(ShapeSlot.class);
            selected.putAll(base);
            for (Variant variant : overrides) {
                if (values.entrySet().containsAll(variant.when().entrySet())) selected.putAll(variant.shapes());
            }
            if (!selected.isEmpty()) plan.state(new BlockStateKey(values), new BlockStateShapeBinding(selected));
            return;
        }
        addPropertyValues(plan, properties, index, values, base, overrides, properties.get(index));
    }

    private static <T extends Comparable<T>> void addPropertyValues(BlockShapePlan.Builder plan, List<Property<?>> properties,
            int index, Map<String, String> values, Map<ShapeSlot, ShapeSelection> base, List<Variant> overrides, Property<T> property) {
        for (T value : property.getPossibleValues()) {
            values.put(property.getName(), property.getName(value));
            addStates(plan, properties, index + 1, values, base, overrides);
        }
        values.remove(property.getName());
    }

    static ShapeSlot slot(String name) {
        return switch (name) {
            case "outline" -> ShapeSlot.SHAPE;
            case "collision" -> ShapeSlot.COLLISION;
            case "visual" -> ShapeSlot.VISUAL;
            case "interaction" -> ShapeSlot.INTERACTION;
            case "support" -> ShapeSlot.SUPPORT;
            case "occlusion" -> ShapeSlot.OCCLUSION;
            default -> throw new IllegalArgumentException("Unknown block shape slot: " + name);
        };
    }

    private static Map<ShapeSlot, ShapeSelection> selections(JsonElement shapes) {
        if (!shapes.isJsonObject()) throw new IllegalArgumentException("Expected an object of block shape slots");
        Map<ShapeSlot, ShapeSelection> result = new EnumMap<>(ShapeSlot.class);
        for (Map.Entry<String, JsonElement> entry : shapes.getAsJsonObject().entrySet()) {
            result.put(slot(entry.getKey()), selection(entry.getValue()));
        }
        return result;
    }

    private static ShapeSelection selection(JsonElement value) {
        if (value.isJsonPrimitive() && value.getAsJsonPrimitive().isString()) {
            return switch (value.getAsString()) {
                case "native" -> ShapeSelection.nativeBinding();
                case "empty" -> ShapeSelection.empty();
                default -> throw new IllegalArgumentException("Expected 'native', 'empty' or an array of block shape boxes");
            };
        }
        if (!value.isJsonArray() || value.getAsJsonArray().size() > 64) {
            throw new IllegalArgumentException("Expected at most 64 boxes per block shape slot");
        }
        List<Box> boxes = new ArrayList<>();
        for (JsonElement box : value.getAsJsonArray()) {
            if (!box.isJsonArray() || box.getAsJsonArray().size() != 6) {
                throw new IllegalArgumentException("A block shape box needs six pixel coordinates");
            }
            double[] coordinates = new double[6];
            JsonArray dimensions = box.getAsJsonArray();
            for (int i = 0; i < dimensions.size(); i++) {
                JsonElement coordinate = dimensions.get(i);
                if (!coordinate.isJsonPrimitive() || !coordinate.getAsJsonPrimitive().isNumber()) {
                    throw new IllegalArgumentException("Invalid block shape box coordinate: " + coordinate);
                }
                coordinates[i] = coordinate.getAsDouble();
            }
            boxes.add(Box.fromPixels(coordinates[0], coordinates[1], coordinates[2],
                    coordinates[3], coordinates[4], coordinates[5]));
        }
        return ShapeSelection.geometry(Shape.of(boxes));
    }
}
