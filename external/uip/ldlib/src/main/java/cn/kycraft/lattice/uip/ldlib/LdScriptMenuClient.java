package cn.kycraft.lattice.uip.ldlib;

import com.lowdragmc.lowdraglib2.gui.holder.ModularUIContainerScreen;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterMenuScreensEvent;

@EventBusSubscriber(modid = LdLibUiProvider.MOD_ID, value = Dist.CLIENT, bus = EventBusSubscriber.Bus.MOD)
final class LdScriptMenuClient {
    @SubscribeEvent
    static void screens(RegisterMenuScreensEvent event) {
        event.register(LdScriptMenuProvider.MENU.get(), ModularUIContainerScreen::new);
    }
}
