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

public class ModApplicationContext {
    public static ApplicationContext create(Class<?> modMainClass) {
        return create(modMainClass, null);
    }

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

    public static void init(ApplicationContext context, IEventBus modEventBus, ModContainer modContainer) {
        context.registerSingleton(IEventBus.class, modEventBus, Qualifiers.byName("modEventBus"));
        context.registerSingleton(IEventBus.class, NeoForge.EVENT_BUS, Qualifiers.byName("forgeEventBus"));
        context.registerSingleton(ModContainer.class, modContainer, Qualifiers.byName("modContainer"));
        context.start();
        Configurable.configure(context, modEventBus, modContainer);
        // ModLoader.modList.getModFileById("lattice").getFile().findResource("META-INF/micronaut/io.micronaut.inject.BeanDefinitionReference").toUri().toURL()
    }

}
