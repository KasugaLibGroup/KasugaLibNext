package cn.kycraft.lattice.scripting.game;

import cn.kycraft.lattice.content.document.DocumentItem;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.BucketItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.UseAnim;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.material.Fluid;
import org.jetbrains.annotations.Nullable;

import java.util.LinkedHashMap;
import java.util.Map;

import static cn.kycraft.lattice.scripting.game.ScriptContentKind.ITEM;

final class ScriptContentItem extends Item implements ScriptItemBehavior {
    private final Hooks hooks;
    private final @Nullable ScriptContentDefinitions.ItemUse use;

    ScriptContentItem(Properties properties, ScriptContentRegistration content, ResourceLocation id,
                      @Nullable ScriptContentDefinitions.ItemUse use) {
        super(properties);
        hooks = new Hooks(content, id);
        this.use = use;
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        if (use == null) return super.use(level, player, hand);
        player.startUsingItem(hand);
        ItemStack stack = player.getItemInHand(hand);
        return player.isUsingItem() ? InteractionResultHolder.consume(stack) : InteractionResultHolder.fail(stack);
    }

    @Override
    public UseAnim getUseAnimation(ItemStack stack) {
        return use == null ? super.getUseAnimation(stack) : use.animation();
    }

    @Override
    public int getUseDuration(ItemStack stack, LivingEntity entity) {
        return use == null ? super.getUseDuration(stack, entity) : use.duration();
    }

    @Override
    public void inventoryTick(ItemStack stack, Level level, Entity entity, int slot, boolean selected) {
        hooks.inventoryTick(stack, entity, slot, selected);
    }

    @Override
    public void onCraftedBy(ItemStack stack, Level level, Player player) {
        super.onCraftedBy(stack, level, player);
        hooks.craft(stack, player);
    }

    static final class AsBlock extends BlockItem implements ScriptItemBehavior {
        private final Hooks hooks;

        AsBlock(Block block, Properties properties, ScriptContentRegistration content, ResourceLocation id) {
            super(block, properties);
            hooks = new Hooks(content, id);
        }

        @Override
        public void inventoryTick(ItemStack stack, Level level, Entity entity, int slot, boolean selected) {
            super.inventoryTick(stack, level, entity, slot, selected);
            hooks.inventoryTick(stack, entity, slot, selected);
        }

        @Override
        public void onCraftedBy(ItemStack stack, Level level, Player player) {
            super.onCraftedBy(stack, level, player);
            hooks.craft(stack, player);
        }
    }

    static final class AsDocument extends DocumentItem implements ScriptItemBehavior {
        private final Hooks hooks;
        private final int maxStack;

        AsDocument(Properties properties, ScriptContentRegistration content, ResourceLocation id, int maxStack) {
            super(properties);
            hooks = new Hooks(content, id);
            this.maxStack = maxStack;
        }

        @Override protected int getMaxStackSize() { return maxStack; }

        @Override
        public void inventoryTick(ItemStack stack, Level level, Entity entity, int slot, boolean selected) {
            hooks.inventoryTick(stack, entity, slot, selected);
        }

        @Override
        public void onCraftedBy(ItemStack stack, Level level, Player player) {
            super.onCraftedBy(stack, level, player);
            hooks.craft(stack, player);
        }
    }

    static final class AsBucket extends BucketItem implements ScriptItemBehavior {
        private final Hooks hooks;

        AsBucket(Fluid fluid, Properties properties, ScriptContentRegistration content, ResourceLocation id) {
            super(fluid, properties);
            hooks = new Hooks(content, id);
        }

        @Override
        public void inventoryTick(ItemStack stack, Level level, Entity entity, int slot, boolean selected) {
            super.inventoryTick(stack, level, entity, slot, selected);
            hooks.inventoryTick(stack, entity, slot, selected);
        }

        @Override
        public void onCraftedBy(ItemStack stack, Level level, Player player) {
            super.onCraftedBy(stack, level, player);
            hooks.craft(stack, player);
        }
    }

    private record Hooks(ScriptContentRegistration content, ResourceLocation id) {
        void inventoryTick(ItemStack stack, Entity entity, int slot, boolean selected) {
            if (!(entity instanceof ServerPlayer player) || slot < 0 || slot >= player.getInventory().getContainerSize()
                    || player.getInventory().getItem(slot) != stack) return;
            ScriptContentEvents events = content.world(player.serverLevel().getServer());
            if (events == null) return;
            events.behavior(ITEM, id, "inventory_tick", () -> {
                Map<String, Object> snapshot = snapshot(stack, player);
                snapshot.put("slotIndex", slot);
                snapshot.put("selected", selected);
                return snapshot;
            });
        }

        void craft(ItemStack stack, Player crafter) {
            if (!(crafter instanceof ServerPlayer player)) return;
            ScriptContentEvents events = content.world(player.serverLevel().getServer());
            if (events != null) events.behavior(ITEM, id, "craft", () -> snapshot(stack, player));
        }

        private static Map<String, Object> snapshot(ItemStack stack, ServerPlayer player) {
            Map<String, Object> snapshot = new LinkedHashMap<>(ScriptItem.snapshot(stack));
            snapshot.put("player", player.getStringUUID());
            snapshot.put("actor", player.getStringUUID());
            snapshot.put("dimension", player.level().dimension().location().toString());
            return snapshot;
        }
    }
}

interface ScriptItemBehavior {}
