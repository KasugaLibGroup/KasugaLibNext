package test.kasuga;

import com.mojang.logging.LogUtils;
import io.micronaut.context.annotation.Context;
import jakarta.annotation.PostConstruct;
import lib.kasuga.KasugaLibApplication;
import lib.kasuga.registration.Registry;
import org.slf4j.Logger;

@Context()
public class TestKasugaLibApplication {
    private Logger logger = LogUtils.getLogger();
    public static Registry REGISTRY = KasugaLibApplication.REGISTRY;

    @PostConstruct()
    public void init() {
        logger.info("KasugaLib Test Application Context initialized.");
    }
}
