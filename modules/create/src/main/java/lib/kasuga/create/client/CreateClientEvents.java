package lib.kasuga.create.client;

import io.micronaut.context.annotation.Context;
import jakarta.annotation.PostConstruct;
import jakarta.inject.Inject;
import jakarta.inject.Named;
import lib.kasuga.create.CreateModBeans;
import lib.kasuga.create.client.rendering.BogeyModelRenderer;
import lib.kasuga.create.client.rendering.ContraptionBogeyTickers;
import lib.kasuga.create.client.rendering.ContraptionLodClient;
import lib.kasuga.create.client.sync.TrainDeviceClientEvents;
import lib.kasuga.create.client.weather.ContraptionSurfaceMistRenderer;
import lib.kasuga.create.client.weather.ContraptionWeatherEffects;
import lib.kasuga.create.client.weather.CreateWeatherOccluders;
import lib.kasuga.inject.class_loader.BeanOnlyIn;
import net.neoforged.bus.api.IEventBus;

/** Registers listeners after the host has confirmed that the Create classes are available. */
@Context
@CreateModBeans
@BeanOnlyIn.Client
final class CreateClientEvents {
    @Inject @Named("modEventBus") IEventBus modBus;
    @Inject @Named("forgeEventBus") IEventBus gameBus;

    @PostConstruct
    void install() {
        modBus.addListener(CreateWeatherOccluders::onRegisterRenderPipelines);
        modBus.addListener(ContraptionSurfaceMistRenderer::register);
        gameBus.addListener(CreateWeatherOccluders::onClientTick);
        gameBus.addListener(CreateWeatherOccluders::onLevelUnload);
        gameBus.addListener(CreateWeatherOccluders::onLoggingOut);
        gameBus.addListener(ContraptionWeatherEffects::onClientTick);
        gameBus.addListener(BogeyModelRenderer::levelUnloaded);
        gameBus.addListener(ContraptionBogeyTickers::onClientTick);
        gameBus.addListener(ContraptionLodClient::levelUnloaded);
        gameBus.addListener(TrainDeviceClientEvents::onLogout);
    }
}
