package cn.kycraft.lattice.scripting.game;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import cn.kycraft.lattice.core.resource.routing.StrictResourceJson;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

record ScriptDropRule(boolean block, ResourceLocation source, @Nullable ResourceLocation dimension, int priority, Set<Item> removes,
                      Map<Item, Stack> replacements, List<Stack> additions, @Nullable Integer experience) {
    private record Stack(Item item, int count) {
        ItemStack create() { return new ItemStack(item, count); }
    }

    static ScriptDropRule parse(JsonObject value) {
        ScriptContentDefinitions.Options fields = new ScriptContentDefinitions.Options(value);
        boolean block = switch (fields.string("source", "")) {
            case "block" -> true;
            case "entity" -> false;
            default -> throw new IllegalArgumentException("Drop rules need a block or entity source");
        };
        ResourceLocation id = GameData.id(fields.string("id", ""));
        if (block ? !BuiltInRegistries.BLOCK.containsKey(id) : !BuiltInRegistries.ENTITY_TYPE.containsKey(id)) {
            throw new IllegalArgumentException("Unknown drop rule source: " + id);
        }
        String world = fields.string("dimension", "");
        int priority = fields.integer("priority", 0, -1000, 1000);
        Set<Item> removes = new HashSet<>();
        for (JsonElement removed : StrictResourceJson.array(value, "remove")) {
            removes.add(ScriptItem.resolve(GameData.id(ScriptDataTransaction.name(removed))));
        }
        value.remove("remove");
        Map<Item, Stack> replacements = new LinkedHashMap<>();
        JsonElement replace = value.remove("replace");
        if (replace != null) {
            for (Map.Entry<String, JsonElement> entry : StrictResourceJson.object(replace).entrySet()) {
                Item item = ScriptItem.resolve(GameData.id(entry.getKey()));
                if (removes.contains(item) || replacements.putIfAbsent(item, stack(entry.getValue())) != null) {
                    throw new IllegalArgumentException("Conflicting rules for drop item: " + entry.getKey());
                }
            }
        }
        List<Stack> additions = new ArrayList<>();
        for (JsonElement added : StrictResourceJson.array(value, "add")) additions.add(stack(added));
        value.remove("add");
        if (additions.size() > 16 || removes.size() > 64 || replacements.size() > 64) {
            throw new IllegalArgumentException("Too many drop rule modifications");
        }
        Integer experience = value.has("experience") ? fields.integer("experience", 0, 0, 10_000) : null;
        if (!block && experience != null) throw new IllegalArgumentException("Only block drop rules set experience");
        fields.finish();
        return new ScriptDropRule(block, id, world.isEmpty() ? null : GameData.id(world), priority,
                Set.copyOf(removes), Map.copyOf(replacements), List.copyOf(additions), experience);
    }

    private static Stack stack(JsonElement value) {
        ScriptContentDefinitions.Options fields = new ScriptContentDefinitions.Options(StrictResourceJson.object(value));
        Item item = ScriptItem.resolve(GameData.id(fields.string("id", "")));
        int count = fields.integer("count", 1, 1, item.getDefaultMaxStackSize());
        fields.finish();
        return new Stack(item, count);
    }

    boolean matches(ServerLevel level, boolean block, ResourceLocation type) {
        return this.block == block && source.equals(type) && (dimension == null || dimension.equals(level.dimension().location()));
    }

    void apply(ServerLevel level, Vec3 origin, Collection<ItemEntity> drops) {
        if (!removes.isEmpty()) drops.removeIf(drop -> removes.contains(drop.getItem().getItem()));
        if (!replacements.isEmpty()) {
            for (ItemEntity drop : drops) {
                Stack stack = replacements.get(drop.getItem().getItem());
                if (stack != null) drop.setItem(stack.create());
            }
        }
        for (Stack stack : additions) {
            if (drops.size() >= 256) break;
            ItemEntity drop = new ItemEntity(level, origin.x, origin.y, origin.z, stack.create());
            drop.setDefaultPickUpDelay();
            drops.add(drop);
        }
    }
}
