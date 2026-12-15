package cn.kycraft.lattice.scripting.game;

import com.google.gson.JsonElement;
import com.google.gson.JsonPrimitive;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.DynamicOps;
import com.mojang.serialization.JsonOps;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

import java.util.Map;

final class ScriptItemComponents {
    static final int MAX_LENGTH = 16_384;

    private ScriptItemComponents() {}

    static DataComponentType<?> resolve(ResourceLocation id) {
        DataComponentType<?> type = BuiltInRegistries.DATA_COMPONENT_TYPE.getOptional(id)
                .orElseThrow(() -> new IllegalArgumentException("Unknown item data component: " + id));
        if (type == DataComponents.CUSTOM_DATA || type.isTransient()) {
            throw new IllegalArgumentException("Item data component is unavailable through the JSON codec API: " + id);
        }
        return type;
    }

    static void defaults(Item.Properties properties, Map<ResourceLocation, JsonElement> defaults) {
        if (defaults.isEmpty()) return;
        HolderLookup.Provider registries = RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY);
        for (Map.Entry<ResourceLocation, JsonElement> entry : defaults.entrySet()) {
            set(properties, resolve(entry.getKey()), entry.getValue(), registries);
        }
    }

    private static <T> void set(Item.Properties properties, DataComponentType<T> type, JsonElement json,
                                HolderLookup.Provider registries) {
        properties.component(type, parse(type, json, registries));
    }

    static <T> Object read(ItemStack stack, DataComponentType<T> type, HolderLookup.Provider registries) {
        T value = stack.get(type);
        if (value == null) return null;
        if (value instanceof JsonComponent scriptComponent) return GameData.decode(scriptComponent.encoded());
        JsonElement encoded = type.codecOrThrow().encodeStart(registries.createSerializationContext(JsonOps.INSTANCE), value).getOrThrow();
        return GameData.decode(GameData.encodeJson(encoded, MAX_LENGTH));
    }

    static <T> void set(ItemStack stack, DataComponentType<T> type, JsonElement json, HolderLookup.Provider registries) {
        stack.set(type, parse(type, json, registries));
    }

    private static <T> T parse(DataComponentType<T> type, JsonElement json, HolderLookup.Provider registries) {
        Codec<T> codec = type.codecOrThrow();
        JsonElement encoded = (Codec<?>) codec == JsonComponent.CODEC ? new JsonPrimitive(GameData.encodeJson(json, MAX_LENGTH)) : json;
        DynamicOps<JsonElement> ops = registries.createSerializationContext(JsonOps.INSTANCE);
        return codec.parse(ops, encoded).getOrThrow();
    }

    static DataComponentType.Builder<JsonComponent> jsonType(DataComponentType.Builder<JsonComponent> builder) {
        return builder.persistent(JsonComponent.CODEC)
                .networkSynchronized(ByteBufCodecs.stringUtf8(MAX_LENGTH).map(JsonComponent::new, JsonComponent::encoded));
    }

    record JsonComponent(String encoded) {
        private static final Codec<JsonComponent> CODEC = Codec.STRING.comapFlatMap(JsonComponent::load, JsonComponent::encoded);

        JsonComponent {
            if (encoded.length() > MAX_LENGTH) throw new IllegalArgumentException("Script item component is too large");
            GameData.json(encoded);
        }

        private static DataResult<JsonComponent> load(String value) {
            try {
                return DataResult.success(new JsonComponent(value));
            } catch (IllegalArgumentException failure) {
                return DataResult.error(failure::getMessage);
            }
        }
    }
}
