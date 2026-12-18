package cn.kycraft.lattice.testkit.internal;

import cn.kycraft.lattice.testkit.TestProcessHost;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.event.lifecycle.FMLLoadCompleteEvent;

/** Hooks the existing lattice mod lifecycle without declaring a second mod identity. */
@EventBusSubscriber(modid = "lattice", value = Dist.CLIENT)
public final class TestkitMod {
    private TestkitMod() {}

    @SubscribeEvent
    public static void onLoadComplete(FMLLoadCompleteEvent event) {
        TestProcessHost.arm();
    }
}
