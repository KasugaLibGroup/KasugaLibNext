package cn.kycraft.lattice.scripting.game;

import com.google.gson.JsonObject;
import cn.kycraft.lattice.registration.minecraft.block.shape.ShapeSlot;
import cn.kycraft.lattice.rendering.models.mc.dynamic.fsm.FsmAnimatedModel;
import cn.kycraft.lattice.scripting.ScriptException;
import cn.kycraft.lattice.scripting.security.Api;
import cn.kycraft.lattice.scripting.value.ReusableScriptHandle;
import cn.kycraft.lattice.scripting.value.ScriptFunction;
import cn.kycraft.lattice.scripting.value.ScriptValue;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.BucketPickup;
import net.minecraft.world.level.block.LiquidBlockContainer;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.Property;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.Nullable;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class ScriptBlock implements ReusableScriptHandle {
    private final ScriptGame game;
    private final ResourceLocation dimension;
    private final BlockPos position;

    ScriptBlock(ScriptGame game, ResourceLocation dimension, BlockPos position) {
        this.game = game;
        this.dimension = dimension;
        this.position = position;
    }

    @Api public void animation(ScriptFunction done) throws ScriptException {
        game.call(done, () -> ScriptContentAnimation.snapshot(animationModel()));
    }

    @Api public void setAnimationParameter(String id, ScriptValue value, ScriptFunction done) throws ScriptException {
        ScriptContentAnimation.set(game, this::animationModel, id, value, done);
    }

    @Api public void animationParameter(String id, ScriptFunction done) throws ScriptException {
        ScriptContentAnimation.get(game, this::animationModel, id, done);
    }

    private @Nullable FsmAnimatedModel animationModel() {
        BlockEntity tile = level().getBlockEntity(position);
        if (tile instanceof ScriptContentBlock.Storage storage) return storage.animation();
        return null;
    }

    @Api public String dimension() { return dimension.toString(); }
    @Api public int x() { return position.getX(); }
    @Api public int y() { return position.getY(); }
    @Api public int z() { return position.getZ(); }

    @Api
    public ScriptInventory inventory() { return game.items().blockInventory(dimension, position, null); }

    @Api
    public ScriptInventory inventory(String side) {
        return game.items().blockInventory(dimension, position, ScriptItems.side(side));
    }

    @Api
    public void get(ScriptFunction callback) throws ScriptException {
        game.call(callback, () -> snapshot(dimension, position, level().getBlockState(position)));
    }

    @Api
    public void getRedstone(ScriptFunction callback) throws ScriptException {
        game.call(callback, () -> level().getBestNeighborSignal(position));
    }

    @Api
    public void shape(String slot, ScriptFunction callback) throws ScriptException {
        ShapeSlot kind = ScriptBlockShapes.slot(slot);
        game.call(callback, () -> {
            ServerLevel level = level();
            BlockState state = level.getBlockState(position);
            VoxelShape shape = switch (kind) {
                case SHAPE -> state.getShape(level, position);
                case COLLISION -> state.getCollisionShape(level, position);
                case VISUAL -> state.getVisualShape(level, position, CollisionContext.empty());
                case INTERACTION -> state.getInteractionShape(level, position);
                case SUPPORT -> state.getBlockSupportShape(level, position);
                case OCCLUSION -> state.getOcclusionShape(level, position);
            };
            return shape.toAabbs().stream()
                    .map(box -> List.of(box.minX, box.minY, box.minZ, box.maxX, box.maxY, box.maxZ)).toList();
        });
    }

    @Api
    public void fluid(ScriptFunction callback) throws ScriptException {
        game.call(callback, () -> {
            FluidState fluid = level().getFluidState(position);
            if (fluid.isEmpty()) return null;
            return Map.of("id", BuiltInRegistries.FLUID.getKey(fluid.getType()).toString(),
                    "source", fluid.isSource(), "amount", fluid.getAmount());
        });
    }

    @Api
    public void placeFluid(String id, ScriptFunction callback) throws ScriptException {
        ResourceLocation key = GameData.id(id);
        game.call(callback, () -> {
            ServerLevel level = level();
            BlockState state = level.getBlockState(position);
            Fluid fluid = BuiltInRegistries.FLUID.getOptional(key)
                    .orElseThrow(() -> new IllegalArgumentException("Unknown fluid: " + key));
            if (!(state.getBlock() instanceof LiquidBlockContainer container)
                    || !container.canPlaceLiquid(null, level, position, state, fluid)) return false;
            return container.placeLiquid(level, position, state, fluid.defaultFluidState());
        });
    }

    @Api
    public void pickUpFluid(ScriptFunction callback) throws ScriptException {
        game.call(callback, () -> {
            ServerLevel level = level();
            BlockState state = level.getBlockState(position);
            if (!(state.getBlock() instanceof BucketPickup pickup)) return null;
            ItemStack result = pickup.pickupBlock(null, level, position, state);
            return result.isEmpty() ? null : ScriptItem.snapshot(result);
        });
    }

    @Api
    public void set(String blockId, ScriptFunction callback) throws ScriptException {
        setBlock(GameData.id(blockId), new JsonObject(), callback);
    }

    @Api
    public void set(String blockId, ScriptValue properties, ScriptFunction callback) throws ScriptException {
        setBlock(GameData.id(blockId), GameData.object(properties), callback);
    }

    private void setBlock(ResourceLocation id, JsonObject properties, ScriptFunction callback) throws ScriptException {
        game.call(callback, () -> {
            ServerLevel level = level();
            return level.setBlock(position, state(id, properties), Block.UPDATE_ALL);
        });
    }

    @Api
    public void setProperty(String name, String value, ScriptFunction callback) throws ScriptException {
        game.call(callback, () -> {
            ServerLevel level = level();
            return level.setBlock(position, property(level.getBlockState(position), name, value), Block.UPDATE_ALL);
        });
    }

    @Api
    public void setProperties(ScriptValue values, ScriptFunction callback) throws ScriptException {
        JsonObject properties = GameData.object(values);
        game.call(callback, () -> {
            ServerLevel level = level();
            return level.setBlock(position, properties(level.getBlockState(position), properties), Block.UPDATE_ALL);
        });
    }

    @Api
    public void destroy(boolean drop, ScriptFunction callback) throws ScriptException {
        game.call(callback, () -> level().destroyBlock(position, drop));
    }

    @Api
    public void scheduleTick(int delay, ScriptFunction callback) throws ScriptException {
        if (delay < 1) throw new IllegalArgumentException("Block tick delay must be positive");
        game.call(callback, () -> {
            ServerLevel level = level();
            level.scheduleTick(position, level.getBlockState(position).getBlock(), delay);
            return true;
        });
    }

    @Api
    public void getData(ScriptFunction callback) throws ScriptException {
        game.call(callback, () -> ScriptWorldData.read(blockEntity().getPersistentData(), game.packageName));
    }

    @Api
    public void setData(ScriptValue data, ScriptFunction callback) throws ScriptException {
        String value = GameData.encode(data, ScriptWorldData.MAX_VALUE_LENGTH);
        game.call(callback, () -> {
            BlockEntity entity = blockEntity();
            ScriptWorldData.write(entity.getPersistentData(), game.packageName, value);
            entity.setChanged();
            return true;
        });
    }

    private BlockEntity blockEntity() {
        BlockEntity entity = level().getBlockEntity(position);
        if (entity == null) throw new IllegalStateException("Block has no block entity at " + position.toShortString());
        return entity;
    }

    private ServerLevel level() {
        ServerLevel level = game.runtime.level(dimension);
        ScriptGameRuntime.requireLoaded(level, position);
        return level;
    }

    private static BlockState property(BlockState state, String name, String value) {
        Property<?> property = state.getBlock().getStateDefinition().getProperty(name);
        if (property == null) throw new IllegalArgumentException("Unknown block property: " + name);
        return set(state, property, value);
    }

    static BlockState state(ResourceLocation id, JsonObject properties) {
        Block block = BuiltInRegistries.BLOCK.getOptional(id)
                .orElseThrow(() -> new IllegalArgumentException("Unknown block: " + id));
        return properties(block.defaultBlockState(), properties);
    }

    private static BlockState properties(BlockState state, JsonObject values) {
        for (String name : values.keySet()) {
            if (!values.get(name).isJsonPrimitive()) throw new IllegalArgumentException("Invalid block property: " + name);
            state = property(state, name, values.get(name).getAsString());
        }
        return state;
    }

    private static <T extends Comparable<T>> BlockState set(BlockState state, Property<T> property, String string) {
        T value = property.getValue(string)
                .orElseThrow(() -> new IllegalArgumentException("Invalid " + property.getName() + " value: " + string));
        return state.setValue(property, value);
    }

    static Map<String, Object> snapshot(ResourceLocation dimension, BlockPos position, BlockState state) {
        Map<String, Object> properties = new LinkedHashMap<>();
        for (Property<?> property : state.getProperties()) putProperty(properties, state, property);
        return new LinkedHashMap<>(Map.of("dimension", dimension.toString(),
                "x", position.getX(), "y", position.getY(), "z", position.getZ(),
                "id", BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString(), "properties", properties));
    }

    private static <T extends Comparable<T>> void putProperty(Map<String, Object> result, BlockState state, Property<T> property) {
        result.put(property.getName(), property.getName(state.getValue(property)));
    }
}
