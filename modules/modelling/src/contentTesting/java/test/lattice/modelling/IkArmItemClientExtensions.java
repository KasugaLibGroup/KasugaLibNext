package test.lattice.modelling;

import cn.kycraft.lattice.Lattice;
import cn.kycraft.lattice.rendering.models.mc.api.item.ItemModelRenderers;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.extensions.common.RegisterClientExtensionsEvent;

/** Renders the IK arm block item as its pipeline model (GUI, hand, ground). */
@EventBusSubscriber(modid = Lattice.MODID, value = Dist.CLIENT)
public final class IkArmItemClientExtensions {
    private static final ResourceLocation MODEL =
            ResourceLocation.fromNamespaceAndPath("lattice", "models/components/ik_arm.bbmodel");

    private IkArmItemClientExtensions() {}

    @SubscribeEvent
    public static void onRegisterClientExtensions(RegisterClientExtensionsEvent event) {
        Block block = BuiltInRegistries.BLOCK.get(IkArmDemoFactories.BLOCK_ID);
        if (block == null || block == Blocks.AIR) return;
        Item item = block.asItem();
        if (item == Items.AIR) return;
        ItemModelRenderers.register(item, MODEL, null);
        event.registerItem(ItemModelRenderers.clientExtensions(), item);
    }
}
