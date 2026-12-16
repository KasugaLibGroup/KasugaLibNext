package cn.kycraft.lattice.registration.lattice.device.attribute;

import cn.kycraft.lattice.content.device.DeviceAttribute;
import cn.kycraft.lattice.content.device.DeviceRegistries;
import cn.kycraft.lattice.content.device.DeviceAttributeType;
import cn.kycraft.lattice.registration.minecraft.common.MinecraftDeferRegistryReg;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;

import java.util.function.BiFunction;

public class DeviceAttributeReg<T extends DeviceAttribute, U extends DeviceAttributeType<T>> extends MinecraftDeferRegistryReg<DeviceAttributeReg<T, U>, DeviceAttributeType<?>, U> implements DeviceAttributeConfigurations<DeviceAttributeReg<T, U>> {
    private BiFunction<CompoundTag, HolderLookup.Provider, T> factory;

    public DeviceAttributeReg(String name, BiFunction<CompoundTag, HolderLookup.Provider, T> deviceTypeFactory) {
        super(name, DeviceRegistries.DEVICE_ATTRIBUTE_KEY);
        this.factory = deviceTypeFactory;
    }

    @Override
    protected U createObject(ResourceLocation id) {
        DeviceAttributeType.Builder<T> type = new DeviceAttributeType.Builder<>(this.factory);
        //noinspection unchecked
        return (U) transform(DeviceAttributeModifiers.DEVICE_ATTRIBUTE, type).build();
    }
}
