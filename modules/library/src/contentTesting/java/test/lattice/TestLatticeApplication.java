package test.lattice;

import com.mojang.logging.LogUtils;
import io.micronaut.context.annotation.Context;
import jakarta.annotation.PostConstruct;
import cn.kycraft.lattice.LatticeApplication;
import cn.kycraft.lattice.registration.Registry;
import org.slf4j.Logger;

@Context()
public class TestLatticeApplication {
    private Logger logger = LogUtils.getLogger();
    public static Registry REGISTRY = LatticeApplication.REGISTRY;

    @PostConstruct()
    public void init() {
        logger.info("Lattice Test Application Context initialized.");
    }
}
