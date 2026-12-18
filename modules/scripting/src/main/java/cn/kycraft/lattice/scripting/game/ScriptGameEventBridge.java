package cn.kycraft.lattice.scripting.game;

import com.mojang.brigadier.context.CommandContextBuilder;
import cn.kycraft.lattice.Lattice;
import cn.kycraft.lattice.scripting.ScriptingSystem;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.protocol.game.ServerboundContainerClickPacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.CommandEvent;
import net.neoforged.neoforge.event.ItemStackedOnOtherEvent;
import net.neoforged.neoforge.event.ServerChatEvent;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import net.neoforged.neoforge.event.entity.EntityMountEvent;
import net.neoforged.neoforge.event.entity.EntityTravelToDimensionEvent;
import net.neoforged.neoforge.event.entity.ProjectileImpactEvent;
import net.neoforged.neoforge.event.entity.item.ItemTossEvent;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.living.FinalizeSpawnEvent;
import net.neoforged.neoforge.event.entity.living.LivingDropsEvent;
import net.neoforged.neoforge.event.entity.living.LivingEntityUseItemEvent;
import net.neoforged.neoforge.event.entity.living.LivingEquipmentChangeEvent;
import net.neoforged.neoforge.event.entity.living.MobEffectEvent;
import net.neoforged.neoforge.event.entity.player.AttackEntityEvent;
import net.neoforged.neoforge.event.entity.player.ItemEntityPickupEvent;
import net.neoforged.neoforge.event.entity.player.PlayerContainerEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.level.BlockDropsEvent;
import net.neoforged.neoforge.event.level.ChunkEvent;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.event.tick.EntityTickEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;

import javax.annotation.Nullable;
import java.util.LinkedHashMap;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import static cn.kycraft.lattice.scripting.game.ScriptContentKind.BLOCK;
import static cn.kycraft.lattice.scripting.game.ScriptContentKind.ENTITY;
import static cn.kycraft.lattice.scripting.game.ScriptContentKind.ITEM;

public final class ScriptGameEventBridge {
    private static final ResourceLocation PLAYER_INVENTORY = ResourceLocation.withDefaultNamespace("inventory");
    private final ScriptingSystem system;

    public ScriptGameEventBridge(ScriptingSystem system) { this.system = system; }

    public void register(IEventBus bus) {
        bus.addListener(ScriptCommands::registerRoot);
        bus.addListener(this::loadWorld);
        bus.addListener(this::unloadWorld);
        bus.addListener(this::saveWorld);
        bus.addListener(this::tickWorld);
        bus.addListener(this::loadChunk);
        bus.addListener(this::unloadChunk);
        bus.addListener(this::openMenu);
        bus.addListener(this::closeMenu);
        bus.addListener(EventPriority.LOWEST, this::stackItems);
        bus.addListener(EventPriority.LOWEST, this::useBlock);
        bus.addListener(EventPriority.LOWEST, this::attackBlock);
        bus.addListener(EventPriority.LOWEST, this::breakBlock);
        bus.addListener(EventPriority.LOWEST, this::placeBlock);
        bus.addListener(EventPriority.LOWEST, this::blockDrops);
        bus.addListener(this::neighbor);
        bus.addListener(EventPriority.LOWEST, this::useItem);
        bus.addListener(EventPriority.LOWEST, this::startItem);
        bus.addListener(EventPriority.LOWEST, this::tickItem);
        bus.addListener(EventPriority.LOWEST, this::stopItem);
        bus.addListener(this::finishItem);
        bus.addListener(this::craftItem);
        bus.addListener(this::pickupItem);
        bus.addListener(EventPriority.LOWEST, this::tossItem);
        bus.addListener(EventPriority.LOWEST, this::joinEntity);
        bus.addListener(this::leaveEntity);
        bus.addListener(EventPriority.LOWEST, this::spawnEntity);
        bus.addListener(EventPriority.LOWEST, this::travel);
        bus.addListener(EventPriority.LOWEST, this::projectileImpact);
        bus.addListener(this::tickEntity);
        bus.addListener(EventPriority.LOWEST, this::interactEntity);
        bus.addListener(EventPriority.LOWEST, this::attackEntity);
        bus.addListener(this::damage);
        bus.addListener(this::death);
        bus.addListener(EventPriority.LOWEST, this::entityDrops);
        bus.addListener(this::equipment);
        bus.addListener(EventPriority.LOWEST, this::mount);
        bus.addListener(this::effectApply);
        bus.addListener(EventPriority.LOWEST, this::effectRemove);
        bus.addListener(EventPriority.LOWEST, this::effectExpire);
        bus.addListener(this::joinPlayer);
        bus.addListener(this::leavePlayer);
        bus.addListener(this::respawn);
        bus.addListener(this::dimension);
        bus.addListener(EventPriority.LOWEST, this::chat);
        bus.addListener(this::command);
    }

