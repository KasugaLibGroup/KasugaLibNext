package lib.kasuga.scripting.game;

import lib.kasuga.content.device.Device;
import lib.kasuga.content.device.DeviceRegistries;
import lib.kasuga.content.device.DeviceType;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;

final class ScriptDeviceValue extends Device {
    private final ResourceLocation id;
    private String value;

    ScriptDeviceValue(ResourceLocation id, String initialValue) {
        this.id = id;
        this.value = initialValue;
    }

    @Override public DeviceType<?> getType() {
        return DeviceRegistries.DEVICE.getOptional(id)
                .orElseThrow(() -> new IllegalStateException("Device type is not registered: " + id));
    }

    @Override public CompoundTag save(CompoundTag tag) {
        tag.putString("value", value);
        return tag;
    }

    @Override public void load(CompoundTag tag) {
        value = tag.getString("value");
        cleanDirty();
    }

    String value() { return value; }
    void value(String value) { this.value = value; setDirty(); }
}
