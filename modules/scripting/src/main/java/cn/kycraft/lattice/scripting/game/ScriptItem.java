package cn.kycraft.lattice.scripting.game;

import cn.kycraft.lattice.scripting.ScriptException;
import cn.kycraft.lattice.scripting.security.Api;
import cn.kycraft.lattice.scripting.value.ReusableScriptHandle;
import cn.kycraft.lattice.scripting.value.ScriptFunction;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.ItemCooldowns;
import net.minecraft.world.phys.Vec3;

import java.util.Map;
import java.util.UUID;

public final class ScriptItem implements ReusableScriptHandle {
    private final ScriptGame game;
    private final ResourceLocation id;

    ScriptItem(ScriptGame game, ResourceLocation id) {
        this.game = game;
        this.id = id;
    }

    @Api public String id() { return id.toString(); }

    @Api
    public void give(String player, int count, ScriptFunction callback) throws ScriptException {
        UUID playerId = UUID.fromString(player);
        checkCount(count);
        game.call(callback, () -> {
            Inventory inventory = game.runtime.player(playerId).getInventory();
            Item item = resolve(id);
            int previousCount = inventory.countItem(item);
            int delivered = 0;
            while (delivered < count) {
                int size = Math.min(count - delivered, item.getDefaultMaxStackSize());
                ItemStack stack = new ItemStack(item, size);
                inventory.add(stack);
                delivered += size - stack.getCount();
                if (!stack.isEmpty()) break;
            }
            return inventory.countItem(item) - previousCount;
        });
    }

    @Api
    public void take(String player, int count, ScriptFunction callback) throws ScriptException {
        UUID playerId = UUID.fromString(player);
        checkCount(count);
        game.call(callback, () -> {
            Inventory inventory = game.runtime.player(playerId).getInventory();
            Item item = resolve(id);
            int removed = 0;
            for (int index = 0; index < inventory.getContainerSize() && removed < count; index++) {
                ItemStack stack = inventory.getItem(index);
                if (stack.is(item)) removed += inventory.removeItem(index, count - removed).getCount();
            }
            if (removed > 0) inventory.setChanged();
            return removed;
        });
    }

    @Api
    public void cooldown(String player, ScriptFunction callback) throws ScriptException {
        UUID target = UUID.fromString(player);
        game.call(callback, () -> game.runtime.player(target).getCooldowns().getCooldownPercent(resolve(id), 0));
    }

    @Api
    public void setCooldown(String player, int ticks, ScriptFunction callback) throws ScriptException {
        if (ticks < 0 || ticks > 72_000) throw new IllegalArgumentException("Item cooldown must be 0–72000 ticks");
        UUID target = UUID.fromString(player);
        game.call(callback, () -> {
            Item item = resolve(id);
            ItemCooldowns cooldowns = game.runtime.player(target).getCooldowns();
            if (ticks == 0) cooldowns.removeCooldown(item);
            else cooldowns.addCooldown(item, ticks);
            return true;
        });
    }

    @Api
    public void drop(String dimension, Number x, Number y, Number z, int count, ScriptFunction callback) throws ScriptException {
        ResourceLocation world = GameData.id(dimension);
        Vec3 position = GameData.vector(x, y, z);
        checkCount(count);
        game.call(callback, () -> {
            ServerLevel level = game.runtime.level(world);
            ScriptGameRuntime.requireLoaded(level, BlockPos.containing(position));
            ItemEntity drop = new ItemEntity(level, position.x, position.y, position.z, stack(resolve(id), count));
            drop.setDefaultPickUpDelay();
            if (!level.addFreshEntity(drop)) throw new IllegalStateException("Item drop was rejected: " + id);
            return game.entities().at(drop);
        });
    }

    static ItemStack stack(Item item, int count) {
        ItemStack stack = new ItemStack(item, count);
        if (count > stack.getMaxStackSize()) throw new IllegalArgumentException("Count exceeds item stack size");
        return stack;
    }

    static Item resolve(ResourceLocation id) {
        Item item = BuiltInRegistries.ITEM.getOptional(id)
                .orElseThrow(() -> new IllegalArgumentException("Unknown item: " + id));
        if (item == Items.AIR) throw new IllegalArgumentException("Air is not an inventory item");
        return item;
    }

    static void checkCount(int count) {
        if (count < 1 || count > 4096) throw new IllegalArgumentException("Item count must be between 1 and 4096");
    }

    static Map<String, Object> snapshot(ItemStack stack) {
        return Map.of("id", BuiltInRegistries.ITEM.getKey(stack.getItem()).toString(),
                "count", stack.getCount(), "damage", stack.getDamageValue(),
                "maxDamage", stack.getMaxDamage(), "maxCount", stack.getMaxStackSize());
    }
}
