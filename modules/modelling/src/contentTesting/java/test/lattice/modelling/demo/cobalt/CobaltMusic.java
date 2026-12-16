package test.lattice.modelling.demo.cobalt;

import io.micronaut.context.annotation.Context;
import jakarta.annotation.PostConstruct;
import cn.kycraft.lattice.registration.minecraft.sound.SoundReg;
import test.lattice.modelling.ModellingTestApplication;

/** The demo consumes Lattice's registration API; the runtime/player is a library facility. */
@Context
public final class CobaltMusic {
    @PostConstruct public void register() {
        SoundReg.of("cobalt_blue_music").setParent(ModellingTestApplication.registry);
    }
}
