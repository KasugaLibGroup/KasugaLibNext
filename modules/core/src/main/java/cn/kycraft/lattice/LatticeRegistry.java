package cn.kycraft.lattice;

import jakarta.inject.Singleton;
import cn.kycraft.lattice.registration.Registry;
import cn.kycraft.lattice.registration.RegistryGroup;
import net.neoforged.fml.common.EventBusSubscriber;

public class LatticeRegistry {
    public static Registry getRegistryOf(String modId) {
        return new Registry(modId);
    }
}
