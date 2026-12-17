package cn.kycraft.lattice.create.client;

import io.micronaut.context.annotation.Context;
import jakarta.annotation.PostConstruct;
import jakarta.inject.Inject;
import jakarta.inject.Named;
import cn.kycraft.lattice.create.CreateModBeans;
import cn.kycraft.lattice.create.client.rendering.BogeyModelRenderer;
import cn.kycraft.lattice.create.client.rendering.ContraptionBogeyTickers;
import cn.kycraft.lattice.create.client.rendering.ContraptionLodClient;
import cn.kycraft.lattice.create.client.sync.TrainDeviceClientEvents;
import cn.kycraft.lattice.create.client.weather.ContraptionSurfaceMistRenderer;
import cn.kycraft.lattice.create.client.weather.ContraptionWeatherEffects;
import cn.kycraft.lattice.create.client.weather.CreateWeatherOccluders;
import cn.kycraft.lattice.inject.class_loader.BeanOnlyIn;
import net.neoforged.bus.api.IEventBus;

/** Registers listeners after the host has confirmed that the Create classes are available. */
@Context
@CreateModBeans
@BeanOnlyIn.Client
public final class CreateClientEvents {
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
