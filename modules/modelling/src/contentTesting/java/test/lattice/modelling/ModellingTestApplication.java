package test.lattice.modelling;

import com.mojang.logging.LogUtils;
import io.micronaut.context.annotation.Context;
import jakarta.annotation.PostConstruct;
import jakarta.inject.Inject;
import jakarta.inject.Named;
import cn.kycraft.lattice.LatticeApplication;
import cn.kycraft.lattice.registration.Registry;
import net.neoforged.bus.api.IEventBus;
import org.slf4j.Logger;

@Context()
public class ModellingTestApplication {
    public static Registry registry = LatticeApplication.REGISTRY;
    private final Logger logger = LogUtils.getLogger();

    @Inject() @Named("modEventBus") IEventBus eventBus;

    @PostConstruct()
    public void init() {
        logger.info("ModellingTestApplication initialized, reusing LatticeApplication.REGISTRY");
    }
}
