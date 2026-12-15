package cn.kycraft.lattice.scripting.game;

import com.mojang.serialization.JsonOps;
import cn.kycraft.lattice.content.device.Device;
import cn.kycraft.lattice.content.device.DeviceAttribute;
import cn.kycraft.lattice.content.device.DeviceRegistries;
import cn.kycraft.lattice.content.device.GlobalDeviceManager;
import cn.kycraft.lattice.scripting.ScriptException;
import cn.kycraft.lattice.scripting.security.Api;
import cn.kycraft.lattice.scripting.value.ReusableScriptHandle;
import cn.kycraft.lattice.scripting.value.ScriptFunction;
import cn.kycraft.lattice.scripting.value.ScriptValue;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public final class ScriptDevice implements ReusableScriptHandle {
    private final ScriptGame game;
    private final UUID id;

    ScriptDevice(ScriptGame game, UUID id) {
        this.game = game;
        this.id = id;
    }

    @Api public String id() { return id.toString(); }

    @Api public void get(ScriptFunction callback) throws ScriptException {
        game.call(callback, () -> snapshot(id, device()));
    }

    static Map<String, Object> snapshot(UUID id, Device device) {
        ResourceLocation type = DeviceRegistries.DEVICE.getKey(device.getType());
        Map<String, Object> snapshot = new LinkedHashMap<>();
        snapshot.put("id", id.toString());
        snapshot.put("type", type == null ? null : type.toString());
        snapshot.put("data", device instanceof ScriptDeviceValue scripted ? GameData.decode(scripted.value()) : null);
        snapshot.put("dirty", device.isDirty());
        return snapshot;
    }

    @Api public void setData(ScriptValue value, ScriptFunction callback) throws ScriptException {
        String encoded = GameData.encode(value, ScriptWorldData.MAX_VALUE_LENGTH);
        game.call(callback, () -> {
            Device current = device();
            if (!(current instanceof ScriptDeviceValue scripted)) {
                throw new IllegalStateException("Only script-defined devices accept generic JSON data");
            }
            if (!encoded.equals(scripted.value())) {
                scripted.value(encoded);
                game.runtime.deviceManager().markChanged(id);
            }
            return true;
        });
    }

    @Api public void attributes(ScriptFunction callback) throws ScriptException {
        game.call(callback, () -> {
            device();
            List<Map<String, Object>> values = new ArrayList<>();
            HolderLookup.Provider registries = game.runtime.server().registryAccess();
            for (DeviceAttribute attribute : game.runtime.deviceManager().getAttributes(id)) {
                ResourceLocation type = DeviceRegistries.DEVICE_ATTRIBUTE.getKey(attribute.getType());
                if (type == null) continue;
                Object value;
                if (attribute instanceof ScriptDeviceAttribute scripted) value = GameData.decode(scripted.value());
                else value = GameData.decode(GameData.encodeJson(
                        NbtOps.INSTANCE.convertTo(JsonOps.INSTANCE, attribute.save(new CompoundTag(), registries)), 65_536));
                Map<String, Object> snapshot = new LinkedHashMap<>();
                snapshot.put("type", type.toString());
                snapshot.put("value", value);
                values.add(snapshot);
            }
            return values;
        });
    }

    @Api public void addAttribute(String type, ScriptValue data, ScriptFunction callback) throws ScriptException {
        ResourceLocation attributeId = GameData.id(type);
        String encoded = GameData.encode(data, 16_384);
        game.call(callback, () -> {
            device();
            GlobalDeviceManager devices = game.runtime.deviceManager();
            ScriptDeviceAttribute attribute = game.devices().attribute(attributeId, encoded);
            if (devices.getAttributes(id).contains(attribute)) return false;
            if (attribute.getType().isUnique() && !devices.queryAttribute(attribute).isEmpty()) {
                throw new IllegalArgumentException("Unique device attribute is already assigned");
            }
            devices.addAttribute(id, attribute);
            return true;
        });
    }

    @Api public void removeAttribute(String type, ScriptValue data, ScriptFunction callback) throws ScriptException {
        ResourceLocation attributeId = GameData.id(type);
        String encoded = GameData.encode(data, 16_384);
        game.call(callback, () -> {
            device();
            GlobalDeviceManager devices = game.runtime.deviceManager();
            ScriptDeviceAttribute attribute = game.devices().attribute(attributeId, encoded);
            if (!devices.getAttributes(id).contains(attribute)) return false;
            devices.removeAttribute(id, attribute);
            return true;
        });
    }

    @Api public void remove(ScriptFunction callback) throws ScriptException {
        game.call(callback, () -> {
            GlobalDeviceManager devices = game.runtime.deviceManager();
            Device current = devices.getDevice(id);
            if (current == null) return false;
            if (!(current instanceof ScriptDeviceValue)) {
                throw new IllegalStateException("Only script-defined devices can be removed");
            }
            devices.remove(id);
            return true;
        });
    }

    @Api public void merge(String sourceId, ScriptFunction callback) throws ScriptException {
        UUID source = UUID.fromString(sourceId);
        game.call(callback, () -> {
            GlobalDeviceManager devices = game.runtime.deviceManager();
            Device from = devices.getDevice(source);
            if (id.equals(source) || from == null) return false;
            if (!(device() instanceof ScriptDeviceValue) || !(from instanceof ScriptDeviceValue)) {
                throw new IllegalArgumentException("Merging through scripts requires two script-defined devices");
            }
            devices.merge(id, source);
            return true;
        });
    }

    private Device device() {
        Device device = game.runtime.deviceManager().getDevice(id);
        if (device == null) throw new IllegalStateException("Device is unavailable: " + id);
        return device;
    }

}