    private ScriptGameRuntime runtime(ServerLevel level) { return system.gameRuntime(level.getServer()); }

    private void openMenu(PlayerContainerEvent.Open event) { menu(event, "menu.open", "inventory_open"); }

    private void closeMenu(PlayerContainerEvent.Close event) { menu(event, "menu.close", "inventory_close"); }

    public static boolean menuClick(ServerLevel level, ServerPlayer player, AbstractContainerMenu menu,
                                    ServerboundContainerClickPacket packet, boolean before) {
        if (!Lattice.isRunning()) return false;
        ScriptGameRuntime runtime = Lattice.getBean(ScriptingSystem.class).gameRuntime(level.getServer());
        if (runtime == null) return false;

        String event = before ? "menu.click" : "menu.clicked";
        String hook = before ? "inventory_click" : "inventory_clicked";
        ScriptContentInventory inventory = scriptInventory(menu);
        ResourceLocation blockId = inventory != null && inventory.getBlockState().getBlock() instanceof ScriptContentBlock block
                ? block.scriptId() : null;
        boolean contentListener = blockId != null && runtime.listensContent(BLOCK, blockId, hook);
        if (!contentListener && !runtime.listens(event)) return false;

        ResourceLocation type = ScriptItems.menuType(menu);
        ResourceLocation eventId = blockId != null ? blockId : menu == player.inventoryMenu ? PLAYER_INVENTORY : type;
        String id = eventId == null ? null : eventId.toString();
        boolean eventListener = runtime.listens(event, id);
        if (!contentListener && !eventListener) return false;

        Map<String, Object> snapshot = ScriptItems.menuSnapshot(player, menu, type);
        ResourceLocation dimension = level.dimension().location();
        snapshot.put("dimension", dimension.toString());
        if (id != null) snapshot.put("id", id);
        if (blockId != null) snapshot.putAll(ScriptBlock.snapshot(dimension, inventory.getBlockPos(), inventory.getBlockState()));
        int slot = packet.getSlotNum();
        snapshot.put("slot", slot);
        snapshot.put("button", packet.getButtonNum());
        snapshot.put("click", packet.getClickType().name().toLowerCase(Locale.ROOT));
        ItemStack item = slot >= 0 && slot < menu.slots.size() ? menu.getSlot(slot).getItem() : ItemStack.EMPTY;
        snapshot.put("slotItem", ScriptItem.snapshot(item));
        snapshot.put("carried", ScriptItem.snapshot(menu.getCarried()));
        if (contentListener) runtime.dispatchContent(BLOCK, blockId, hook, snapshot);
        return eventListener && emit(runtime, event, snapshot);
    }

    private static @Nullable ScriptContentInventory scriptInventory(AbstractContainerMenu menu) {
        return menu instanceof ChestMenu chest && chest.getContainer() instanceof ScriptContentInventory inventory ? inventory : null;
    }

