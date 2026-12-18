package cn.kycraft.lattice.inject.auto_configure;

import io.micronaut.context.ApplicationContext;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.config.IConfigSpec;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.neoforge.common.ModConfigSpec;

/**
 * Opt-in interface for Micronaut beans that contribute NeoForge configuration entries.
 *
 * <p>During {@link #configure(ApplicationContext, IEventBus, ModContainer)}, every
 * {@code Configurable} bean receives one builder per {@link ModConfig.Type}. Empty builders
 * are discarded, so a bean only needs to override the categories it uses. Because the bean is
 * created at context startup, its configuration values are ready before registries dispatch.</p>
 */
public interface Configurable {
    /** Collects configuration from all beans and registers every non-empty config category. */
    public static void configure(ApplicationContext context, IEventBus modEventBus, ModContainer modContainer) {
        ModConfigSpec.Builder specClient = new ModConfigSpec.Builder();
        ModConfigSpec.Builder specServer = new ModConfigSpec.Builder();
        ModConfigSpec.Builder specCommon = new ModConfigSpec.Builder();
        ModConfigSpec.Builder specStartUp = new ModConfigSpec.Builder();
        for (Configurable configurable : context.getBeansOfType(Configurable.class)) {
            configurable.onConfigure(ModConfig.Type.CLIENT, specClient);
            configurable.onConfigure(ModConfig.Type.SERVER, specServer);
            configurable.onConfigure(ModConfig.Type.COMMON, specCommon);
            configurable.onConfigure(ModConfig.Type.STARTUP, specStartUp);
        }
        registerConfig(modContainer, ModConfig.Type.CLIENT, specClient);
        registerConfig(modContainer, ModConfig.Type.SERVER, specServer);
        registerConfig(modContainer, ModConfig.Type.COMMON, specCommon);
        registerConfig(modContainer, ModConfig.Type.STARTUP, specStartUp);
    }


    private static void registerConfig(ModContainer modContainer, ModConfig.Type type, ModConfigSpec.Builder specBuilder) {
        IConfigSpec spec = specBuilder.build();
        if(spec.isEmpty())
            return;
        modContainer.registerConfig(type, spec);
    }

    /**
     * Dispatches to the category-specific callback for {@code type}.
     *
     * @param type the configuration category being built
     * @param builder the shared builder for that category
     */
    public default void onConfigure(ModConfig.Type type, ModConfigSpec.Builder builder) {
        if(type == ModConfig.Type.CLIENT)
            configureClient(builder);
        else if(type == ModConfig.Type.SERVER)
            configureServer(builder);
        else if(type == ModConfig.Type.COMMON)
            configureCommon(builder);
        else if(type == ModConfig.Type.STARTUP)
            configureStartup(builder);
    }

    /** Adds client-only settings to the client configuration. */
    public default void configureClient(ModConfigSpec.Builder builder){}
    /** Adds server-authoritative settings to the server configuration. */
    public default void configureServer(ModConfigSpec.Builder builder){}
    /** Adds settings shared by client and server. */
    public default void configureCommon(ModConfigSpec.Builder builder){}
    /** Adds startup settings that must be available before world loading. */
    public default void configureStartup(ModConfigSpec.Builder builder){}
}
