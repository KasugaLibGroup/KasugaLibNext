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

    CreateApplication() {
    }
    @PostConstruct
    public void init() {
        NeoForge.EVENT_BUS.register(CarriageEvents.class);
        var dynamics = TrainDynamicsSystem.TYPE;
        TrainDeviceRegistry.register(dynamics.id(), dynamics);
        // Initialize the application
        logger.info("KasugaLibApplicationCreate initialized v2.");
        logger.info("Create ID:" + Create.ID);
        logger.info("Create Name:" + Create.NAME);
    }
}
