package test.lattice.slp.javet.gameTest;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.suggestion.Suggestion;
import com.mojang.brigadier.suggestion.Suggestions;
import io.netty.buffer.Unpooled;
import io.netty.channel.embedded.EmbeddedChannel;
import it.unimi.dsi.fastutil.ints.Int2ObjectMaps;
import cn.kycraft.lattice.Lattice;
import cn.kycraft.lattice.content.device.AttributeIndex;
import cn.kycraft.lattice.content.device.DeviceAttribute;
import cn.kycraft.lattice.content.device.DeviceRegistries;
import cn.kycraft.lattice.content.device.GlobalDeviceManager;
import cn.kycraft.lattice.content.device.GlobalDeviceSavedData;
import cn.kycraft.lattice.core.saved.CustomSavedDataManager;
import cn.kycraft.lattice.core.resource.ResourceSystem;
import net.minecraft.commands.CommandSource;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.functions.CommandFunction;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.Tag;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundContainerSetContentPacket;
import net.minecraft.network.protocol.game.ServerboundChatCommandPacket;
import net.minecraft.network.protocol.game.ServerboundContainerClickPacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.ContainerLevelAccess;
import net.minecraft.world.inventory.CraftingMenu;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.UseAnim;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ComparatorBlock;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.RedstoneLampBlock;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.CrafterBlockEntity;
import net.minecraft.world.level.block.entity.HopperBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.IOUtilities;
import net.neoforged.neoforge.common.util.BlockSnapshot;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.fluids.FluidUtil;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.network.connection.ConnectionType;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.stream.Stream;
import java.util.UUID;

