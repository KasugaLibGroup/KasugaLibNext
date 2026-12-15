package cn.kycraft.lattice;

import io.micronaut.context.ApplicationContext;

import cn.kycraft.lattice.content.document.DocumentComponentRegistries;
import cn.kycraft.lattice.content.document.DocumentItem;
import cn.kycraft.lattice.inject.ModApplicationContext;
import net.minecraft.network.chat.Component;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModLoader;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.ModContainer;

@Mod(Lattice.MODID)
public class Lattice {

    public static final ApplicationContext context = ModApplicationContext.create(Lattice.class);
    public static final String MODID = "lattice";

    public Lattice(IEventBus modEventBus, ModContainer modContainer) {
        ModApplicationContext.init(context, modEventBus, modContainer);
        ModLoader.postEvent(new LatticeStartupEvent());
    }

    public static ApplicationContext getContext() {
        return context;
    }

    public static <T> T getBean(Class<T> beanType) {
        if(!context.isRunning())
            throw new IllegalStateException("Attempted to access Lattice bean before context was running");

        return context.getBean(beanType);
    }

    public static void afterRunning(IEventBus eventBus, Runnable hook) {
        if(!isRunning()) {
            eventBus.addListener(LatticeStartupEvent.class, (ev)->hook.run());
        } else {
            hook.run();
        }
    }

    public static boolean isRunning() {
        return context.isRunning();
    }
}
