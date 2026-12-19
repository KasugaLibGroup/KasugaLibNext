package cn.kycraft.lattice.create;

import com.mojang.logging.LogUtils;
import com.simibubi.create.Create;

import io.micronaut.context.annotation.Context;

import jakarta.annotation.PostConstruct;

import cn.kycraft.lattice.create.content.train.device.TrainDeviceRegistry;
import cn.kycraft.lattice.create.content.train.drive.TrainDynamicsSystem;
import cn.kycraft.lattice.create.content.train.event.CarriageEvents;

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
        if(net.neoforged.fml.ModList.get().isLoaded("sable"))NeoForge.EVENT_BUS.register(cn.kycraft.lattice.create.compat.drive.ExternalTrainCarriers.class);
        var dynamics = TrainDynamicsSystem.TYPE;
        TrainDeviceRegistry.register(dynamics.id(), dynamics);
        var circuit = cn.kycraft.lattice.create.content.train.circuit.TrainCircuitSystem.TYPE;
        TrainDeviceRegistry.register(circuit.id(), circuit);
        var security = cn.kycraft.lattice.create.content.train.security.TrainSecuritySystem.TYPE;
        TrainDeviceRegistry.register(security.id(), security);
        // Initialize the application
        logger.info("LatticeApplicationCreate initialized v2.");
        logger.info("Create ID:" + Create.ID);
        logger.info("Create Name:" + Create.NAME);
    }
}
