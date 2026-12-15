package cn.kycraft.lattice.registration.lattice.device.global;

import cn.kycraft.lattice.content.device.DeviceRegistries;
import cn.kycraft.lattice.content.device.DeviceType;
import cn.kycraft.lattice.registration.minecraft.common.MinecraftDeferRegistryReg;
import net.minecraft.resources.ResourceLocation;

import java.util.function.Supplier;

public class GlobalDeviceReg<T extends DeviceType<?>> extends MinecraftDeferRegistryReg<GlobalDeviceReg<T>, DeviceType<?>, T> {
    private final Supplier<T> factory;

    public GlobalDeviceReg(String name, Supplier<T> factory) {
        super(name, DeviceRegistries.DEVICE_KEY);
        this.factory = factory;
    }

    @Override
    protected T createObject(ResourceLocation id) {
        return factory.get();
    }
}
