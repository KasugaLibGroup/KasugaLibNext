package test.kasuga.create.train;

import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterGameTestsEvent;

@EventBusSubscriber(modid = "kasuga_lib", bus = EventBusSubscriber.Bus.MOD)
public class RailGameTests {
    @SubscribeEvent
    public static void register(RegisterGameTestsEvent event) {
        ModList mods = ModList.get();
        if (mods.isLoaded("loconautics")) {
            event.register(LoconauticsGhostGameTest.class);
        }
        if (mods.isLoaded("simurail")) {
            event.register(SimurailSpeedGameTest.class);
        }
    }
}
