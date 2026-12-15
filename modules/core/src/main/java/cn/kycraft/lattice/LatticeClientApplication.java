package cn.kycraft.lattice;

import com.mojang.logging.LogUtils;
import io.micronaut.context.annotation.Context;
import jakarta.annotation.PostConstruct;
import jakarta.inject.Inject;
import jakarta.inject.Named;
import jakarta.inject.Singleton;
import cn.kycraft.lattice.inject.class_loader.BeanOnlyIn;
import net.minecraft.client.Minecraft;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import org.slf4j.Logger;

@Context
@BeanOnlyIn.Client
public class LatticeClientApplication {
    @Inject()
    ModContainer modContainer;

    Logger logger = LogUtils.getLogger();


    @Inject() @Named("modEventBus")
    IEventBus modEventBus;
    @PostConstruct
    public void init() {
        // Initialize the application
        logger.info("LatticeApplication Client initialized.");
        logger.info("Application ID:" + modContainer.getModId());
        logger.info("Minecraft object:" + Minecraft.getInstance());
        LatticeApplication.REGISTRY.registerClient(modEventBus);
    }
}
