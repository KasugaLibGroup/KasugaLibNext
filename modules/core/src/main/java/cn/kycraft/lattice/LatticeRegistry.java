package cn.kycraft.lattice;

import jakarta.inject.Singleton;
import cn.kycraft.lattice.registration.Registry;
import cn.kycraft.lattice.registration.RegistryGroup;
import net.neoforged.fml.common.EventBusSubscriber;

/** Factory facade for creating independent {@link Registry} roots owned by downstream mods. */
public class LatticeRegistry {
    /**
     * Creates a registration root bound to a mod id.
     *
     * <p>The returned registry applies {@code modId} as the default namespace for every child
     * registered below it. Call {@link Registry#register(net.neoforged.bus.api.IEventBus)}
     * during mod construction and {@link Registry#registerClient(net.neoforged.bus.api.IEventBus)}
     * on the client when client-side entries are needed.</p>
     *
     * @param modId the owning mod's id; conventions require lowercase letters, digits and underscores
     * @return a new registration root for that mod
     */
    public static Registry getRegistryOf(String modId) {
        return new Registry(modId);
    }
}
