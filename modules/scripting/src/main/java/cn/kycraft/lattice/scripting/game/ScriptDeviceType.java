package cn.kycraft.lattice.scripting.game;

import cn.kycraft.lattice.content.device.DeviceType;
import cn.kycraft.lattice.content.device.DeviceRegistries;
import net.minecraft.resources.ResourceLocation;

final class ScriptDeviceType extends DeviceType<ScriptDeviceValue> {
    final ResourceLocation id;
    private final String initialValue;

    ScriptDeviceType(ResourceLocation id, String initialValue) {
        super(() -> null);
        this.id = id;
        this.initialValue = initialValue;
    }

    @Override public ScriptDeviceValue create() { return new ScriptDeviceValue(id, initialValue); }

    boolean isRegistered() { return DeviceRegistries.DEVICE.getOptional(id).orElse(null) == this; }
}
