package cn.kycraft.lattice.inject;

import io.micronaut.context.*;
import io.micronaut.inject.qualifiers.Qualifiers;
import cn.kycraft.lattice.inject.auto_configure.Configurable;
import cn.kycraft.lattice.inject.class_loader.CombinedClassLoader;
import cn.kycraft.lattice.inject.class_loader.Envs;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.ModLoader;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforgespi.language.IModInfo;

/**
 * Builds and starts Micronaut contexts for mods that opt into Lattice dependency injection.
 *
 * <p>In production, the context uses the mod's own class loader. In development, a
 * {@link CombinedClassLoader} also exposes Micronaut libraries so compile-time bean metadata
 * resolves identically in an IDE run. {@link #init(ApplicationContext, IEventBus, ModContainer)}
 * registers the mod and Forge event buses, starts the context and wires {@link Configurable}
 * beans into NeoForge's config system.</p>
 *
 * <pre>{@code
 * public static final ApplicationContext CONTEXT = ModApplicationContext.create(ExampleMod.class);
 *
 * ModApplicationContext.init(CONTEXT, modEventBus, modContainer);
 * }</pre>
 */
public class ModApplicationContext {
    /** Creates a context scanning the main class and its package hierarchy. */
    public static ApplicationContext create(Class<?> modMainClass) {
        return create(modMainClass, null);
    }

    /**
     * Creates a context scanning the main class and optional explicit packages.
     *
     * @param modMainClass the mod entry class
     * @param packages additional packages to scan, or {@code null}/empty for the default scan
     * @return an unstarted Micronaut context
     */
    public static ApplicationContext create(Class<?> modMainClass, String... packages) {
        if(Envs.isDevEnvironment()) {
            ClassLoader classLoader = new CombinedClassLoader(
                    modMainClass.getClassLoader(),
                    ApplicationContext.class.getClassLoader()
            );
            if(packages != null && packages.length > 0) {
                return ApplicationContext.builder().mainClass(modMainClass).classLoader(classLoader).beanResolutionTrace(BeanResolutionTraceMode.STANDARD_OUT).packages(packages).build();
            }
            return ApplicationContext.builder().mainClass(modMainClass).classLoader(classLoader).beanResolutionTrace(BeanResolutionTraceMode.STANDARD_OUT).build();
        }
        if(packages != null && packages.length > 0) {
            return ApplicationContext.builder().mainClass(modMainClass).beanResolutionTrace(BeanResolutionTraceMode.STANDARD_OUT).packages(packages).build();
        }
        return ApplicationContext.builder().mainClass(modMainClass).beanResolutionTrace(BeanResolutionTraceMode.STANDARD_OUT).packages().build();
    }

    /**
     * Registers NeoForge buses and the mod container, starts the context and installs
     * {@link Configurable} configuration specs.
     *
     * @param context the context returned by {@link #create}
     * @param modEventBus the mod event bus
     * @param modContainer the owning mod container
     */
    public static void init(ApplicationContext context, IEventBus modEventBus, ModContainer modContainer) {
        context.registerSingleton(IEventBus.class, modEventBus, Qualifiers.byName("modEventBus"));
        context.registerSingleton(IEventBus.class, NeoForge.EVENT_BUS, Qualifiers.byName("forgeEventBus"));
        context.registerSingleton(ModContainer.class, modContainer, Qualifiers.byName("modContainer"));
        context.start();
        Configurable.configure(context, modEventBus, modContainer);
        // ModLoader.modList.getModFileById("lattice").getFile().findResource("META-INF/micronaut/io.micronaut.inject.BeanDefinitionReference").toUri().toURL()
    }

}
