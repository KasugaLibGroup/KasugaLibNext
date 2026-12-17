package cn.kycraft.lattice;

import com.mojang.logging.LogUtils;
import io.micronaut.context.ApplicationContext;
import io.micronaut.context.annotation.Context;
import io.micronaut.core.beans.BeanIntrospector;
import io.micronaut.inject.BeanDefinitionReference;
import jakarta.annotation.PostConstruct;
import jakarta.inject.Inject;
import jakarta.inject.Named;
import jakarta.inject.Singleton;
import cn.kycraft.lattice.core.resource.ResourceSystem;
import cn.kycraft.lattice.core.resource.ScopedResourceManager;
import cn.kycraft.lattice.registration.Registry;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModContainer;
import org.slf4j.Logger;

import java.net.URL;
import java.util.Optional;

/**
 * Shared server/common Micronaut context bean.
 *
 * <p>Initialization registers the library's own {@link #REGISTRY} with the mod event bus.
 * Client-only extensions are contributed by {@link LatticeClientApplication}.</p>
 */
@Context()
public class LatticeApplication {
    @Inject() ModContainer modContainer;

    @Inject()
    Optional<LatticeClientApplication> client;

    @Inject() @Named("modEventBus")
    IEventBus modEventBus;

    public static final Registry REGISTRY = LatticeRegistry.getRegistryOf(Lattice.MODID);
    Logger logger = LogUtils.getLogger();

    /** Initializes the shared context and attaches the library registry to the mod event bus. */
    @PostConstruct
    public void init() {
        // Initialize the application
        logger.info("LatticeApplication initialized.");
        logger.info("Application ID:" + modContainer.getModId());
        logger.info("ClientMode: " + String.valueOf(client.isPresent()));
        logger.info("Context Class:" + ApplicationContext.class.getName());
        REGISTRY.register(modEventBus);
    }
}
