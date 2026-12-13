package lib.kasuga.testkit.internal;

import lib.kasuga.testkit.TestProcessHost;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.event.lifecycle.FMLLoadCompleteEvent;

/** Hooks the existing kasuga_lib mod lifecycle without declaring a second mod identity. */
@EventBusSubscriber(modid = "kasuga_lib", value = Dist.CLIENT)
public final class TestkitMod {
    private TestkitMod() {}

    @SubscribeEvent
    public static void onLoadComplete(FMLLoadCompleteEvent event) {
        TestProcessHost.arm();
    }
}
