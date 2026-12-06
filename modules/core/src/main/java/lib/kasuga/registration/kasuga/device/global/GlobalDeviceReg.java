package lib.kasuga.registration.kasuga.device.global;

import lib.kasuga.content.device.DeviceRegistries;
import lib.kasuga.content.device.DeviceType;
import lib.kasuga.registration.minecraft.common.MinecraftDeferRegistryReg;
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
