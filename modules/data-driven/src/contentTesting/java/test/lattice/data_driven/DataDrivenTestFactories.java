package test.lattice.data_driven;

import io.micronaut.context.annotation.Context;
import cn.kycraft.lattice.registration.Reg;
import cn.kycraft.lattice.registration.factory.FactoryRegistry;
import cn.kycraft.lattice.registration.data_driven.state.StatefulBlockFactory;
import cn.kycraft.lattice.registration.data_driven.state.StatePropertyContext;
import cn.kycraft.lattice.registration.minecraft.block.BlockReg;
import cn.kycraft.lattice.registration.minecraft.block_entity.BlockEntityReg;
import cn.kycraft.lattice.registration.minecraft.item.ItemReg;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockBehaviour;
import test.lattice.data_driven.block.BEBlock;
import test.lattice.data_driven.block.OccludingTestBlock;
import test.lattice.data_driven.block.SimpleTestBlock;
import test.lattice.data_driven.block.StatefulTestBlock;
import test.lattice.data_driven.block_entity.TestBlockEntity;

import java.util.Arrays;
import java.util.Collection;
import java.util.function.Function;

@Context
public class DataDrivenTestFactories {

    @SuppressWarnings("unchecked")
    private static <T extends Block> Reg<?, Block> blockWithItem(
            String id, Function<BlockBehaviour.Properties, T> blockSupplier) {
        return (Reg<?, Block>) (Reg<?, ?>) BlockReg.of(id, blockSupplier).withDefaultBlockItem(id);
    }

    static {
        // Block factories — each factory is responsible for creating its own BlockItem
        FactoryRegistry.register("simple_block", (id, params) -> blockWithItem(id, SimpleTestBlock::new), true);
        FactoryRegistry.register("be_block", (id, params) -> blockWithItem(id, BEBlock::new), true);
        FactoryRegistry.register("occluding_block", (id, params) -> blockWithItem(id, OccludingTestBlock::new), true);

        FactoryRegistry.register("stateful_test_block", (StatefulBlockFactory) (id, params, states) ->
                blockWithItem(id, properties -> StatePropertyContext.construct(states,
                        () -> new StatefulTestBlock(properties))), true);

        // Factory that exercises params: reads "occluding" boolean
        FactoryRegistry.register("params_block", (id, params) -> {
            if (params != null && params.has("occluding") && params.get("occluding").getAsBoolean()) {
                return blockWithItem(id, OccludingTestBlock::new);
            }
            return blockWithItem(id, SimpleTestBlock::new);
        }, true);

        // Item factories
        FactoryRegistry.registerItem("simple_item", (id, params) -> ItemReg.of(id, Item::new));

        // Block entity factories
        FactoryRegistry.registerBlockEntity("test_be", (id, validBlocks, params) -> {
            BlockEntityReg<TestBlockEntity> reg = new BlockEntityReg<>(id,
                    r -> (pos, state) -> new TestBlockEntity(r.getEntry(), pos, state));
            reg.withProperty(Collection.class,
                col -> { col.addAll(Arrays.asList(validBlocks.get())); return col; });
            return reg;
        });
    }
}
