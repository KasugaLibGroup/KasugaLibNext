package cn.kycraft.lattice.scripting.game;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.serialization.JsonOps;
import cn.kycraft.lattice.scripting.ScriptException;
import cn.kycraft.lattice.scripting.security.Api;
import cn.kycraft.lattice.scripting.value.ReusableScriptHandle;
import cn.kycraft.lattice.scripting.value.ScriptFunction;
import cn.kycraft.lattice.scripting.value.ScriptValue;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.TagKey;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageType;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.level.levelgen.feature.ConfiguredFeature;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.LootTable;
import net.minecraft.world.level.storage.loot.parameters.LootContextParam;
import net.minecraft.world.level.storage.loot.parameters.LootContextParamSet;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.Comparator;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentSkipListMap;

/** Provides common gameplay queries and reusable script callback helpers. */
public final class ScriptGameplayData implements ReusableScriptHandle {
    private final ScriptGame game;
    private final GameHandles<ResourceLocation, ScriptRegistry> registries = new GameHandles<>();
    private final Map<Integer, ScriptDropRule> dropRules = new ConcurrentSkipListMap<>();
    private int nextRule;

    ScriptGameplayData(ScriptGame game) { this.game = game; }

    @Api public int dropRule(ScriptValue options) throws ScriptException {
        game.requireOwner();
        game.runtime.server();
        if (dropRules.size() >= 32 || nextRule == Integer.MAX_VALUE) throw new IllegalStateException("Too many script drop rules");
        ScriptDropRule rule = ScriptDropRule.parse(GameData.object(options));
        int id = ++nextRule;
        dropRules.put(id, rule);
        return id;
    }

    @Api public boolean removeDropRule(int id) {
        game.requireOwner();
        return dropRules.remove(id) != null;
    }

    void matchingDrops(ServerLevel level, boolean block, ResourceLocation type, List<ScriptDropRule> matched) {
        for (ScriptDropRule rule : dropRules.values()) if (rule.matches(level, block, type)) matched.add(rule);
    }

    boolean hasDropRules() { return !dropRules.isEmpty(); }

    @Api public void recipes(String namespace, int limit, ScriptFunction callback) throws ScriptException {
        checkLimit(limit);
        game.call(callback, () -> game.runtime.server().getRecipeManager().getRecipeIds()
                .filter(id -> namespace.isEmpty() || id.getNamespace().equals(namespace))
                .sorted().limit(limit).map(ResourceLocation::toString).toList());
    }

    @Api public void recipe(String id, ScriptFunction callback) throws ScriptException {
        ResourceLocation key = GameData.id(id);
        game.call(callback, () -> {
            MinecraftServer server = game.runtime.server();
            RecipeHolder<?> holder = server.getRecipeManager().byKey(key).orElse(null);
            if (holder == null) return null;
            return GameData.decode(GameData.encodeJson(Recipe.CODEC.encodeStart(
                    server.registryAccess().createSerializationContext(JsonOps.INSTANCE), holder.value()).getOrThrow(), 262_144));
        });
    }

    @Api public void matchCrafting(String dimension, int width, int height, ScriptValue slots, ScriptFunction done)
            throws ScriptException {
        ResourceLocation world = GameData.id(dimension);
        JsonElement grid = GameData.json(slots, 16_384);
        if (width < 1 || width > 3 || height < 1 || height > 3
                || !grid.isJsonArray() || grid.getAsJsonArray().size() != width * height) {
            throw new IllegalArgumentException("Expected a 1–3 by 1–3 crafting grid in row order");
        }
        game.call(done, () -> {
            ServerLevel level = game.runtime.level(world);
            List<ItemStack> input = new ArrayList<>(width * height);
            for (JsonElement entry : grid.getAsJsonArray()) {
                ItemStack stack = entry.isJsonNull() ? ItemStack.EMPTY
                        : ItemStack.STRICT_CODEC.parse(level.registryAccess().createSerializationContext(JsonOps.INSTANCE), entry).getOrThrow();
                input.add(stack);
            }
            CraftingInput.Positioned positioned = CraftingInput.ofPositioned(width, height, input);
            CraftingInput normalized = positioned.input();
            RecipeHolder<CraftingRecipe> match = level.getRecipeManager().getRecipeFor(RecipeType.CRAFTING, normalized, level).orElse(null);
            if (match == null) return null;
            CraftingRecipe recipe = match.value();
            List<Map<String, Object>> remaining = new ArrayList<>(width * height);
            List<ItemStack> nativeRemaining = recipe.getRemainingItems(normalized);
            for (int row = 0; row < height; row++) {
                for (int column = 0; column < width; column++) {
                    int x = column - positioned.left();
                    int y = row - positioned.top();
                    ItemStack stack = x < 0 || x >= normalized.width() || y < 0 || y >= normalized.height()
                            ? ItemStack.EMPTY : nativeRemaining.get(x + y * normalized.width());
                    remaining.add(ScriptItem.snapshot(stack));
                }
            }
            return Map.of("id", match.id().toString(), "result", ScriptItem.snapshot(recipe.assemble(normalized, level.registryAccess())),
                    "remaining", remaining);
        });
    }

