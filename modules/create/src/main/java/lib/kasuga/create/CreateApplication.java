package lib.kasuga.create;

import com.mojang.logging.LogUtils;
import com.simibubi.create.Create;

import io.micronaut.context.annotation.Context;

import jakarta.annotation.PostConstruct;

import lib.kasuga.create.content.train.device.TrainDeviceRegistry;
import lib.kasuga.create.content.train.drive.TrainDynamicsSystem;
import lib.kasuga.create.content.train.event.CarriageEvents;

import net.neoforged.neoforge.common.NeoForge;

import org.slf4j.Logger;

@Context
@CreateModBeans()
public class CreateApplication {
    Logger logger = LogUtils.getLogger();

    CreateApplication() {}

    @PostConstruct
    public void init() {
        NeoForge.EVENT_BUS.register(CarriageEvents.class);
        if(net.neoforged.fml.ModList.get().isLoaded("sable"))NeoForge.EVENT_BUS.register(lib.kasuga.create.compat.drive.ExternalTrainCarriers.class);
        var dynamics = TrainDynamicsSystem.TYPE;
        TrainDeviceRegistry.register(dynamics.id(), dynamics);
        var circuit = lib.kasuga.create.content.train.circuit.TrainCircuitSystem.TYPE;
        TrainDeviceRegistry.register(circuit.id(), circuit);
        var security = lib.kasuga.create.content.train.security.TrainSecuritySystem.TYPE;
        TrainDeviceRegistry.register(security.id(), security);
        // Initialize the application
        logger.info("KasugaLibApplicationCreate initialized v2.");
        logger.info("Create ID:" + Create.ID);
        logger.info("Create Name:" + Create.NAME);
    }
}
