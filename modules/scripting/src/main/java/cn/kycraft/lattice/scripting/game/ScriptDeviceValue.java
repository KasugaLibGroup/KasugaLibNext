package cn.kycraft.lattice.scripting.game;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import cn.kycraft.lattice.content.device.Device;
import cn.kycraft.lattice.content.device.DeviceRegistries;
import cn.kycraft.lattice.content.device.DeviceType;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;

import java.util.Map;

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

    @Override public void acceptMerge(Device fromDevice) {
        if (!(fromDevice instanceof ScriptDeviceValue source) || !id.equals(source.id)) {
            throw new IllegalArgumentException("Devices must have the same script device type");
        }
        JsonElement targetValue = GameData.json(value);
        JsonElement sourceValue = GameData.json(source.value);
        if (targetValue.equals(sourceValue)) return;
        if (!(targetValue instanceof JsonObject targetData) || !(sourceValue instanceof JsonObject sourceData)) {
            throw new IllegalArgumentException("Different device values can only be merged when both are JSON objects");
        }
        for (Map.Entry<String, JsonElement> entry : sourceData.entrySet()) {
            if (!targetData.has(entry.getKey())) targetData.add(entry.getKey(), entry.getValue());
        }
        String merged = GameData.encodeJson(targetData, ScriptWorldData.MAX_VALUE_LENGTH);
        if (!value.equals(merged)) {
            value = merged;
            setDirty();
        }
    }

    String value() { return value; }
    void value(String value) { this.value = value; }
}