    @Api public void placeBlockFeature(String dimension, String id, int x, int y, int z, ScriptFunction done)
            throws ScriptException {
        ResourceLocation world = GameData.id(dimension);
        ResourceKey<ConfiguredFeature<?, ?>> key = ResourceKey.create(Registries.CONFIGURED_FEATURE, GameData.id(id));
        BlockPos origin = new BlockPos(x, y, z);
        game.call(done, () -> {
            ServerLevel level = game.runtime.level(world);
            ScriptGameRuntime.requireLoaded(level, origin);
            ConfiguredFeature<?, ?> feature = level.registryAccess().registryOrThrow(Registries.CONFIGURED_FEATURE)
                    .getOptional(key).orElseThrow(() -> new IllegalArgumentException("Unknown configured feature: " + id));
            if (!(feature.config() instanceof ScriptBlockFeature.Configuration config)) {
                throw new IllegalArgumentException("Expected a script block feature");
            }
            for (ScriptBlockFeature.Placement placement : config.placements()) {
                ScriptGameRuntime.requireLoaded(level, origin.offset(placement.offset()));
            }
            return feature.place(level, level.getChunkSource().getGenerator(), level.getRandom(), origin);
        });
    }

    @Api public void tag(String registry, String id, int limit, ScriptFunction callback) throws ScriptException {
        ResourceLocation type = GameData.id(registry);
        ResourceLocation key = GameData.id(id);
        checkLimit(limit);
        game.call(callback, () -> tag(registry(type), key, limit));
    }

    @Api public void lootTables(String namespace, int limit, ScriptFunction callback) throws ScriptException {
        checkLimit(limit);
        game.call(callback, () -> game.runtime.server().reloadableRegistries().getKeys(Registries.LOOT_TABLE).stream()
                .filter(id -> namespace.isEmpty() || id.getNamespace().equals(namespace))
                .sorted().limit(limit).map(ResourceLocation::toString).toList());
    }

    @Api public void rollLoot(String dimension, String id, Number x, Number y, Number z,
                              ScriptValue context, ScriptFunction callback) throws ScriptException {
        ResourceLocation world = GameData.id(dimension);
        ResourceKey<LootTable> lootId = ResourceKey.create(Registries.LOOT_TABLE, GameData.id(id));
        LootOptions options = LootOptions.parse(GameData.json(context, 16_384));
        Vec3 origin = GameData.vector(x, y, z);
        game.call(callback, () -> {
            ServerLevel level = game.runtime.level(world);
            BlockPos pos = BlockPos.containing(origin);
            ScriptGameRuntime.requireLoaded(level, pos);
            LootTable table = level.getServer().reloadableRegistries().get().registryOrThrow(Registries.LOOT_TABLE)
                    .getOptional(lootId).orElseThrow(() -> new IllegalArgumentException("Unknown loot table: " + id));
            return table.getRandomItems(options.params(level, origin, pos, table.getParamSet())).stream()
                    .limit(256).map(ScriptItem::snapshot).toList();
        });
    }

    @Api public void entries(String registry, String namespace, int limit, ScriptFunction callback) throws ScriptException {
        ResourceLocation type = GameData.id(registry);
        checkLimit(limit);
        game.call(callback, () -> registry(type).keySet().stream()
                .filter(id -> namespace.isEmpty() || id.getNamespace().equals(namespace))
                .sorted().limit(limit).map(ResourceLocation::toString).toList());
    }

    @Api public ScriptRegistry registry(String id) {
        game.requireOwner();
        game.runtime.server();
        return registries.get(GameData.id(id), key -> new ScriptRegistry(game, key));
    }

    private Registry<?> registry(ResourceLocation type) {
        MinecraftServer server = game.runtime.server();
        Registry<?> registry = server.registryAccess().registry(ResourceKey.createRegistryKey(type)).orElse(null);
        if (registry != null) return registry;
        return BuiltInRegistries.REGISTRY.getOptional(type)
                .orElseThrow(() -> new IllegalArgumentException("Unknown registry: " + type));
    }

    private static <T> List<String> tag(Registry<T> registry, ResourceLocation id, int limit) {
        return registry.getTag(TagKey.create(registry.key(), id)).stream().flatMap(net.minecraft.core.HolderSet.Named::stream)
                .map(holder -> holder.unwrapKey().orElseThrow().location())
                .sorted(Comparator.naturalOrder()).limit(limit).map(ResourceLocation::toString).toList();
    }

    static void checkLimit(int limit) {
        if (limit < 1 || limit > 4096) throw new IllegalArgumentException("Registry result limit must be 1–4096");
    }

