package template.cn.kycraft.lattice.registration.minecraft.block;

import cn.kycraft.lattice.internal.generator.annotations.CodeTemplate;
import cn.kycraft.lattice.internal.generator.annotations.RegGenerator;
import cn.kycraft.lattice.internal.generator.facades.Inline;
import cn.kycraft.lattice.internal.generator.facades.RegFacade;
import cn.kycraft.lattice.registration.core.ChildrenUtils;
import cn.kycraft.lattice.registration.core.Modifier;
import cn.kycraft.lattice.registration.core.ModifierType;
import cn.kycraft.lattice.registration.core.ScopeHelper;
import cn.kycraft.lattice.registration.minecraft.common.MinecraftDeferRegistryReg;
import cn.kycraft.lattice.registration.minecraft.block.shape.BlockShapeBindings;
import cn.kycraft.lattice.registration.minecraft.block.shape.BlockShapePlan;
import template.cn.kycraft.lattice.registration.minecraft.block_entity.BlockEntityReg;
import template.cn.kycraft.lattice.registration.minecraft.item.ItemReg;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;

import java.util.ArrayList;
import java.util.Collection;
import java.util.function.BiFunction;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * Declarative registration for a {@link Block}.
 *
 * <p>Inherited {@code BlockBehaviour.Properties} modifiers are evaluated root-first. The
 * generated {@code BlockRegConfigurations} interface exposes fluent methods such as
 * {@code strength}, {@code noOcclusion} and {@code lightLevel}; each delegates to a modifier
 * on {@link BlockBehaviour.Properties}.</p>
 *
 * <pre>{@code
 * public static final BlockReg<Block> SIGNAL_LAMP = BlockReg.of("signal_lamp", Block::new)
 *         .strength(2.0f, 3.0f)
 *         .noOcclusion()
 *         .withDefaultBlockItem("signal_lamp")
 *         .setParent(REGISTRY);
 * }</pre>
 *
 * @param <T> the block type created by this registration
 */
@CodeTemplate(generator = "Reg")
@RegGenerator(
        modifiers = {
                @RegGenerator.Modifier(
                        type="BlockProperties",
                        target = BlockBehaviour.Properties.class,
                        enumeration = {
                                "mapColor",
                                "noCollission",
                                "noOcclusion",
                                "friction",
                                "speedFactor",
                                "jumpFactor",
                                "sound",
                                "lightLevel",
                                "strength",
                                "randomTicks",
                                "dynamicShape",
                                "noLootTable",
                                "dropsLike",
                                "lootFrom",
                                "ignitedByLava",
                                "liquid",
                                "forceSolidOn",
                                "pushReaction",
                                "air",
                                "isValidSpawn",
                                "isRedstoneConductor",
                                "isSuffocating",
                                "isViewBlocking",
                                "hasPostProcess",
                                "emissiveRendering",
                                "requiresCorrectToolForDrops",
                                "destroyTime",
                                "explosionResistance",
                                "offsetType",
                                "noTerrainParticles",
                                "requiredFeatures",
                                "instrument",
                                "replaceable"
                        }
                )
        }
)
public class BlockReg<T extends Block> extends MinecraftDeferRegistryReg<BlockReg<T>, Block, T> {
    /**
     * Self-reference scope used by child block items to resolve the block produced by this
     * registration without depending on registration order.
     */
    public static final ModifierType<Block> SCOPE = new ModifierType<>(true);

    private final Function<BlockReg<T>, Function<BlockBehaviour.Properties, T>> supplier;


    /**
     * Creates a block registration.
     *
     * @param name the registry path name, resolved through inherited namespace modifiers
     * @param supplier a self-referencing factory receiving the configured properties
     */
    public BlockReg(String name, @RegGenerator.SelfReference() Function<BlockReg<T>, Function<BlockBehaviour.Properties, T>> supplier) {
        super(name, Registries.BLOCK);
        this.supplier = supplier;
        this.configure(ScopeHelper.effect(SCOPE, this::getEntry));
    }

    @Override
    protected T createObject(ResourceLocation id) {
        BlockBehaviour.Properties properties = RegFacade.transformObject("BlockProperties", BlockBehaviour.Properties.of());
        properties = this.applyProperties(BlockBehaviour.Properties.class, properties);
        BlockShapePlan shapePlan = this.applyProperties(BlockShapePlan.class, BlockShapePlan.empty());
        T block = supplier.apply(this).apply(properties);
        BlockShapeBindings.install(block, shapePlan);
        return block;
    }

    /**
     * Supplies the already compiled plan for this registration and its inherited group properties.
     * Installation happens immediately after construction and before state cache initialization.
     */
    public BlockReg<T> withShapePlan(BlockShapePlan plan) {
        return withProperty(BlockShapePlan.class, ignored -> plan);
    }

//    @RegGenerator.ChildrenConfiguration()
//    public <O extends BlockEntity> BlockEntityReg<O> withBlockEntity(String name, BlockEntityType.BlockEntitySupplier<O> supplier) {
//        BlockEntityReg<O> blockEntityReg = new BlockEntityReg<>(name, i -> supplier);
//        blockEntityReg.configure((Modifier<?>) RegFacade.modifier(BlockEntityReg.class,"validBlocks", (Supplier<Collection<Block>>)()-> {
//            ArrayList<BlockReg<?>> l = new ArrayList<>();
//            ChildrenUtils.traverse(this, (r)->{
//                if(r instanceof BlockReg<?> br) {
//                    l.add(br);
//                }
//            });
//            return l.stream().map(i->(Block) i.getEntry()).toList();
//        }));
//        return blockEntityReg;
//    }

    /**
     * Creates a child {@link BlockItem} registration with the same path name.
     *
     * <p>The item is attached to this block through {@link BlockReg#SCOPE}; call
     * {@link ItemReg#tabTo(CreativeTabReg)} or the generated configuration methods if the item
     * should also appear in a creative tab.</p>
     *
     * @param name the item registry path name
     * @return the child item registration
     */
    @RegGenerator.ChildrenConfiguration()
    public ItemReg<BlockItem> withDefaultBlockItem(String name) {
        return new ItemReg<>(name, i-> p->new BlockItem(i.transform(BlockReg.SCOPE, null), p));
    }

    /**
     * Creates a custom block-item registration bound to this block.
     *
     * @param name the item registry path name
     * @param supplier factory for the block-item type, evaluated after the block exists
     * @return the child item registration
     */
    @RegGenerator.ChildrenConfiguration()
    public ItemReg<BlockItem> withBlockItem(String name, Supplier<BiFunction<Block, Item.Properties, BlockItem>> supplier) {
        return new ItemReg<>(name, i->p->supplier.get().apply(i.transform(BlockReg.SCOPE, null), p));
    }
}
