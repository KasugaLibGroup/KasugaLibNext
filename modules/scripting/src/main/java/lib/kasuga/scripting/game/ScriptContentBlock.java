package lib.kasuga.scripting.game;

import lib.kasuga.registration.data_driven.state.DataDrivenBlock;
import lib.kasuga.rendering.models.mc.dynamic.ClientBlockModelLifetime;
import lib.kasuga.rendering.models.mc.dynamic.fsm.FsmAnimatedModel;
import lib.kasuga.rendering.models.uml.math.Transform;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.Containers;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.SimpleWaterloggedBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.Property;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.BlockHitResult;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

import static lib.kasuga.scripting.game.ScriptContentKind.BLOCK;

class ScriptContentBlock extends DataDrivenBlock implements EntityBlock {
    private final ScriptContentRegistration content;
    private final ResourceLocation id;
    private final Supplier<BlockEntityType<Storage>> storage;
    private final ScriptContentDefinitions.Block definition;

    ScriptContentBlock(Properties properties, ScriptContentRegistration content, ResourceLocation id,
                       Supplier<BlockEntityType<Storage>> storage, ScriptContentDefinitions.Block definition) {
        super(properties);
        this.content = content;
        this.id = id;
        this.storage = storage;
        this.definition = definition;
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return storage.get().create(pos, state);
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        return definition.placement().place(defaultBlockState(), context);
    }

    @Override
    protected BlockState rotate(BlockState state, Rotation rotation) {
        return definition.placement().rotate(state, rotation);
    }

    @Override
    protected BlockState mirror(BlockState state, Mirror mirror) {
        return definition.placement().mirror(state, mirror);
    }

    @Override
    protected boolean isSignalSource(BlockState state) {
        return definition.redstone().emitsSignal();
    }

    @Override
    protected int getSignal(BlockState state, BlockGetter level, BlockPos pos, Direction direction) {
        return definition.redstone().weak(state, direction.getOpposite());
    }

    @Override
    protected int getDirectSignal(BlockState state, BlockGetter level, BlockPos pos, Direction direction) {
        return definition.redstone().direct(state, direction.getOpposite());
    }

    @Override
    protected boolean hasAnalogOutputSignal(BlockState state) {
        return definition.redstone().comparator() != null || definition.inventory() != null;
    }

    @Override
    protected int getAnalogOutputSignal(BlockState state, Level level, BlockPos pos) {
        if (definition.redstone().comparator() != null) return definition.redstone().analog(state);
        return definition.inventory() == null ? 0 : AbstractContainerMenu.getRedstoneSignalFromBlockEntity(level.getBlockEntity(pos));
    }

    @Override
    protected @Nullable MenuProvider getMenuProvider(BlockState state, Level level, BlockPos pos) {
        if (definition.inventory() == null) return null;
        return level.getBlockEntity(pos) instanceof ScriptContentInventory inventory ? inventory : null;
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (definition.inventory() == null || !definition.inventory().openOnUse()) return InteractionResult.PASS;
        if (level.isClientSide()) return InteractionResult.SUCCESS;
        return player.openMenu(getMenuProvider(state, level, pos)).isPresent() ? InteractionResult.CONSUME : InteractionResult.PASS;
    }

    ResourceLocation scriptId() { return id; }

    void inventoryChanged(ServerLevel level, ScriptContentInventory inventory) {
        ScriptContentEvents events = content.world(level.getServer());
        if (events != null && level.getServer().isSameThread()) events.inventoryChanged(inventory);
    }

    boolean inventoryInput(ScriptContentInventory inventory, ChestMenu menu, ServerPlayer player,
                           int slot, int button, ClickType click, boolean before) {
        ScriptContentEvents events = content.world(player.serverLevel().getServer());
        return events != null && events.menuInput(inventory, menu, player, slot, button, click, before);
    }

    @Override
    public void onBlockStateChange(LevelReader level, BlockPos pos, BlockState oldState, BlockState newState) {
        super.onBlockStateChange(level, pos, oldState, newState);
        if (!(level instanceof ServerLevel server) || server.captureBlockSnapshots || server.restoringBlockSnapshots
                || oldState == newState) return;
        if (oldState.is(this)) stateChanged(server, pos, oldState, newState);
        updateDirectSignal(server, pos, oldState, newState);
    }

    private void stateChanged(ServerLevel server, BlockPos pos, BlockState oldState, BlockState newState) {
        ScriptContentEvents events = content.world(server.getServer());
        if (events == null) return;
        events.behavior(BLOCK, id, "state_change", () -> {
            ResourceLocation dimension = server.dimension().location();
            Map<String, Object> snapshot = ScriptBlock.snapshot(dimension, pos, newState);
            snapshot.put("previous", ScriptBlock.snapshot(dimension, pos, oldState));
            List<String> changed = new ArrayList<>();
            for (Property<?> property : newState.getProperties()) {
                if (!oldState.getValue(property).equals(newState.getValue(property))) changed.add(property.getName());
            }
            snapshot.put("changed", changed);
            return snapshot;
        });
    }