@GameTestHolder
@PrefixGameTestTemplate(false)
public final class ScriptContentGameTest {
    @GameTest(template = "fsmscriptinggametest.empty", templateNamespace = "lattice_javet",
            timeoutTicks = 300)
    @SuppressWarnings("removal")
    public static void registeredContentBehavesAndPersists(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        MinecraftServer server = level.getServer();
        ServerLevel initialNether = Objects.requireNonNull(server.getLevel(Level.NETHER), "Test dimension did not load");
        initialNether.setChunkForced(0, 0, true);
        initialNether.getChunk(0, 0);
        helper.assertTrue(DeviceRegistries.DEVICE.getOptional(id("ledger")).isPresent(),
                "Script device registry did not contain ledger, keys=" + DeviceRegistries.DEVICE.keySet());
        ResourceLocation markerId = id("marker");
        Block marker = BuiltInRegistries.BLOCK.getOptional(markerId).orElseThrow();
        Item blockItem = BuiltInRegistries.ITEM.getOptional(markerId).orElseThrow();
        Item gadget = BuiltInRegistries.ITEM.getOptional(id("gadget")).orElseThrow();
        Item channeler = BuiltInRegistries.ITEM.getOptional(id("channeler")).orElseThrow();
        Item documentItem = BuiltInRegistries.ITEM.getOptional(id("document")).orElseThrow();
        Item mistBucket = BuiltInRegistries.ITEM.getOptional(id("mist_bucket")).orElseThrow();
        helper.assertTrue(FluidUtil.getFluidContained(new ItemStack(mistBucket))
                        .filter(fluid -> fluid.getFluid() == BuiltInRegistries.FLUID.get(id("mist"))).isPresent(),
                "The generated bucket did not expose its fluid to native handlers");
        CreativeModeTab tab = BuiltInRegistries.CREATIVE_MODE_TAB.getOptional(id("workshop")).orElseThrow();
        tab.buildContents(new CreativeModeTab.ItemDisplayParameters(level.enabledFeatures(), true, level.registryAccess()));
        helper.assertTrue(tab.getIconItem().is(channeler) && tab.hasSearchBar()
                        && tab.getDisplayItems().stream().anyMatch(stack -> stack.is(channeler))
                        && tab.getDisplayItems().stream().anyMatch(stack -> stack.is(mistBucket)),
                "Script tab did not build its native creative inventory");
        Block locker = BuiltInRegistries.BLOCK.getOptional(id("locker")).orElseThrow();
        Holder<MobEffect> focus = BuiltInRegistries.MOB_EFFECT.getHolder(id("focus")).orElseThrow();
        EntityType<?> type = BuiltInRegistries.ENTITY_TYPE.getOptional(id("companion")).orElseThrow();
        LivingEntity original = (LivingEntity) type.create(level);
        EntityType<?> hunterType = BuiltInRegistries.ENTITY_TYPE.getOptional(id("hunter")).orElseThrow();
        Mob hunter = (Mob) hunterType.create(level);
        EntityType<?> workerType = BuiltInRegistries.ENTITY_TYPE.getOptional(id("worker")).orElseThrow();
        Mob worker = (Mob) workerType.create(level);
        Mob prey = EntityType.SHEEP.create(level);
        helper.assertTrue(original != null && original.getMaxHealth() == 34 && original.getHealth() == 34
                && original.getBbHeight() == 1.25F, "Script entity settings did not reach the native factory");
        helper.assertTrue(hunter != null && hunter.getAttributeValue(Attributes.ATTACK_DAMAGE) == 3
                && hunter.getAttributeValue(Attributes.FOLLOW_RANGE) == 10 && prey != null,
                "Script entity attributes for native AI were not installed");
        BlockState defaultState = marker.defaultBlockState();
        helper.assertTrue(defaultState.hasProperty(BlockStateProperties.HORIZONTAL_FACING)
                && defaultState.getValue(BlockStateProperties.HORIZONTAL_FACING) == Direction.EAST
                && defaultState.getLightEmission() == 0, "Script block did not apply its declared defaults");
        IntegerProperty power = (IntegerProperty) marker.getStateDefinition().getProperty("power");
        helper.assertTrue(blockItem instanceof BlockItem item && item.getBlock() == marker
                && gadget.getDefaultInstance().getMaxStackSize() == 8, "Native block item or custom item was not configured");
        ItemStack tool = channeler.getDefaultInstance();
        helper.assertTrue(tool.getDestroySpeed(Blocks.STONE.defaultBlockState()) == 6
                        && tool.isCorrectToolForDrops(Blocks.STONE.defaultBlockState())
                        && tool.getUseAnimation() == UseAnim.BOW, "Default tool component or held animation did not reach the item");
        helper.assertTrue(BuiltInRegistries.BLOCK.containsKey(id("gadget"))
                && BuiltInRegistries.ITEM.get(id("bad_stack")).getDefaultInstance().getMaxDamage() == 32,
                "Rejected definitions reserved a registry ID");
        helper.assertTrue(server.getPackRepository().getSelectedIds().contains("lattice/script-content/lattice-javet-test"),
                "Assets and data of the installed content pack were not enabled");
        helper.assertTrue(server.getPackRepository().getSelectedIds().contains("lattice/script-virtual/javet_content_test/compiled"),
                "The script-provided virtual data pack was not selected");
        int[] compiledResult = {0};
        CommandSourceStack compilerSource = server.createCommandSourceStack().withSuppressedOutput()
                .withCallback((success, value) -> { if (success) compiledResult[0] = value; });
        server.getCommands().performPrefixedCommand(compilerSource, "function javet_content_test:compiler_result");
        helper.assertTrue(compiledResult[0] == 42, "Minecraft did not execute the function compiled from a text source");
        compiledResult[0] = 0;
        server.getCommands().performPrefixedCommand(compilerSource, "function javet_content_test:binary_result");
        helper.assertTrue(compiledResult[0] == 73, "Minecraft did not execute the function published as base64");

        BlockPos pos = helper.absolutePos(new BlockPos(1, 1, 1));
        BlockPos next = pos.above(2);
        BlockPos weakLamp = pos.east();
        BlockPos strongLamp = pos.north(2);
        BlockPos unpoweredLamp = pos.south();
        BlockPos comparator = pos.west(2);
        BlockPos arena = new ChunkPos(pos).getBlockAt(5, pos.getY() + 6, 8);
        BlockPos crafterPos = pos.above(7);
        ServerPlayer player = ScriptTestPlayer.join(helper);
        Probe before = new Probe();
        Probe after = new Probe();
        String[] deviceId = new String[1];
        CompletableFuture<Suggestions> nativeSuggestions = new CompletableFuture<>();
        helper.startSequence().thenWaitUntil(() -> before.expect(helper, null, 0)).thenExecute(() -> {
            CommandSourceStack source = server.createCommandSourceStack().withEntity(player).withPosition(Vec3.atCenterOf(pos));
            server.getCommands().performPrefixedCommand(source, "lattice_script javet_content_verify_host");
            CommandDispatcher<CommandSourceStack> dispatcher = server.getCommands().getDispatcher();
            helper.assertTrue(dispatcher.parse("ksg_options east 99", source).getReader().canRead(),
                    "Brigadier accepted an out-of-bounds script command value");
            helper.assertTrue(dispatcher.parse("ksg_signal west,16,true", source).getReader().canRead(),
                    "Brigadier accepted an out-of-bounds custom argument field");
            helper.assertTrue(dispatcher.getCompletionSuggestions(dispatcher.parse("ksg_signal west,7,t", source)).join()
                            .getList().stream().map(Suggestion::getText).anyMatch("west,7,true"::equals),
                    "Brigadier did not complete the partial field in the custom argument");
            server.getCommands().performPrefixedCommand(source, "ksg_signal west,7,true");
            server.getCommands().performPrefixedCommand(source, "ksg_options east");
            server.getCommands().performPrefixedCommand(source, "ksg_options_alias north 3 true");
            helper.assertTrue(dispatcher.getRoot().getChild("ksg_operations").getCommand() == null,
                    "A command requiring a subcommand accepts an empty route");
            helper.assertTrue(dispatcher.getRoot().getChild("ksg_operations").getChild("station").getChild("list") != null,
                    "Shared literal prefixes did not retain all branches");
            server.getCommands().performPrefixedCommand(source, "ksg_operations station");
            server.getCommands().performPrefixedCommand(source, "ksg_ops station set 4");
            dispatcher.getCompletionSuggestions(dispatcher.parse("ksg_options n", source))
                    .whenComplete((result, failure) -> {
                        if (failure == null) nativeSuggestions.complete(result);
                        else nativeSuggestions.completeExceptionally(failure);
                    });
            BlockPos craftingPos = pos.above(6);
            level.setBlockAndUpdate(craftingPos, Blocks.CRAFTING_TABLE.defaultBlockState());
            CraftingMenu crafting = new CraftingMenu(127, player.getInventory(), ContainerLevelAccess.create(level, craftingPos)) {
                @Override public boolean stillValid(Player actor) { return true; }

                @Override
                public void clicked(int slot, int button, ClickType click, Player actor) {
                    if (slot == 2) player.closeContainer();
                    else super.clicked(slot, button, click, actor);
                }
            };
            player.containerMenu = crafting;
            crafting.getSlot(1).set(new ItemStack(Items.STICK));
            helper.assertTrue(crafting.getSlot(0).getItem().is(gadget), "Generated recipe was not usable in a native crafting menu");
            click(player, crafting, crafting.containerId + 1, 1, ItemStack.EMPTY);
            click(player, crafting, crafting.containerId, 110, ItemStack.EMPTY);
            click(player, crafting, crafting.containerId, 1, new ItemStack(Items.STICK));
            helper.assertTrue(crafting.getSlot(1).getItem().is(Items.STICK) && crafting.getCarried().isEmpty(),
                    "Interception did not preserve the native crafting input");
            click(player, crafting, crafting.containerId, 0, new ItemStack(gadget));
            helper.assertTrue(crafting.getCarried().is(gadget), "Vanilla crafting did not produce the scripted item");
            crafting.setCarried(ItemStack.EMPTY);
            crafting.getSlot(1).set(new ItemStack(Items.QUARTZ));
            helper.assertTrue(crafting.getSlot(0).getItem().isEmpty() && crafting.getSlot(1).getItem().is(Items.QUARTZ),
                    "Crafting interception left a collectible result or consumed the input");
            crafting.getSlot(1).set(ItemStack.EMPTY);
            level.setBlockAndUpdate(crafterPos, Blocks.CRAFTER.defaultBlockState());
            CrafterBlockEntity crafter = (CrafterBlockEntity) level.getBlockEntity(crafterPos);
            crafter.setItem(0, new ItemStack(Items.QUARTZ));
            level.scheduleTick(crafterPos, Blocks.CRAFTER, 1);
            click(player, crafting, crafting.containerId, 2, new ItemStack(Items.DIAMOND));
            helper.assertTrue(player.containerMenu == player.inventoryMenu, "The overriding menu did not close during its click");
            click(player, player.inventoryMenu, 0, -999, ItemStack.EMPTY);
            level.setBlockAndUpdate(craftingPos, Blocks.AIR.defaultBlockState());
            verifyCommandResults(helper, player, pos);

            BlockPos lootPos = pos.above(8);
            level.setBlockAndUpdate(lootPos, Blocks.DIRT.defaultBlockState());
            level.destroyBlock(lootPos, true, player);
            helper.assertTrue(dropped(level, lootPos, Items.DIAMOND) == 2 && dropped(level, lootPos, Items.DIRT) == 0
                            && dropped(level, lootPos, Items.EMERALD) == 0,
                    "Drop rules did not replace native dirt drops or retained a removed rule");
            level.setBlockAndUpdate(pos, Blocks.AIR.defaultBlockState());
            level.setBlockAndUpdate(pos.below(), Blocks.STONE.defaultBlockState());
            level.setBlockAndUpdate(pos.north(), Blocks.STONE.defaultBlockState());
            level.setBlockAndUpdate(weakLamp, Blocks.REDSTONE_LAMP.defaultBlockState());
            level.setBlockAndUpdate(strongLamp, Blocks.REDSTONE_LAMP.defaultBlockState());
            level.setBlockAndUpdate(unpoweredLamp, Blocks.REDSTONE_LAMP.defaultBlockState());
            level.setBlockAndUpdate(pos.west(), Blocks.STONE.defaultBlockState());
            level.setBlockAndUpdate(comparator.below(), Blocks.STONE.defaultBlockState());
            level.setBlockAndUpdate(comparator, Blocks.COMPARATOR.defaultBlockState().setValue(ComparatorBlock.FACING, Direction.EAST));
            player.setYRot(0);
            player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(blockItem));
            BlockHitResult placement = new BlockHitResult(Vec3.atCenterOf(pos.below()), Direction.UP, pos.below(), false);
            helper.assertTrue(player.getMainHandItem().useOn(new UseOnContext(player, InteractionHand.MAIN_HAND, placement))
                    .consumesAction() && level.getBlockState(pos).is(marker), "Vanilla block-item placement failed");
            BlockState placed = level.getBlockState(pos);
            helper.assertTrue(placed.getValue(BlockStateProperties.HORIZONTAL_FACING) == Direction.NORTH
                    && placed.rotate(Rotation.CLOCKWISE_90).getValue(BlockStateProperties.HORIZONTAL_FACING) == Direction.EAST
                    && placed.mirror(Mirror.LEFT_RIGHT).getValue(BlockStateProperties.HORIZONTAL_FACING) == Direction.SOUTH,
                    "Block placement, rotation or mirror ignored the configured facing");

            player.setItemInHand(InteractionHand.OFF_HAND, new ItemStack(gadget, 3));
            player.getInventory().tick();
            NeoForge.EVENT_BUS.post(new PlayerInteractEvent.RightClickItem(player, InteractionHand.OFF_HAND));
            NeoForge.EVENT_BUS.post(new PlayerInteractEvent.RightClickBlock(player, InteractionHand.OFF_HAND, pos,
                    new BlockHitResult(Vec3.atCenterOf(pos), Direction.UP, pos, false)));
            new ItemStack(gadget).onCraftedBy(level, player, 1);
            new ItemStack(blockItem).onCraftedBy(level, player, 1);
            player.setItemInHand(InteractionHand.OFF_HAND, new ItemStack(documentItem));
            NeoForge.EVENT_BUS.post(new PlayerInteractEvent.RightClickItem(player, InteractionHand.OFF_HAND));
            player.setItemInHand(InteractionHand.OFF_HAND, new ItemStack(mistBucket));
            player.getInventory().tick();
            NeoForge.EVENT_BUS.post(new PlayerInteractEvent.RightClickItem(player, InteractionHand.OFF_HAND));
            player.setItemInHand(InteractionHand.OFF_HAND, new ItemStack(channeler));
            helper.assertTrue(channeler.use(level, player, InteractionHand.OFF_HAND).getResult().consumesAction(),
                    "Custom held-use item could not begin native use");
            // Unlike a connected player, the embedded fixture has no server connection tick.
            for (int tick = 0; tick < 8; tick++) player.doTick();

            original.moveTo(pos.getX() + 0.5, pos.getY() + 1, pos.getZ() + 0.5);
            helper.assertTrue(level.addFreshEntity(original), "Custom entity failed to join the level");
            original.hurt(level.damageSources().generic(), 2);
            checkRejectedEntity(helper, level, type);
            for (int x = 0; x <= 4; x++) {
                for (int z = -1; z <= 1; z++) {
                    level.setBlockAndUpdate(arena.offset(x, 0, z), Blocks.STONE.defaultBlockState());
                }
            }
            hunter.moveTo(arena.getX() + 0.5, arena.getY() + 1, arena.getZ() + 0.5);
            prey.moveTo(arena.getX() + 3.5, arena.getY() + 1, arena.getZ() + 0.5);
            prey.setNoAi(true);
            helper.assertTrue(level.addFreshEntity(prey) && level.addFreshEntity(hunter), "Could not spawn native goal participants");
        }).thenWaitUntil(() -> {
            helper.assertTrue(hunter.getTarget() == prey, "Native selector did not select the declared sheep type"
                    + ", hunter ticks: " + hunter.tickCount + ", prey ticks: " + prey.tickCount);
        }).thenWaitUntil(() -> {
            helper.assertTrue(prey.getHealth() <= prey.getMaxHealth() - 3, "Native melee goal did not apply the declared attack damage");
        }).thenExecute(() -> {
            hunter.discard();
            prey.discard();
            worker.moveTo(arena.getX() + 0.5, arena.getY() + 1, arena.getZ() + 0.5);
            helper.assertTrue(level.addFreshEntity(worker), "Could not spawn the scripted navigation participant");
        }).thenWaitUntil(() -> {
            before.expect(helper, "scheduled_tick", 1);
            before.expect(helper, "spawn", 1);
            before.expect(helper, "device_api", 1);
            before.expect(helper, "device_create", 2);
            before.expect(helper, "device_change", 1);
            before.expect(helper, "device_attribute_add", 2);
            before.expect(helper, "device_attribute_remove", 1);
            before.expect(helper, "device_merge", 1);
            before.expect(helper, "device_remove", 1);
            before.expect(helper, "gameplay_api", 1);
            before.expect(helper, "dimension_lifecycle", 1);
            ServerLevel nether = server.getLevel(Level.NETHER);
            helper.assertTrue(nether != null && nether != initialNether
                            && nether.getForcedChunks().contains(ChunkPos.asLong(0, 0)),
                    "Dimension reload did not replace the native level and restore the persistent ticket");
            before.expect(helper, "workflow", 1);
            before.expect(helper, "server_started", 1);
            before.expect(helper, "native_optional", 1);
            before.expect(helper, "native_custom_argument", 1);
            before.expect(helper, "crafting_preview_menu", 1);
            before.expect(helper, "crafting_preview_crafter", 1);
            helper.assertTrue(((CrafterBlockEntity) level.getBlockEntity(crafterPos)).getItem(0).is(Items.QUARTZ),
                    "Crafter consumed the intercepted input");
            before.expect(helper, "native_alias", 1);
            before.expect(helper, "native_branch_parent", 1);
            before.expect(helper, "native_branch_set", 1);
            before.expect(helper, "command_intercept", 1);
            before.expect(helper, "first_craft_listener", 1);
            before.expect(helper, "last_craft_listener", 1);
            before.expect(helper, "block_drops", 1);
            before.expect(helper, "veto_spawn", 1);
            before.expect(helper, "document_use", 1);
            before.expect(helper, "mist_bucket_use", 1);
            before.expect(helper, "mist_bucket_inventory_tick", 1);
            before.expect(helper, "channeler_use_start", 1);
            before.expect(helper, "channeler_use_tick", 1);
            before.expect(helper, "channeler_finish", 1);
            before.expect(helper, "script_goal_start", 1);
            before.expect(helper, "script_goal_tick", 1);
            before.expect(helper, "script_goal_stop", 1);
            helper.assertTrue(nativeSuggestions.isDone() && nativeSuggestions.join().getList().stream()
                    .map(Suggestion::getText).toList().equals(java.util.List.of("north")), "Brigadier did not receive the script suggestion");
            before.expect(helper, "one_shot_task", 1);
            before.expect(helper, "repeat_task", 2);
            for (String hook : new String[]{"place", "block_load", "block_tick", "block_use", "entity_load",
                    "damage", "inventory_tick", "item_use", "craft", "block_item_craft", "patched", "state_change",
                    "entity_controls", "equipment_change", "effect_apply", "effect_remove", "effect_expire",
                    "mount_attempt", "dismount_attempt", "focus_apply", "focus_tick"}) {
                before.expect(helper, hook, 1);
            }
            helper.assertTrue(level.getBlockState(weakLamp).getValue(RedstoneLampBlock.LIT), "Weak output did not power its lamp");
            helper.assertTrue(level.getBlockState(strongLamp).getValue(RedstoneLampBlock.LIT), "Strong output did not reach its lamp through stone");
            helper.assertTrue(level.getBlockState(comparator).getSignal(level, comparator, Direction.EAST) == 12,
                    "Vanilla comparator did not read the configured analog output through stone");
        }).thenExecute(() -> {
            worker.discard();
            ItemStack changed = player.getInventory().getItem(7);
            helper.assertTrue(changed.is(channeler) && changed.getCount() == 2, "Component API did not update the player stack");
            ItemStack decoded = ItemStack.parse(server.registryAccess(), changed.save(server.registryAccess())).orElseThrow();
            RegistryFriendlyByteBuf wire = new RegistryFriendlyByteBuf(Unpooled.buffer(), server.registryAccess(), ConnectionType.NEOFORGE);
            try {
                ItemStack.STREAM_CODEC.encode(wire, changed);
                helper.assertTrue(ItemStack.matches(changed, decoded)
                                && ItemStack.matches(changed, ItemStack.STREAM_CODEC.decode(wire)),
                        "Changed item components did not survive saving or network encoding");
            } finally {
                wire.release();
            }
            ItemStack document = player.getInventory().getItem(8);
            helper.assertTrue(document.is(BuiltInRegistries.ITEM.get(id("document"))), "Document was not placed in the test inventory");
            ItemStack savedDocument = ItemStack.parse(server.registryAccess(), document.save(server.registryAccess())).orElseThrow();
            RegistryFriendlyByteBuf documentWire = new RegistryFriendlyByteBuf(Unpooled.buffer(), server.registryAccess(), ConnectionType.NEOFORGE);
            try {
                ItemStack.STREAM_CODEC.encode(documentWire, document);
                helper.assertTrue(ItemStack.matches(document, savedDocument)
                                && ItemStack.matches(document, ItemStack.STREAM_CODEC.decode(documentWire)),
                        "Document component did not survive save and network round trips");
            } finally {
                documentWire.release();
                player.getInventory().setItem(8, ItemStack.EMPTY);
            }
            channeler.use(level, player, InteractionHand.OFF_HAND);
            player.releaseUsingItem();
            deviceId[0] = before.deviceId();
            assertScriptDeviceData(helper, server, deviceId[0]);
            BlockState powered = level.getBlockState(pos);
            helper.assertTrue(powered.getValue(power) == 12 && powered.getLightEmission() == 12
                    && powered.getValue(BlockStateProperties.HORIZONTAL_FACING) == Direction.NORTH, "Invalid state or lighting after patch");
            helper.assertTrue(powered.getSignal(level, pos, Direction.WEST) == 12
                    && powered.getDirectSignal(level, pos, Direction.SOUTH) == 15
                    && !level.getBlockState(unpoweredLamp).getValue(RedstoneLampBlock.LIT), "Directional redstone output is incorrect");
            helper.assertTrue(NbtUtils.readBlockState(BuiltInRegistries.BLOCK.asLookup(), NbtUtils.writeBlockState(powered)) == powered,
                    "Custom properties did not survive a native state save");
            rollback(helper, level, captureReplacement(level, pos, powered.setValue(power, 4)));
            rollback(helper, level, captureReplacement(level, pos, Blocks.STONE.defaultBlockState()));
            helper.assertTrue(level.getBlockState(pos) == powered, "Block state did not survive rollback");
            BlockEntity storage = level.getBlockEntity(pos);
            helper.assertTrue(storage != null && storage.getPersistentData().getCompound("LatticeScript")
                    .getString("javet_content_test").contains("marker"), "Block data did not survive replacement rollback");
            level.scheduleTick(pos, marker, 1);
        }).thenWaitUntil(() -> {
            before.expect(helper, "scheduled_tick", 2);
            before.expect(helper, "channeler_use_stop", 1);
        }).thenExecute(() -> {
            before.exact(helper, "place", 1);
            before.exact(helper, "block_load", 1);
            before.exact(helper, "block_remove", 0);
            before.exact(helper, "state_change", 1);
            before.exact(helper, "entity_load", 1);

            BlockEntity storage = level.getBlockEntity(pos);
            CompoundTag blockData = storage.saveWithFullMetadata(level.registryAccess());
            storage.onChunkUnloaded();
            level.removeBlockEntity(pos);
            BlockEntity restoredStorage = BlockEntity.loadStatic(pos, level.getBlockState(pos), blockData, level.registryAccess());
            helper.assertTrue(restoredStorage != null && restoredStorage.getPersistentData().equals(storage.getPersistentData()),
                    "Custom block entity data did not survive NBT deserialization");
            level.getChunkAt(pos).addAndRegisterBlockEntity(restoredStorage);

            CompoundTag entityData = new CompoundTag();
            helper.assertTrue(original.save(entityData), "Custom entity did not save");
            original.setRemoved(Entity.RemovalReason.UNLOADED_TO_CHUNK);
            Entity restored = EntityType.loadEntityRecursive(entityData, level, Function.identity());
            helper.assertTrue(restored != null && restored.getUUID().equals(original.getUUID())
                    && level.addFreshEntity(restored), "Custom entity could not be reconstructed from NBT");
            helper.assertTrue(restored instanceof Mob mob && mob.isNoAi() && mob.getItemBySlot(EquipmentSlot.CHEST).is(Items.IRON_CHESTPLATE)
                    && mob.hasEffect(MobEffects.FIRE_RESISTANCE) && !mob.hasEffect(MobEffects.WATER_BREATHING) && mob.hasEffect(focus)
                    && Math.abs(mob.getAttributeValue(Attributes.MOVEMENT_SPEED) - 0.35) < 0.000001,
                    "Scripted equipment, AI, or effects were not present in native entity data");
        }).thenWaitUntil(() -> {
            before.expect(helper, "block_unload", 1);
            before.expect(helper, "block_load", 2);
            before.expect(helper, "entity_unload", 1);
            before.expect(helper, "entity_restored", 1);
            before.expect(helper, "focus_remove", 1);
            before.expect(helper, "focus_expire", 1);
        }).thenExecute(() -> {
            before.exact(helper, "spawn", 1);
            LivingEntity reloaded = (LivingEntity) level.getEntity(original.getUUID());
            helper.assertTrue(reloaded != null && !reloaded.hasEffect(focus)
                    && Math.abs(reloaded.getAttributeValue(Attributes.MOVEMENT_SPEED) - 0.25) < 0.000001,
                    "Expired effect left its movement modifier behind");
            level.getEntity(original.getUUID()).discard();
            commitReplacement(level, pos, Blocks.STONE.defaultBlockState());
        }).thenWaitUntil(() -> {
            before.expect(helper, "block_remove", 1);
            before.expect(helper, "entity_remove", 1);
            helper.assertTrue(!level.getBlockState(strongLamp).getValue(RedstoneLampBlock.LIT)
                    && level.getBlockState(comparator).getSignal(level, comparator, Direction.EAST) == 0,
                    "Committed removal did not clear strong and comparator power");
        }).thenExecute(() -> {
            helper.assertTrue(level.setBlockAndUpdate(pos, locker.defaultBlockState()), "Could not place the scripted locker");
            level.setBlockAndUpdate(pos.above(), Blocks.HOPPER.defaultBlockState());
            HopperBlockEntity hopper = (HopperBlockEntity) level.getBlockEntity(pos.above());
            hopper.setItem(0, new ItemStack(Items.APPLE));
            hopper.setCooldown(1);

            player.setPos(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 1.8);
            player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
            BlockHitResult hit = new BlockHitResult(Vec3.atCenterOf(pos), Direction.SOUTH, pos, false);
            helper.assertTrue(player.gameMode.useItemOn(player, level, ItemStack.EMPTY, InteractionHand.MAIN_HAND, hit)
                    .consumesAction() && player.containerMenu instanceof ChestMenu menu && menu.getRowCount() == 1
                    && menu.getContainer() == level.getBlockEntity(pos), "Using the locker did not open its native one-row menu");
            ChestMenu menu = (ChestMenu) player.containerMenu;
            menu.getSlot(4).set(new ItemStack(Items.STICK));
            menu.getSlot(5).set(new ItemStack(Items.CARROT));
            click(player, menu, menu.containerId, 4, new ItemStack(Items.STICK));
            helper.assertTrue(menu.getCarried().isEmpty() && menu.getSlot(4).getItem().is(Items.STICK),
                    "Script did not cancel the matching native menu click");
            assertMenuResynchronized(helper, player, menu);
            click(player, menu, menu.containerId, 5, new ItemStack(Items.CARROT));
            helper.assertTrue(menu.getCarried().is(Items.CARROT) && menu.getSlot(5).getItem().isEmpty(),
                    "Unmatched menu click did not complete normally");
            menu.setCarried(ItemStack.EMPTY);
            menu.getSlot(4).set(ItemStack.EMPTY);
        }).thenWaitUntil(() -> {
            for (String hook : new String[]{"locker_exercised", "locker_transfer", "locker_hopper", "blocked_click", "completed_click"}) {
                before.expect(helper, hook, 1);
            }
            before.expect(helper, "native_craft_switched", 1);
            before.expect(helper, "player_inventory_click", 1);
            before.expect(helper, "native_command_success", 1);
            before.expect(helper, "native_command_player", 1);
            before.expect(helper, "native_command_parse_failure", 1);
            before.expect(helper, "native_command_execution_failure", 1);
            before.expect(helper, "native_command_cancelled", 1);
            before.expect(helper, "native_command_fork", 1);
            before.expect(helper, "native_command_function", 1);
            before.expect(helper, "function_command_result", 2);
            before.expect(helper, "prop_spawn", 1);
            before.expect(helper, "projectile_hit", 1);
            before.expect(helper, "native_entity_types", 1);
            for (String hook : new String[]{"locker_open", "locker_close", "menu_open", "menu_close"}) before.expect(helper, hook, 2);
        }).thenExecute(() -> {
            before.exact(helper, "native_craft_before", 3);
            before.exact(helper, "native_craft_complete", 1);
            before.exact(helper, "native_craft_switched", 1);
            before.exact(helper, "native_command_fork", 1);
            before.exact(helper, "function_command_result", 2);
            before.exact(helper, "projectile_hit", 1);
            before.exact(helper, "blocked_click", 1);
            before.exact(helper, "completed_click", 1);
            helper.assertTrue(player.containerMenu == player.inventoryMenu, "Script left the container open");
            assertLocker(helper, gadget, level.getBlockEntity(pos));
            helper.assertTrue(level.getBlockState(pos).getAnalogOutputSignal(level, pos) > 0,
                    "Scripted locker did not emit its inventory fullness");

            BlockEntity oldLocker = level.getBlockEntity(pos);
            CompoundTag saved = oldLocker.saveWithFullMetadata(level.registryAccess());
            level.removeBlockEntity(pos);
            BlockEntity rebuilt = BlockEntity.loadStatic(pos, level.getBlockState(pos), saved, level.registryAccess());
            assertLocker(helper, gadget, rebuilt);
            level.getChunkAt(pos).addAndRegisterBlockEntity(rebuilt);
            rollback(helper, level, captureReplacement(level, pos, Blocks.STONE.defaultBlockState()));
            assertLocker(helper, gadget, level.getBlockEntity(pos));
            helper.assertTrue(dropped(level, pos, gadget) == 0, "Restoring a captured block spilled its inventory");

            commitReplacement(level, pos, Blocks.STONE.defaultBlockState());
            helper.assertTrue(level.setBlockAndUpdate(pos, locker.defaultBlockState())
                    && level.getBlockEntity(pos) instanceof Container replacement && replacement.isEmpty(),
                    "Could not put a new empty locker at the same position");
        }).thenWaitUntil(() -> {
            helper.assertTrue(dropped(level, pos, gadget) == 3
                    && dropped(level, pos, Items.APPLE) == 1 && dropped(level, pos, Items.CARROT) == 1,
                    "Committing a captured removal did not spill the expected inventory once");
        }).thenExecute(() -> {
            before.exact(helper, "one_shot_task", 1);
            before.exact(helper, "repeat_task", 2);
            server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), "lattice_script javet_content_delete_device");
        }).thenWaitUntil(() -> before.expect(helper, "device_deleted", 1)).thenExecute(() -> {
            CustomSavedDataManager saves = Lattice.getBean(CustomSavedDataManager.class);
            Path root = saves.getLevelPath(server);
            deviceStore(saves).save(root, server.registryAccess());
            IOUtilities.waitUntilIOWorkerComplete();
            helper.assertTrue(Files.notExists(root.resolve("devices").resolve(deviceId[0] + ".dat")),
                    "Removing a script device did not delete its .dat file");
            level.setBlockAndUpdate(pos, Blocks.STONE.defaultBlockState());
            Lattice.getBean(ResourceSystem.class).onServerReloading(server);
            helper.assertTrue(level.setBlockAndUpdate(next, marker.defaultBlockState()), "Could not place block during reload");
        }).thenWaitUntil(() -> {
            after.expect(helper, "place", 1);
            after.expect(helper, "block_load", 1);
            after.expect(helper, "block_tick", 1);
        }).thenExecute(() -> {
            after.exact(helper, "spawn", 0);
            after.exact(helper, "block_remove", 0);
            server.getPlayerList().remove(player);
        }).thenSucceed();
    }

    private static void click(ServerPlayer player, AbstractContainerMenu menu, int containerId, int slot, ItemStack predicted) {
        player.connection.handleContainerClick(new ServerboundContainerClickPacket(containerId, menu.getStateId(), slot,
                0, ClickType.PICKUP, predicted, Int2ObjectMaps.singleton(slot, ItemStack.EMPTY)));
    }

    private static void assertMenuResynchronized(GameTestHelper helper, ServerPlayer player, AbstractContainerMenu menu) {
        EmbeddedChannel connection = (EmbeddedChannel) player.connection.getConnection().channel();
        connection.flushOutbound();
        connection.runPendingTasks();
        ClientboundContainerSetContentPacket latest = null;
        Object outgoing;
        while ((outgoing = connection.readOutbound()) != null) {
            if (outgoing instanceof ClientboundContainerSetContentPacket packet && packet.getContainerId() == menu.containerId) {
                latest = packet;
            }
        }
        helper.assertTrue(latest != null && latest.getStateId() == menu.getStateId()
                        && latest.getItems().get(4).is(Items.STICK) && latest.getCarriedItem().isEmpty(),
                "The client did not receive the authoritative slot and cursor when its prediction was rejected");
    }

    private static void verifyCommandResults(GameTestHelper helper, ServerPlayer player, BlockPos pos) {
        ServerLevel level = helper.getLevel();
        MinecraftServer server = level.getServer();
        CommandSourceStack source = server.createCommandSourceStack();
        int[] nativeCallback = new int[1];
        server.getCommands().performPrefixedCommand(source.withCallback((success, value) -> {
            if (success) nativeCallback[0] += value;
        }), "return 17");
        helper.assertTrue(nativeCallback[0] == 17, "The observer replaced the existing Minecraft result consumer");
        player.connection.handleChatCommand(new ServerboundChatCommandPacket("list"));
        server.getCommands().performPrefixedCommand(source, "time query command_result_probe");
        server.getCommands().performPrefixedCommand(source, "data get entity @e[tag=ksg_empty_probe,limit=1]");
        server.getCommands().performPrefixedCommand(source, "return 23");

        ArmorStand first = Objects.requireNonNull(EntityType.ARMOR_STAND.create(level));
        ArmorStand second = Objects.requireNonNull(EntityType.ARMOR_STAND.create(level));
        for (ArmorStand stand : new ArmorStand[]{first, second}) {
            stand.addTag("ksg_command_probe");
            stand.setPos(pos.getX() + 0.5, pos.getY() + 1, pos.getZ() + 0.5);
            helper.assertTrue(level.addFreshEntity(stand), "Could not spawn a command fork target");
        }
        try {
            server.getCommands().performPrefixedCommand(source,
                    "execute as @e[type=minecraft:armor_stand,tag=ksg_command_probe] run execute if entity @s");
        } finally {
            first.discard();
            second.discard();
        }
        CommandFunction<CommandSourceStack> function = server.getFunctions().get(id("command_result")).orElseThrow();
        server.getCommands().performPrefixedCommand(source, "function javet_content_test:command_result");
        server.getFunctions().execute(function, source);
    }

    private static void assertLocker(GameTestHelper helper, Item gadget, BlockEntity storage) {
        helper.assertTrue(storage instanceof Container, "Scripted locker has no native container");
        Container locker = (Container) storage;
        ItemStack stored = locker.getItem(1);
        CustomData data = stored.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY);
        helper.assertTrue(locker.getContainerSize() == 9 && locker.getItem(0).is(Items.APPLE)
                && stored.is(gadget) && stored.getCount() == 3
                && data.copyTag().toString().contains("content test")
                && locker.getItem(3).is(Items.CARROT) && locker.getItem(3).getCount() == 1,
                "Native inventory did not preserve script changes or item components");
    }

    private static int dropped(ServerLevel level, BlockPos pos, Item item) {
        int count = 0;
        for (ItemEntity drop : level.getEntitiesOfClass(ItemEntity.class, new AABB(pos).inflate(2))) {
            if (drop.getItem().is(item)) count += drop.getItem().getCount();
        }
        return count;
    }

    private static void commitReplacement(ServerLevel level, BlockPos pos, BlockState replacement) {
        BlockSnapshot committed = captureReplacement(level, pos, replacement);
        replacement.onPlace(level, pos, committed.getState(), false);
        level.markAndNotifyBlock(pos, level.getChunkAt(pos), committed.getState(), replacement, committed.getFlags(), 512);
    }

    private static void checkRejectedEntity(GameTestHelper helper, ServerLevel level, EntityType<?> type) {
        Entity rejected = type.create(level);
        Consumer<EntityJoinLevelEvent> cancel = event -> {
            if (event.getEntity() == rejected) event.setCanceled(true);
        };
        NeoForge.EVENT_BUS.addListener(cancel);
        try {
            level.addLegacyChunkEntities(Stream.of(rejected));
            helper.assertTrue(level.getEntity(rejected.getUUID()) == null, "Cancelled entity joined the level");
        } finally {
            NeoForge.EVENT_BUS.unregister(cancel);
        }
    }

    private static void rollback(GameTestHelper helper, ServerLevel level, BlockSnapshot snapshot) {
        level.restoringBlockSnapshots = true;
        try {
            helper.assertTrue(snapshot.restore(), "Could not restore a cancelled block change");
        } finally {
            level.restoringBlockSnapshots = false;
        }
    }

    private static BlockSnapshot captureReplacement(ServerLevel level, BlockPos pos, BlockState replacement) {
        level.captureBlockSnapshots = true;
        try {
            level.setBlockAndUpdate(pos, replacement);
            return level.capturedBlockSnapshots.getFirst();
        } finally {
            level.captureBlockSnapshots = false;
            level.capturedBlockSnapshots.clear();
        }
    }

    private static ResourceLocation id(String path) { return ResourceLocation.fromNamespaceAndPath("javet_content_test", path); }

    private static void assertScriptDeviceData(GameTestHelper helper, MinecraftServer server, String deviceId) {
        UUID id = UUID.fromString(deviceId);
        GlobalDeviceManager devices = Lattice.getBean(GlobalDeviceManager.class);
        List<DeviceAttribute> persistent = devices.getAttributes(id).stream()
                .filter(candidate -> candidate.getType().persistent()).toList();
        helper.assertTrue(persistent.size() == 2, "The source device's persistent attribute was lost");
        DeviceAttribute attribute = persistent.getFirst();
        CustomSavedDataManager saves = Lattice.getBean(CustomSavedDataManager.class);
        Path root = saves.getLevelPath(server);
        GlobalDeviceSavedData.Customized store = deviceStore(saves);
        GlobalDeviceSavedData savedData = store.get(deviceId);
        helper.assertTrue(savedData != null, "Script-created device has no saved data");

        savedData.setDirty(false);
        devices.removeAttribute(id, attribute);
        helper.assertTrue(savedData.isDirty(), "Removing a device attribute did not mark its .dat file dirty");
        savedData.setDirty(false);
        devices.addAttribute(id, attribute);
        helper.assertTrue(savedData.isDirty(), "Adding a device attribute did not mark its .dat file dirty");

        CompoundTag serialized = savedData.save(new CompoundTag(), server.registryAccess());
        ListTag attributes = serialized.getList("attributes", Tag.TAG_COMPOUND);
        helper.assertTrue(attributes.size() == 2, "Script device attributes were not encoded in saved NBT");
        for (int index = 0; index < attributes.size(); index++) {
            helper.assertTrue(attributes.getCompound(index).getString("type").equals("javet_content_test:owner"),
                    "Unexpected persisted device attribute type");
        }

        store.save(root, server.registryAccess());
        IOUtilities.waitUntilIOWorkerComplete();
        helper.assertTrue(Files.isRegularFile(root.resolve("devices").resolve(deviceId + ".dat")),
                "Saving the device store did not write a .dat file");
        GlobalDeviceSavedData.Customized reopened = new GlobalDeviceSavedData.Customized(devices, root,
                server.registryAccess(), server.getFixerUpper());
        GlobalDeviceSavedData fromDisk = reopened.get(deviceId);
        helper.assertTrue(fromDisk != null, "The merged device was not reloaded from disk");
        String persisted = fromDisk.create().save(new CompoundTag()).getString("value");
        helper.assertTrue(persisted.contains("\"revision\":1") && persisted.contains("\"imported\":\"source-data\""),
                "The merged script device data did not survive a read from disk");
        AttributeIndex restored = new AttributeIndex();
        restored.reindex(Map.of(id, fromDisk));
        for (DeviceAttribute original : persistent) {
            helper.assertTrue(restored.queryAttribute(original).equals(List.of(id)),
                    "The attribute index could not be rebuilt from persisted device data");
        }
        helper.assertTrue(fromDisk.save(new CompoundTag(), server.registryAccess()).getList("attributes", Tag.TAG_COMPOUND).size() == 2,
                "Transient device attributes were written to disk");
    }

    private static GlobalDeviceSavedData.Customized deviceStore(CustomSavedDataManager saves) {
        GlobalDeviceManager devices = Lattice.getBean(GlobalDeviceManager.class);
        return saves.get(GlobalDeviceSavedData.Customized.class,
                (path, registries, fixer) -> new GlobalDeviceSavedData.Customized(devices, path, registries, fixer));
    }

    private static final class Probe implements CommandSource {
        private JsonObject result;
        private int lastRequest = Integer.MIN_VALUE / 2;

        void expect(GameTestHelper helper, String hook, int expected) {
            MinecraftServer server = helper.getLevel().getServer();
            if (server.getTickCount() - lastRequest >= 4) {
                lastRequest = server.getTickCount();
                server.getCommands().performPrefixedCommand(server.createCommandSourceStack().withSource(this),
                        "lattice_script javet_content_probe");
            }
            helper.assertTrue(result != null, "Waiting for installed content package");
            helper.assertTrue(result.get("failure").getAsString().isEmpty(), result.get("failure").getAsString());
            if (hook != null) helper.assertTrue(count(hook) >= expected, "Waiting for " + hook + ", received " + result);
        }

        void exact(GameTestHelper helper, String hook, int expected) {
            helper.assertTrue(count(hook) == expected, "Unexpected " + hook + " count in " + result);
        }

        String deviceId() { return result.get("deviceId").getAsString(); }

        private int count(String hook) {
            JsonObject hooks = result.getAsJsonObject("hooks");
            return hooks.has(hook) ? hooks.get(hook).getAsInt() : 0;
        }

        @Override public void sendSystemMessage(Component message) {
            if (message.getString().startsWith("{")) result = JsonParser.parseString(message.getString()).getAsJsonObject();
        }

        @Override public boolean acceptsSuccess() { return true; }
        @Override public boolean acceptsFailure() { return false; }
        @Override public boolean shouldInformAdmins() { return false; }
    }
}
