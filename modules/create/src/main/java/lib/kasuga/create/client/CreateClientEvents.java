package lib.kasuga.create.client;

import io.micronaut.context.annotation.Context;
import jakarta.annotation.PostConstruct;
import jakarta.inject.Inject;
import jakarta.inject.Named;
import lib.kasuga.create.CreateModBeans;
import lib.kasuga.create.client.rendering.ContraptionBogeyTickers;
import lib.kasuga.create.client.rendering.ContraptionLodClient;
import lib.kasuga.create.client.sync.TrainDeviceClientEvents;
import lib.kasuga.create.client.weather.CreateWeatherOccluders;
import lib.kasuga.inject.class_loader.BeanOnlyIn;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.common.NeoForge;

@Context
@CreateModBeans
@BeanOnlyIn.Client
public class CreateClientEvents {
    @Inject
    @Named("modEventBus")
    IEventBus modEventBus;

    @PostConstruct
    void register() {
        modEventBus.addListener(CreateWeatherOccluders::onRegisterRenderPipelines);
        IEventBus gameBus = NeoForge.EVENT_BUS;
        gameBus.addListener(CreateWeatherOccluders::onClientTick);
        gameBus.addListener(CreateWeatherOccluders::onLevelUnload);
        gameBus.addListener(CreateWeatherOccluders::onLoggingOut);
        gameBus.addListener(ContraptionBogeyTickers::onClientTick);
        gameBus.addListener(ContraptionLodClient::levelUnloaded);
        gameBus.addListener(TrainDeviceClientEvents::onLogout);
    }
}