    void notifyRemoval(ServerLevel level, BlockPos pos, BlockState state, BlockState replacement) {
        updateDirectSignal(level, pos, state, replacement);
        if (state.hasAnalogOutputSignal() && !replacement.hasAnalogOutputSignal()) {
            level.updateNeighbourForOutputSignal(pos, this);
        }
    }

    private void updateDirectSignal(ServerLevel level, BlockPos pos, BlockState oldState, BlockState newState) {
        ScriptContentDefinitions.Redstone redstone = definition.redstone();
        if (redstone.directSignal() == null || redstone.faces().isEmpty()) return;
        int previous = oldState.is(this) ? redstone.directStrength(oldState) : 0;
        int next = newState.is(this) ? redstone.directStrength(newState) : 0;
        if (previous == next) return;
        // The ordinary block update reaches adjacent blocks; strong power can propagate through those blocks.
        for (Direction face : redstone.faces()) {
            BlockPos neighbor = pos.relative(face);
            if (level.hasChunkAt(neighbor) && level.getBlockState(neighbor).isRedstoneConductor(level, neighbor)) {
                level.updateNeighborsAt(neighbor, this);
            }
        }
    }

    @Override
    protected void onPlace(BlockState state, Level level, BlockPos pos, BlockState oldState, boolean moving) {
        super.onPlace(state, level, pos, oldState, moving);
        if (!(level instanceof ServerLevel server) || oldState.is(this) || level.captureBlockSnapshots) return;
        ScriptContentEvents events = content.world(server.getServer());
        if (events == null) return;
        if (level.restoringBlockSnapshots) {
            events.rollbackRemoval(server, pos, id);
            return;
        }
        boolean settledRemoval = events.settleRemoval(server, pos, state);
        if (!settledRemoval && oldState.getBlock() instanceof ScriptContentBlock old) {
            events.blockRemoval(server, pos, old.id, oldState, state, moving);
        }
        events.lifecycle(BLOCK, id, "place",
                () -> ScriptContentEvents.blockTransition(server, pos, state, "previous", oldState, moving));
    }

    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState replacement, boolean moving) {
        if (!(level instanceof ServerLevel server) || replacement.is(this) || level.restoringBlockSnapshots) {
            super.onRemove(state, level, pos, replacement, moving);
            return;
        }
        ScriptContentEvents events = content.world(server.getServer());
        ScriptContentInventory inventory = definition.inventory() != null && level.getBlockEntity(pos) instanceof ScriptContentInventory storage
                ? storage : null;
        if (level.captureBlockSnapshots) {
            if (events != null) events.captureRemoval(server, pos, id, state, moving, inventory);
        } else if (inventory != null) {
            Containers.dropContents(level, pos, inventory);
        }
        super.onRemove(state, level, pos, replacement, moving);
        if (!level.captureBlockSnapshots && events != null && !(replacement.getBlock() instanceof ScriptContentBlock)) {
            events.blockRemoval(server, pos, id, state, replacement, moving);
        }
    }

    @Override
    protected void tick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
        behavior("scheduled_tick", level, pos, state, Map.of());
    }

    @Override
    protected void randomTick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
        behavior("random_tick", level, pos, state, Map.of());
    }

    @Override
    protected void neighborChanged(BlockState state, Level level, BlockPos pos, Block neighbor, BlockPos source, boolean moving) {
        super.neighborChanged(state, level, pos, neighbor, source, moving);
        if (level instanceof ServerLevel server && !level.captureBlockSnapshots && !level.restoringBlockSnapshots) {
            behavior("neighbor", server, pos, state, Map.of("sourceX", source.getX(), "sourceY", source.getY(),
                    "sourceZ", source.getZ(), "sourceId", BuiltInRegistries.BLOCK.getKey(neighbor).toString(), "moving", moving));
        }
    }

    @Nullable
    @Override
    public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
        int tickInterval = definition.tickInterval();
        if (type != storage.get() || definition.model() == null && (level.isClientSide() || tickInterval == 0)) return null;
        return (world, pos, current, entity) -> {
            if (entity instanceof Storage tile && (!world.isClientSide() || ClientBlockModelLifetime.isLoadedHost(tile, world))) {
                FsmAnimatedModel animation = tile.animation();
                if (animation != null) animation.tick(world, pos);
            }
            if (tickInterval > 0 && world instanceof ServerLevel server && world.getGameTime() % tickInterval == 0) {
                behavior("tick", server, pos, current, Map.of("gameTime", (double) world.getGameTime()));
            }
        };
    }

    private void behavior(String hook, ServerLevel level, BlockPos pos, BlockState state, Map<String, Object> fields) {
        ScriptContentEvents events = content.world(level.getServer());
        if (events == null) return;
        events.behavior(BLOCK, id, hook, () -> {
            Map<String, Object> snapshot = ScriptBlock.snapshot(level.dimension().location(), pos, state);
            snapshot.putAll(fields);
            return snapshot;
        });
    }

    static final class Waterlogged extends ScriptContentBlock implements SimpleWaterloggedBlock {
        Waterlogged(Properties properties, ScriptContentRegistration content, ResourceLocation id,
                    Supplier<BlockEntityType<Storage>> storage, ScriptContentDefinitions.Block definition) {
            super(properties, content, id, storage, definition);
        }

        @Override
        public BlockState getStateForPlacement(BlockPlaceContext context) {
            FluidState fluid = context.getLevel().getFluidState(context.getClickedPos());
            return super.getStateForPlacement(context).setValue(BlockStateProperties.WATERLOGGED, fluid.is(Fluids.WATER));
        }

        @Override
        protected FluidState getFluidState(BlockState state) {
            return state.getValue(BlockStateProperties.WATERLOGGED) ? Fluids.WATER.getSource(false) : super.getFluidState(state);
        }

        @Override
        protected BlockState updateShape(BlockState state, Direction direction, BlockState neighbor,
                                         LevelAccessor level, BlockPos pos, BlockPos neighborPos) {
            if (state.getValue(BlockStateProperties.WATERLOGGED)) {
                level.scheduleTick(pos, Fluids.WATER, Fluids.WATER.getTickDelay(level));
            }
            return super.updateShape(state, direction, neighbor, level, pos, neighborPos);
        }

        @Override
        public boolean canPlaceLiquid(@Nullable Player player, BlockGetter level, BlockPos pos, BlockState state, Fluid fluid) {
            return !state.getValue(BlockStateProperties.WATERLOGGED)
                    && SimpleWaterloggedBlock.super.canPlaceLiquid(player, level, pos, state, fluid);
        }
    }

    static class Storage extends BlockEntity {
        private boolean restored;
        private @Nullable FsmAnimatedModel animation;

        Storage(BlockEntityType<?> type, BlockPos pos, BlockState state) { super(type, pos, state); }

        @Override
        public void setLevel(Level level) {
            super.setLevel(level);
            restored |= level.restoringBlockSnapshots;
        }

        @Nullable FsmAnimatedModel animation() {
            Level level = getLevel();
            if (animation == null && level != null && !isRemoved()) loadAnimation(level);
            return animation;
        }

        private void loadAnimation(Level level) {
            if (!(getBlockState().getBlock() instanceof ScriptContentBlock block) || block.definition.model() == null) return;
            ScriptContentDefinitions.ModelBinding binding = block.definition.model();
            BlockPos pos = getBlockPos();
            ResourceLocation dimension = level.dimension().location();
            ResourceLocation instance = ResourceLocation.fromNamespaceAndPath("kasuga_lib", "script_block/"
                    + dimension.getNamespace() + "/" + dimension.getPath() + "/" + pos.asLong());
            animation = ScriptContentAnimation.create(this, pos.asLong(), instance, binding,
                    () -> new Transform().translate(pos.getX() + .5F, pos.getY(), pos.getZ() + .5F));
            ClientBlockModelLifetime.watch(this, level, this::releaseAnimation);
            animation.onLoad(level);
        }

        private void releaseAnimation(Level level) {
            if (animation == null) return;
            animation.onRemoved(level);
            animation = null;
        }

        @Override
        public void onLoad() {
            super.onLoad();
            animation();
            if (!restored) lifecycle("load");
        }

        @Override
        public void onChunkUnloaded() {
            ClientBlockModelLifetime.forget(this, getLevel());
            releaseAnimation(getLevel());
            super.onChunkUnloaded();
            lifecycle("unload");
        }

        @Override
        public void setRemoved() {
            ClientBlockModelLifetime.forget(this, getLevel());
            releaseAnimation(getLevel());
            super.setRemoved();
        }

        private void lifecycle(String hook) {
            if (!(getLevel() instanceof ServerLevel server) || !(getBlockState().getBlock() instanceof ScriptContentBlock block)) return;
            ScriptContentEvents events = block.content.world(server.getServer());
            if (events != null) {
                events.lifecycle(BLOCK, block.id, hook,
                        () -> ScriptBlock.snapshot(server.dimension().location(), getBlockPos(), getBlockState()));
            }
        }
    }
}
