package cn.kycraft.lattice.scripting.game;

import com.google.gson.JsonElement;
import cn.kycraft.lattice.content.device.DeviceAttribute;
import cn.kycraft.lattice.content.device.DeviceAttributeType;
import cn.kycraft.lattice.content.device.DeviceRegistries;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;

import java.util.Objects;

final class ScriptDeviceAttribute extends DeviceAttribute {
    private final ResourceLocation id;
    private final String value;
    private final JsonElement comparableValue;

    ScriptDeviceAttribute(ResourceLocation id, String value) {
        this.id = id;
        this.value = value;
        this.comparableValue = GameData.json(value);
    }

    @Override public DeviceAttributeType<?> getType() {
        return DeviceRegistries.DEVICE_ATTRIBUTE.getOptional(id)
                .orElseThrow(() -> new IllegalStateException("Device attribute is not registered: " + id));
    }

    @Override public CompoundTag save(CompoundTag tag, HolderLookup.Provider provider) {
        tag.putString("value", value);
        return tag;
    }

    String value() { return value; }

    @Override public boolean equals(Object other) {
        return other instanceof ScriptDeviceAttribute attribute && id.equals(attribute.id)
                && comparableValue.equals(attribute.comparableValue);
    }

    @Override public int hashCode() { return Objects.hash(id, comparableValue); }
}
