package test.lattice.modelling;

import io.micronaut.context.annotation.Context;
import cn.kycraft.lattice.registration.minecraft.creative_tab.CreativeTabReg;
import cn.kycraft.lattice.registration.minecraft.creative_tab.CreativeTabRegModifiers;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;

@Context
public class ModellingTestCreativeTab {

    public static CreativeTabReg MODELLING_TEST_TAB = new CreativeTabReg("modelling_test")
            .configure(CreativeTabRegModifiers.TabBuilder.of("title",
                builder -> builder.title(Component.translatable("itemGroup.lattice.modelling_test"))))
            .configure(CreativeTabRegModifiers.TabBuilder.of("icon",
                builder -> builder.icon(() -> new ItemStack(Items.COMMAND_BLOCK))))
            .displayItems((params, output) -> {
                // code-registered fan
                var exampleFan = ModellingContentTest.EXAMPLE_FAN_BLOCK.getEntry();
                if (exampleFan != null) {
                    output.accept(exampleFan);
                }
                // data-driven blocks: registered from JSON, so look them up by id
                acceptBlock(output, FanDataDrivenFactories.BLOCK_ID);
                acceptBlock(output, IkArmDemoFactories.BLOCK_ID);
                acceptBlock(output, ResourceLocation.fromNamespaceAndPath("lattice", "fsm_test_block"));
            })
            .setParent(ModellingTestApplication.registry);

    private static void acceptBlock(CreativeModeTab.Output output, ResourceLocation id) {
        var block = BuiltInRegistries.BLOCK.get(id);
        if (block != null && block != Blocks.AIR) {
            output.accept(block);
        }
    }
}