    private record LootOptions(@Nullable ResourceLocation tool, @Nullable UUID subject, @Nullable UUID lastDamagePlayer,
                               @Nullable UUID attacker, @Nullable UUID directAttacker, @Nullable ResourceLocation damageType,
                               @Nullable Float explosionRadius, @Nullable Integer enchantmentLevel,
                               @Nullable Boolean enchantmentActive, float luck) {
        static LootOptions parse(JsonElement value) {
            JsonObject fields = new JsonObject();
            if (value.isJsonPrimitive() && value.getAsJsonPrimitive().isString()) {
                fields.add("tool", value);
            } else if (value.isJsonObject()) {
                fields = value.getAsJsonObject();
            } else {
                throw new IllegalArgumentException("Expected a tool ID or a loot context");
            }
            ScriptContentDefinitions.Options options = new ScriptContentDefinitions.Options(fields);
            String tool = options.string("tool", "");
            String damage = options.string("damageType", "");
            LootOptions result = new LootOptions(
                    tool.isEmpty() ? null : GameData.id(tool),
                    uuid(options.string("subject", "")), uuid(options.string("lastDamagePlayer", "")),
                    uuid(options.string("attacker", "")), uuid(options.string("directAttacker", "")),
                    damage.isEmpty() ? null : GameData.id(damage),
                    fields.has("explosionRadius") ? options.number("explosionRadius", 0, Float.MIN_NORMAL, Float.MAX_VALUE) : null,
                    fields.has("enchantmentLevel") ? options.integer("enchantmentLevel", 0, 0, 255) : null,
                    fields.has("enchantmentActive") ? options.flag("enchantmentActive", false) : null,
                    options.number("luck", 0, -Float.MAX_VALUE, Float.MAX_VALUE));
            options.finish();
            return result;
        }

        LootParams params(ServerLevel level, Vec3 origin, BlockPos pos, LootContextParamSet allowed) {
            LootParams.Builder params = new LootParams.Builder(level).withLuck(luck);
            put(params, allowed, LootContextParams.ORIGIN, origin);
            if (allowed.isAllowed(LootContextParams.BLOCK_STATE)) {
                params.withParameter(LootContextParams.BLOCK_STATE, level.getBlockState(pos));
            }
            if (allowed.isAllowed(LootContextParams.BLOCK_ENTITY)) {
                params.withOptionalParameter(LootContextParams.BLOCK_ENTITY, level.getBlockEntity(pos));
            }
            if (allowed.isAllowed(LootContextParams.TOOL)) {
                params.withParameter(LootContextParams.TOOL, tool == null ? ItemStack.EMPTY : new ItemStack(ScriptItem.resolve(tool)));
            }
            Entity causing = entity(level, attacker);
            Entity direct = entity(level, directAttacker);
            put(params, allowed, LootContextParams.THIS_ENTITY, entity(level, subject));
            put(params, allowed, LootContextParams.ATTACKING_ENTITY, causing);
            put(params, allowed, LootContextParams.DIRECT_ATTACKING_ENTITY, direct);
            if (lastDamagePlayer != null) {
                if (!(entity(level, lastDamagePlayer) instanceof Player player)) {
                    throw new IllegalArgumentException("Last damage player must be an online player in the loot dimension");
                }
                put(params, allowed, LootContextParams.LAST_DAMAGE_PLAYER, player);
            }
            if (damageType != null && allowed.isAllowed(LootContextParams.DAMAGE_SOURCE)) {
                ResourceKey<DamageType> key = ResourceKey.create(Registries.DAMAGE_TYPE, damageType);
                params.withParameter(LootContextParams.DAMAGE_SOURCE, new DamageSource(
                        level.registryAccess().registryOrThrow(Registries.DAMAGE_TYPE).getHolderOrThrow(key), direct, causing));
            }
            put(params, allowed, LootContextParams.EXPLOSION_RADIUS, explosionRadius);
            put(params, allowed, LootContextParams.ENCHANTMENT_LEVEL, enchantmentLevel);
            put(params, allowed, LootContextParams.ENCHANTMENT_ACTIVE, enchantmentActive);
            return params.create(allowed);
        }

        private static @Nullable UUID uuid(String value) { return value.isEmpty() ? null : UUID.fromString(value); }

        private static @Nullable Entity entity(ServerLevel level, @Nullable UUID id) {
            if (id == null) return null;
            Entity entity = level.getEntity(id);
            if (entity == null || entity.isRemoved()) throw new IllegalArgumentException("Loot entity is unavailable: " + id);
            return entity;
        }

        private static <T> void put(LootParams.Builder params, LootContextParamSet allowed, LootContextParam<T> parameter,
                                    @Nullable T value) {
            if (value != null && allowed.isAllowed(parameter)) params.withParameter(parameter, value);
        }
    }
}
