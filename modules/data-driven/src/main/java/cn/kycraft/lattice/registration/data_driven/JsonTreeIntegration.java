package cn.kycraft.lattice.registration.data_driven;

import com.mojang.logging.LogUtils;
import io.micronaut.context.annotation.Context;
import jakarta.annotation.PostConstruct;
import jakarta.inject.Inject;
import cn.kycraft.lattice.registration.core.RegisterContextRegistry;
import cn.kycraft.lattice.registration.data_driven.builder.JsonTreeBuilder;
import cn.kycraft.lattice.registration.data_driven.context.JsonRegistryGroup;
import org.slf4j.Logger;

/** Adds each mod's JSON registration tree to its common registration context. */
@Context
public class JsonTreeIntegration {

    private static final Logger LOGGER = LogUtils.getLogger();

    @Inject
    private RegisterContextRegistry registry;

    /** Installs lazy JSON-tree loading after application-context handlers are registered. */
    @PostConstruct
    public void init() {
        // Build the per-mod JSON tree lazily on first registry dispatch, after all
        // @Context static initializers have registered their factory types.
        registry.register(RegisterContextRegistry.Side.COMMON, (modRegistry, eventBus) -> {
            DataDrivenRegistrationProvider provider =
                    DataDrivenRegistrationProviders.find(modRegistry.getModId()).orElse(null);
            if (provider != null) {
                JsonRegistryGroup jsonRoot = provider.build(modRegistry.getModId());
                if (jsonRoot != null) {
                    modRegistry.addChild(jsonRoot);
                }
                return;
            }
            try {
                JsonRegistryGroup jsonRoot = JsonTreeBuilder.buildForMod(modRegistry.getModId());
                if (jsonRoot != null) {
                    modRegistry.addChild(jsonRoot);
                }
            } catch (Exception e) {
                LOGGER.error("Failed to load JSON registrations for mod '{}'", modRegistry.getModId(), e);
            }
        });
    }
}