    private void stackItems(ItemStackedOnOtherEvent event) {
        if (!(event.getPlayer() instanceof ServerPlayer player)) return;
        ScriptGameRuntime runtime = runtime(player.serverLevel());
        if (runtime == null || !runtime.listens("menu.stack")) return;
        Map<String, Object> snapshot = new LinkedHashMap<>(ScriptItems.menuSnapshot(player, player.containerMenu));
        snapshot.put("dimension", player.level().dimension().location().toString());
        snapshot.put("id", BuiltInRegistries.ITEM.getKey(event.getStackedOnItem().getItem()).toString());
        snapshot.put("slot", event.getSlot().index);
        snapshot.put("action", event.getClickAction().name().toLowerCase(Locale.ROOT));
        snapshot.put("carried", ScriptItem.snapshot(event.getCarriedItem()));
        snapshot.put("slotItem", ScriptItem.snapshot(event.getStackedOnItem()));
        if (emit(runtime, "menu.stack", snapshot)) event.setCanceled(true);
    }

    private void menu(PlayerContainerEvent event, String name, String hook) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        ScriptGameRuntime runtime = runtime(player.serverLevel());
        if (runtime == null) return;
        boolean general = runtime.listens(name);
        AbstractContainerMenu menu = event.getContainer();
        ScriptContentInventory inventory = scriptInventory(menu);
        if (inventory != null && inventory.getLevel() instanceof ServerLevel level
                && inventory.getBlockState().getBlock() instanceof ScriptContentBlock block) {
            ResourceLocation id = block.scriptId();
            if (runtime.listensContent(BLOCK, id, hook)) {
                Map<String, Object> snapshot = ScriptBlock.snapshot(level.dimension().location(), inventory.getBlockPos(),
                        inventory.getBlockState());
                snapshot.putAll(ScriptItems.menuSnapshot(player, menu));
                runtime.dispatchContent(BLOCK, id, hook, snapshot);
            }
        }
        if (general) emit(runtime, name, ScriptItems.menuSnapshot(player, menu));
    }

    private void loadWorld(LevelEvent.Load event) { world("world.load", event); }

    private void unloadWorld(LevelEvent.Unload event) { world("world.unload", event); }

    private void saveWorld(LevelEvent.Save event) { world("world.save", event); }

    private void world(String name, LevelEvent event) {
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        ScriptGameRuntime runtime = runtime(level);
        if (runtime != null && runtime.listens(name)) emit(runtime, name, ScriptWorld.snapshot(level));
    }

    private void tickWorld(LevelTickEvent.Post event) {
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        ScriptGameRuntime runtime = runtime(level);
        String name = "world.tick";
        if (runtime != null && runtime.listens(name)) {
            runtime.emit(name, null, Map.of("event", name, "dimension", level.dimension().location().toString(),
                    "gameTime", (double) level.getGameTime(), "dayTime", (double) level.getDayTime()));
        }
    }

    private void loadChunk(ChunkEvent.Load event) { chunk("chunk.load", event, event.isNewChunk()); }

    private void unloadChunk(ChunkEvent.Unload event) { chunk("chunk.unload", event, null); }

    private void chunk(String name, ChunkEvent event, @Nullable Boolean newlyGenerated) {
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        ScriptGameRuntime runtime = runtime(level);
        if (runtime == null || !runtime.listens(name)) return;
        ChunkPos position = event.getChunk().getPos();
        Map<String, Object> snapshot = new LinkedHashMap<>();
        snapshot.put("dimension", level.dimension().location().toString());
        snapshot.put("chunkX", position.x);
        snapshot.put("chunkZ", position.z);
        if (newlyGenerated != null) snapshot.put("newlyGenerated", newlyGenerated);
        emit(runtime, name, snapshot);
    }

    private void useBlock(PlayerInteractEvent.RightClickBlock event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        ServerLevel level = player.serverLevel();
        BlockPos position = event.getPos();
        String hand = hand(event.getHand());
        String face = event.getHitVec().getDirection().getName();
        Map<String, Object> fields = Map.of("face", face, "hand", hand);
        boolean block = block("block.use", level, position, level.getBlockState(position), player, fields);
        boolean item = !event.getItemStack().isEmpty() && item("item.use_on", player, event.getItemStack(),
                Map.of("x", position.getX(), "y", position.getY(), "z", position.getZ(), "face", face, "hand", hand));
        if (block || item) {
            event.setCancellationResult(InteractionResult.SUCCESS);
            event.setCanceled(true);
        }
    }

    private void attackBlock(PlayerInteractEvent.LeftClickBlock event) {
        if (!(event.getEntity() instanceof ServerPlayer player)
                || event.getAction() != PlayerInteractEvent.LeftClickBlock.Action.START) return;
        ServerLevel level = player.serverLevel();
        BlockPos position = event.getPos();
        Map<String, Object> fields = new LinkedHashMap<>();
        fields.put("hand", hand(event.getHand()));
        if (event.getFace() != null) fields.put("face", event.getFace().getName());
        if (block("block.attack", level, position, level.getBlockState(position), player, fields)) event.setCanceled(true);
    }

    private void breakBlock(BlockEvent.BreakEvent event) {
        if (event.getLevel() instanceof ServerLevel level
                && block("block.break", level, event.getPos(), event.getState(), event.getPlayer(), Map.of())) {
            event.setCanceled(true);
        }
    }

    private void placeBlock(BlockEvent.EntityPlaceEvent event) {
        if (event.getLevel() instanceof ServerLevel level
                && block("block.place", level, event.getPos(), event.getPlacedBlock(), event.getEntity(), Map.of())) {
            event.setCanceled(true);
        }
    }

    private void neighbor(BlockEvent.NeighborNotifyEvent event) {
        if (event.getLevel() instanceof ServerLevel level) {
            block("block.neighbor", level, event.getPos(), event.getState(), null, Map.of());
        }
    }

    private void blockDrops(BlockDropsEvent event) {
        ScriptGameRuntime runtime = runtime(event.getLevel());
        if (runtime == null) return;
        ResourceLocation id = BuiltInRegistries.BLOCK.getKey(event.getState().getBlock());
        int experience = runtime.adjustDrops(event.getLevel(), true, id, Vec3.atCenterOf(event.getPos()), event.getDrops(), event.getDroppedExperience());
        if (experience != event.getDroppedExperience()) event.setDroppedExperience(experience);
        if (!runtime.listens("block.drops", id.toString()) && !runtime.listensContent(BLOCK, id, "drops")) return;
        if (block("block.drops", event.getLevel(), event.getPos(), event.getState(), event.getBreaker(),
                Map.of("drops", dropSnapshots(event.getDrops()), "tool", ScriptItem.snapshot(event.getTool()),
                        "experience", event.getDroppedExperience()))) event.setCanceled(true);
    }

    private boolean block(String name, ServerLevel level, BlockPos position, BlockState state, @Nullable Entity actor,
                          Map<String, Object> fields) {
        ScriptGameRuntime runtime = runtime(level);
        boolean scriptBlock = state.getBlock() instanceof ScriptContentBlock;
        if (runtime == null || !scriptBlock && !runtime.listens(name)) return false;
        ResourceLocation id = BuiltInRegistries.BLOCK.getKey(state.getBlock());
        String hook = name.substring("block.".length());
        boolean general = runtime.listens(name, id.toString());
        boolean content = scriptBlock && !hook.equals("place") && !hook.equals("neighbor")
                && runtime.listensContent(BLOCK, id, hook);
        if (!general && !content) return false;
        Map<String, Object> snapshot = ScriptBlock.snapshot(level.dimension().location(), position, state);
        addActor(snapshot, actor);
        snapshot.putAll(fields);
        if (content) runtime.dispatchContent(BLOCK, id, hook, snapshot);
        return general && emit(runtime, name, snapshot);
    }

    private void useItem(PlayerInteractEvent.RightClickItem event) {
        if (event.getEntity() instanceof ServerPlayer player
                && item("item.use", player, event.getItemStack(), Map.of("hand", hand(event.getHand())))) {
            event.setCancellationResult(InteractionResult.SUCCESS);
            event.setCanceled(true);
        }
    }

    private void finishItem(LivingEntityUseItemEvent.Finish event) {
        item("item.finish", event.getEntity(), event.getItem(),
                Map.of("hand", hand(event.getHand()), "result", ScriptItem.snapshot(event.getResultStack())));
    }

    public static boolean interceptCrafting(ServerLevel level, CraftingInput input, ResourceLocation recipe, ItemStack result,
                                             @Nullable Player player, @Nullable BlockPos position) {
        if (result.isEmpty() || !result.isItemEnabled(level.enabledFeatures())) return false;
        ScriptGameRuntime runtime = Lattice.getBean(ScriptingSystem.class).gameRuntime(level.getServer());
        String event = "crafting.preview";
        if (runtime == null || !runtime.listens(event, recipe.toString())) return false;
        Map<String, Object> snapshot = new LinkedHashMap<>();
        snapshot.put("event", event);
        snapshot.put("id", recipe.toString());
        snapshot.put("dimension", level.dimension().location().toString());
        snapshot.put("mode", player == null ? "crafter" : "menu");
        snapshot.put("width", input.width());
        snapshot.put("height", input.height());
        snapshot.put("result", ScriptItem.snapshot(result));
        if (position != null) {
            snapshot.put("x", position.getX());
            snapshot.put("y", position.getY());
            snapshot.put("z", position.getZ());
        }
        addActor(snapshot, player);
        List<Map<String, Object>> ingredients = new ArrayList<>(input.size());
        for (int index = 0; index < input.size(); index++) {
            ingredients.add(ScriptInventory.slotSnapshot(index, input.getItem(index)));
        }
        snapshot.put("ingredients", ingredients);
        return runtime.emit(event, recipe.toString(), snapshot);
    }

    private void craftItem(PlayerEvent.ItemCraftedEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        ScriptGameRuntime runtime = runtime(player.serverLevel());
        if (runtime == null || !runtime.listens("item.craft")) return;
        ItemStack craft = event.getCrafting();
        Map<String, Object> snapshot = new LinkedHashMap<>(ScriptItem.snapshot(craft));
        addActor(snapshot, player);
        snapshot.put("dimension", player.level().dimension().location().toString());
        List<Map<String, Object>> ingredients = new ArrayList<>();
        for (int index = 0; index < event.getInventory().getContainerSize(); index++) {
            ingredients.add(ScriptInventory.slotSnapshot(index, event.getInventory().getItem(index)));
        }
        snapshot.put("ingredients", ingredients);
        emit(runtime, "item.craft", snapshot);
    }

    private void startItem(LivingEntityUseItemEvent.Start event) {
        if (itemUse("item.use_start", event)) event.setCanceled(true);
    }

    private void tickItem(LivingEntityUseItemEvent.Tick event) {
        if (itemUse("item.use_tick", event)) event.setCanceled(true);
    }

    private void stopItem(LivingEntityUseItemEvent.Stop event) {
        if (itemUse("item.use_stop", event)) event.setCanceled(true);
    }

    private boolean itemUse(String name, LivingEntityUseItemEvent event) {
        return item(name, event.getEntity(), event.getItem(),
                Map.of("hand", hand(event.getHand()), "remainingTicks", event.getDuration()));
    }

    private void pickupItem(ItemEntityPickupEvent.Post event) {
        ItemStack stack = event.getOriginalStack();
        int remaining = event.getCurrentStack().getCount();
        item("item.pickup", event.getPlayer(), stack, Map.of(
                "itemEntity", event.getItemEntity().getStringUUID(), "pickedUp", stack.getCount() - remaining, "remaining", remaining));
    }

    private void tossItem(ItemTossEvent event) {
        item("item.toss", event.getPlayer(), event.getEntity().getItem(), Map.of("itemEntity", event.getEntity().getStringUUID()));
    }

    private boolean item(String name, Entity actor, ItemStack stack, Map<String, Object> fields) {
        if (!(actor.level() instanceof ServerLevel level)) return false;
        ScriptGameRuntime runtime = runtime(level);
        boolean scriptItem = stack.getItem() instanceof ScriptItemBehavior;
        if (runtime == null || !scriptItem && !runtime.listens(name)) return false;
        ResourceLocation id = BuiltInRegistries.ITEM.getKey(stack.getItem());
        String hook = name.substring("item.".length());
        boolean general = runtime.listens(name, id.toString());
        boolean content = scriptItem && runtime.listensContent(ITEM, id, hook);
        if (!general && !content) return false;
        Map<String, Object> snapshot = new LinkedHashMap<>(ScriptItem.snapshot(stack));
        addActor(snapshot, actor);
        snapshot.put("dimension", level.dimension().location().toString());
        snapshot.putAll(fields);
        if (content) {
            Map<String, Object> behavior = new LinkedHashMap<>(snapshot);
            if (actor instanceof ServerPlayer player && fields.get("hand") instanceof String hand) {
                behavior.put("slotIndex", hand.equals("off_hand") ? Inventory.SLOT_OFFHAND : player.getInventory().selected);
            }
            runtime.dispatchContent(ITEM, id, hook, behavior);
        }
        return general && emit(runtime, name, snapshot);
    }

    private void joinEntity(EntityJoinLevelEvent event) {
        if (entity("entity.join", event.getEntity(), Map.of("loadedFromDisk", event.loadedFromDisk()))) event.setCanceled(true);
    }

    private void projectileImpact(ProjectileImpactEvent event) {
        Projectile projectile = event.getProjectile();
        if (!(projectile.level() instanceof ServerLevel level)) return;
        ScriptGameRuntime runtime = runtime(level);
        if (runtime == null || !runtime.listens("entity.projectile_impact")) return;
        if (entity("entity.projectile_impact", projectile, projectileHit(projectile, event.getRayTraceResult()))) event.setCanceled(true);
    }

    static Map<String, Object> projectileHit(Projectile projectile, HitResult hit) {
        Vec3 point = hit.getLocation();
        Map<String, Object> impact = new LinkedHashMap<>();
        impact.put("point", List.of(point.x, point.y, point.z));
        impact.put("type", hit.getType().name().toLowerCase(Locale.ROOT));
        if (hit instanceof EntityHitResult target) impact.put("target", ScriptEntity.snapshot(target.getEntity()));
        else if (hit.getType() == HitResult.Type.BLOCK && hit instanceof BlockHitResult block) {
            impact.put("block", ScriptBlock.snapshot(projectile.level().dimension().location(), block.getBlockPos(),
                    projectile.level().getBlockState(block.getBlockPos())));
            impact.put("face", block.getDirection().getSerializedName());
        }
        return Map.of("impact", impact);
    }

    private void spawnEntity(FinalizeSpawnEvent event) {
        if (event.getLevel() instanceof ServerLevel
                && entity("entity.spawn_attempt", event.getEntity(),
                        Map.of("spawnType", event.getSpawnType().name().toLowerCase(Locale.ROOT)))) {
            event.setSpawnCancelled(true);
        }
    }

    private void travel(EntityTravelToDimensionEvent event) {
        if (entity("entity.travel", event.getEntity(), Map.of("to", event.getDimension().location().toString()))) {
            event.setCanceled(true);
        }
    }

    private void entityDrops(LivingDropsEvent event) {
        if (!(event.getEntity().level() instanceof ServerLevel level)) return;
        ScriptGameRuntime runtime = runtime(level);
        if (runtime == null) return;
        ResourceLocation id = BuiltInRegistries.ENTITY_TYPE.getKey(event.getEntity().getType());
        runtime.adjustDrops(level, false, id, event.getEntity().position(), event.getDrops(), 0);
        if (!runtime.listens("entity.drops", id.toString()) && !runtime.listensContent(ENTITY, id, "drops")) return;
        if (entity("entity.drops", event.getEntity(), Map.of("drops", dropSnapshots(event.getDrops()),
                "damageType", event.getSource().typeHolder().unwrapKey().map(key -> key.location().toString()).orElse(""),
                "recentlyHit", event.isRecentlyHit()))) event.setCanceled(true);
    }

    private static List<Map<String, Object>> dropSnapshots(Collection<ItemEntity> drops) {
        return drops.stream().limit(256).map(drop -> {
            Map<String, Object> entry = new LinkedHashMap<>(ScriptItem.snapshot(drop.getItem()));
            entry.put("entity", drop.getStringUUID());
            return entry;
        }).toList();
    }
    private void leaveEntity(EntityLeaveLevelEvent event) { entity("entity.leave", event.getEntity(), Map.of()); }
    private void tickEntity(EntityTickEvent.Post event) { entity("entity.tick", event.getEntity(), Map.of()); }
    private void damage(LivingDamageEvent.Post event) {
        entity("entity.damage", event.getEntity(), Map.of("amount", event.getNewDamage(), "damageType", event.getSource().getMsgId()));
    }
    private void death(LivingDeathEvent event) {
        entity("entity.death", event.getEntity(), Map.of("damageType", event.getSource().getMsgId()));
    }

    private void equipment(LivingEquipmentChangeEvent event) {
        entity("entity.equipment_change", event.getEntity(), Map.of("slot", event.getSlot().getName(),
                "previous", ScriptItem.snapshot(event.getFrom()), "item", ScriptItem.snapshot(event.getTo())));
    }

    private void mount(EntityMountEvent event) {
        String name = event.isMounting() ? "entity.mount_attempt" : "entity.dismount_attempt";
        entity(name, event.getEntityMounting(), Map.of("vehicle", ScriptEntity.snapshot(event.getEntityBeingMounted())));
    }

    private void effectApply(MobEffectEvent.Added event) {
        Map<String, Object> fields = new LinkedHashMap<>();
        MobEffectInstance previous = event.getOldEffectInstance();
        if (previous != null) fields.put("previous", ScriptEntity.effectSnapshot(previous));
        Entity source = event.getEffectSource();
        if (source != null) fields.put("source", source.getStringUUID());
        MobEffectInstance instance = event.getEffectInstance();
        fields.put("effect", ScriptEntity.effectSnapshot(instance));
        effect("apply", event.getEntity(), instance, fields);
    }

    private void effectRemove(MobEffectEvent.Remove event) { effect("remove", event); }

    private void effectExpire(MobEffectEvent.Expired event) { effect("expire", event); }

    private void effect(String hook, MobEffectEvent event) {
        MobEffectInstance instance = event.getEffectInstance();
        if (instance != null) effect(hook, event.getEntity(), instance, Map.of("effect", ScriptEntity.effectSnapshot(instance)));
    }

    private void effect(String hook, LivingEntity entity, MobEffectInstance instance, Map<String, Object> fields) {
        if (instance.getEffect().value() instanceof ScriptContentEffect content) content.behavior(entity, hook, fields);
        entity("entity.effect_" + hook, entity, fields);
    }

    private void interactEntity(PlayerInteractEvent.EntityInteract event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        if (targetedEntity("interact", player, event.getTarget(), event.getHand())) {
            event.setCancellationResult(InteractionResult.SUCCESS);
            event.setCanceled(true);
        }
    }

    private void attackEntity(AttackEntityEvent event) {
        if (event.getEntity() instanceof ServerPlayer player
                && targetedEntity("attack", player, event.getTarget(), InteractionHand.MAIN_HAND)) event.setCanceled(true);
    }

    private boolean targetedEntity(String action, ServerPlayer player, Entity target, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        String handName = hand(hand);
        boolean entity = entity("entity." + action, target,
                Map.of("player", player.getStringUUID(), "hand", handName, "item", ScriptItem.snapshot(stack)));
        boolean item = !stack.isEmpty() && item("item." + action + "_entity", player, stack,
                Map.of("target", target.getStringUUID(), "targetType", BuiltInRegistries.ENTITY_TYPE.getKey(target.getType()).toString(),
                        "hand", handName));
        return entity || item;
    }

    private boolean entity(String name, Entity actor, Map<String, Object> fields) {
        if (!(actor.level() instanceof ServerLevel level)) return false;
        ScriptGameRuntime runtime = runtime(level);
        boolean scriptEntity = actor instanceof ScriptEntityLifecycle.Owner;
        if (runtime == null || !scriptEntity && !runtime.listens(name)) return false;
        ResourceLocation id = BuiltInRegistries.ENTITY_TYPE.getKey(actor.getType());
        String hook = name.substring("entity.".length());
        boolean general = runtime.listens(name, id.toString());
        boolean content = scriptEntity && runtime.listensContent(ENTITY, id, hook);
        if (!general && !content) return false;
        Map<String, Object> snapshot = ScriptEntity.snapshot(actor);
        snapshot.putAll(fields);
        if (content) runtime.dispatchContent(ENTITY, id, hook, snapshot);
        return general && emit(runtime, name, snapshot);
    }

    private void joinPlayer(PlayerEvent.PlayerLoggedInEvent event) { player("player.join", event.getEntity(), Map.of()); }
    private void respawn(PlayerEvent.PlayerRespawnEvent event) { player("player.respawn", event.getEntity(), Map.of()); }
    private void leavePlayer(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            ScriptGameRuntime runtime = runtime(player.serverLevel());
            if (runtime != null) {
                runtime.pendingForms.disconnected(player);
                runtime.networkDisconnected(player.getUUID());
            }
        }
        player("player.leave", event.getEntity(), Map.of());
    }
    private void dimension(PlayerEvent.PlayerChangedDimensionEvent event) {
        player("player.dimension", event.getEntity(),
                Map.of("from", event.getFrom().location().toString(), "to", event.getTo().location().toString()));
    }
    private void chat(ServerChatEvent event) {
        if (player("player.chat", event.getPlayer(), Map.of("message", event.getMessage().getString()))) event.setCanceled(true);
    }

    private boolean player(String name, Entity entity, Map<String, Object> fields) {
        if (!(entity instanceof ServerPlayer player)) return false;
        ScriptGameRuntime runtime = runtime(player.serverLevel());
        if (runtime == null || !runtime.listens(name)) return false;
        Map<String, Object> snapshot = ScriptEntity.snapshot(player);
        snapshot.put("player", player.getStringUUID());
        snapshot.putAll(fields);
        return emit(runtime, name, snapshot);
    }

    private void command(CommandEvent event) {
        CommandContextBuilder<CommandSourceStack> parsed = event.getParseResults().getContext();
        CommandSourceStack source = parsed.getSource();
        ScriptGameRuntime runtime = system.gameRuntime(source.getServer());
        if (runtime == null || !runtime.listens("command.before")) return;
        Map<String, Object> snapshot = ScriptCommands.sourceSnapshot(source);
        snapshot.put("command", event.getParseResults().getReader().getString());
        String root = parsed.getNodes().isEmpty() ? null : parsed.getNodes().getFirst().getNode().getName();
        ResourceLocation id = root == null ? null : ResourceLocation.tryParse(root);
        snapshot.put("root", root);
        if (id != null) snapshot.put("id", id.toString());
        addActor(snapshot, source.getEntity());
        if (emit(runtime, "command.before", snapshot)) event.setCanceled(true);
    }

    private static boolean emit(ScriptGameRuntime runtime, String name, Map<String, Object> data) {
        data.put("event", name);
        return runtime.emit(name, (String) data.get("id"), data);
    }

    private static void addActor(Map<String, Object> snapshot, @Nullable Entity actor) {
        if (actor == null) return;
        snapshot.put("actor", actor.getStringUUID());
        if (actor instanceof ServerPlayer) snapshot.put("player", actor.getStringUUID());
    }

    private static String hand(InteractionHand hand) {
        return hand == InteractionHand.OFF_HAND ? "off_hand" : "main_hand";
    }
}
