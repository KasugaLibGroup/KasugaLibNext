package test.lattice.create;

import io.micronaut.context.annotation.Context;
import jakarta.annotation.PostConstruct;
import cn.kycraft.lattice.LatticeApplication;
import cn.kycraft.lattice.create.CreateModBeans;
import test.lattice.create.track.ExampleTracks;
import test.lattice.create.bogey.AllExampleBogey;

@Context
@CreateModBeans
public final class CreateContentTestApplication {
    @PostConstruct
    void init() {
        AllExampleBogey.register(LatticeApplication.REGISTRY);
        ExampleTracks.register(LatticeApplication.REGISTRY);
    }
}
