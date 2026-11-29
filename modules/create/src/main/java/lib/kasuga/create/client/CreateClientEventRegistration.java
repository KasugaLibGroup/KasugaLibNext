package lib.kasuga.create.client;

import io.micronaut.context.annotation.Context;
import jakarta.annotation.PostConstruct;
import jakarta.inject.Inject;
import jakarta.inject.Named;
import lib.kasuga.create.CreateModBeans;
import lib.kasuga.create.client.rendering.ContraptionBogeyTickers;
import lib.kasuga.create.client.rendering.ContraptionLodClient;
import lib.kasuga.create.client.weather.CreateWeatherOccluders;
import lib.kasuga.inject.class_loader.BeanOnlyIn;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.common.NeoForge;

/** Resolve Create-dependent subscriber classes only after the optional client adapter is enabled. */
@Context
@CreateModBeans
@BeanOnlyIn.Client
public final class CreateClientEventRegistration {
    @Inject
    @Named("modEventBus")
    IEventBus modEventBus;

    @PostConstruct
    void register() {
        NeoForge.EVENT_BUS.register(ContraptionBogeyTickers.class);
        NeoForge.EVENT_BUS.register(ContraptionLodClient.class);
        // The old automatic subscriber selected a bus per method. Preserve that
        // split: pipeline registration is a mod event, lifetime hooks are game events.
        modEventBus.addListener(CreateWeatherOccluders::onRegisterRenderPipelines);
        NeoForge.EVENT_BUS.addListener(CreateWeatherOccluders::onClientTick);
        NeoForge.EVENT_BUS.addListener(CreateWeatherOccluders::onLevelUnload);
        NeoForge.EVENT_BUS.addListener(CreateWeatherOccluders::onLoggingOut);
    }
}
