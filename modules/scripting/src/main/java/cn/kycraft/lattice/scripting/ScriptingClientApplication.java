package cn.kycraft.lattice.scripting;

import io.micronaut.context.annotation.Context;
import jakarta.annotation.PostConstruct;
import jakarta.inject.Inject;
import jakarta.inject.Named;
import cn.kycraft.lattice.core.resource.ClientResourceReloadFinishEvent;
import cn.kycraft.lattice.inject.class_loader.BeanOnlyIn;
import cn.kycraft.lattice.scripting.client.ScriptEngineErrorScreen;
import cn.kycraft.lattice.scripting.client.ScriptEngineMissingScreen;
import cn.kycraft.lattice.scripting.discovery.PackageSystem;
import net.minecraft.client.Minecraft;
import net.neoforged.bus.api.IEventBus;

import java.util.Set;

@Context()
@BeanOnlyIn.Client
public class ScriptingClientApplication {

    @Inject() @Named("forgeEventBus")
    IEventBus eventBus;

    @Inject()
    PackageSystem packageSystem;

    @PostConstruct()
    public void init() {
        eventBus.addListener(this::onResourceReloadFinished);
    }

    private void onResourceReloadFinished(ClientResourceReloadFinishEvent event) {

        Set<String> missingEngines = packageSystem.getMissingEngines();

        if(!missingEngines.isEmpty()) {
            Minecraft.getInstance().setScreen(new ScriptEngineMissingScreen(
                    missingEngines,
                    Minecraft.getInstance().screen
            ));
        }

        if(!packageSystem.getEngineErrors().isEmpty()) {
            Minecraft.getInstance().setScreen(new ScriptEngineErrorScreen(
                    packageSystem.getEngineErrors(),
                    Minecraft.getInstance().screen
            ));
        }
    }
}
