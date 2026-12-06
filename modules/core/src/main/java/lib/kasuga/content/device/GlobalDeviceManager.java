package lib.kasuga.content.device;

import com.mojang.logging.LogUtils;
import io.micronaut.context.annotation.Context;
import jakarta.inject.Inject;
import jakarta.inject.Named;
import lib.kasuga.core.saved.CustomSavedDataManager;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import org.slf4j.Logger;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.jetbrains.annotations.Nullable;

@Context()
public class GlobalDeviceManager {
    private static final Logger LOGGER = LogUtils.getLogger();
    HashMap<UUID, Device> devices = new HashMap<>();
    GlobalDeviceSavedData.Customized manager;

    @Inject() CustomSavedDataManager dataManager;

    AttributeIndex index = new AttributeIndex();

    public GlobalDeviceManager(@Named("forgeEventBus")IEventBus eventBus) {
        eventBus.addListener(this::onServerStarted);
        eventBus.addListener(this::onServerStopped);
    }
    public void onServerStarted(ServerStartedEvent event) {
        devices.clear();
        manager = dataManager.get(
                GlobalDeviceSavedData.Customized.class,
                (p,r,f)->new GlobalDeviceSavedData.Customized(this, p, r, f)
        );
        HashMap<UUID, GlobalDeviceSavedData> allSavedData = new HashMap<>();
        for (String savedName : manager.getAllSavedNames()) {
            try {
                UUID id = UUID.fromString(savedName);
                GlobalDeviceSavedData data = manager.get(savedName);
                if (data == null) continue;
                Device device = data.create();
                if (device == null) {
                    LOGGER.warn("Global device {} has no registered type", id);
                    continue;
                }
                devices.put(id, device);
                allSavedData.put(id, data);
            } catch (RuntimeException failure) {
                LOGGER.error("Could not load global device {}", savedName, failure);
            }
        }
        index.reindex(allSavedData);
    }

    public void onServerStopped(ServerStoppedEvent event) {
        devices.clear();
        index.clear();
        manager = null;
    }

    public void saveToData() {
        for (Map.Entry<UUID, Device> idDeviceEntry : this.devices.entrySet()) {
            Device device = idDeviceEntry.getValue();
            if (!device.isDirty()) continue;
            GlobalDeviceSavedData savedData = manager.computeIfAbsent(idDeviceEntry.getKey().toString());
            savedData.load(device);
            savedData.setDirty();
            device.cleanDirty();
        }
    }

    public void addAttribute(UUID deviceId, DeviceAttribute attribute) {
        if(!this.devices.containsKey(deviceId))
            return;
        GlobalDeviceSavedData savedData = manager.computeIfAbsent(deviceId.toString());
        if (savedData.attributes.contains(attribute)) return;
        index.notifyAttributeAdded(deviceId, attribute);
        savedData.attributes.add(attribute);
        savedData.setDirty();
    }

    public void removeAttribute(UUID deviceId, DeviceAttribute attribute) {
        if(!this.devices.containsKey(deviceId))
            return;
        GlobalDeviceSavedData savedData = manager.computeIfAbsent(deviceId.toString());
        if (!savedData.attributes.remove(attribute)) return;
        index.notifyAttributeRemoved(deviceId, attribute);
        savedData.setDirty();
    }

    public List<DeviceAttribute> getAttributes(UUID deviceId) {
        if(!this.devices.containsKey(deviceId))
            return List.of();
        return manager.computeIfAbsent(deviceId.toString()).attributes;
    }

    public void remove(UUID deviceId) {
        if(!this.devices.containsKey(deviceId))
            return;
        for (DeviceAttribute attribute : getAttributes(deviceId)) {
            index.notifyAttributeRemoved(deviceId, attribute);
        }
        this.devices.remove(deviceId);
        manager.remove(deviceId.toString());
    }

    public UUID createDevice(DeviceType<?> type) {
        if (manager == null) throw new IllegalStateException("The device store is not loaded");
        if (DeviceRegistries.DEVICE.getKey(type) == null) throw new IllegalArgumentException("Device type is not registered");
        Device device = type.create();
        if (device == null || device.getType() != type) throw new IllegalStateException("Device factory returned an invalid device");
        UUID id;
        do { id = UUID.randomUUID(); }
        while (devices.containsKey(id) || manager.get(id.toString()) != null);
        GlobalDeviceSavedData data = manager.computeIfAbsent(id.toString());
        data.load(device);
        data.setDirty();
        devices.put(id, device);
        device.cleanDirty();
        return id;
    }

    public @Nullable Device getDevice(UUID id) {
        if (manager == null) throw new IllegalStateException("The device store is not loaded");
        return devices.get(id);
    }

    public List<UUID> getDeviceIds() {
        if (manager == null) throw new IllegalStateException("The device store is not loaded");
        return List.copyOf(devices.keySet());
    }

    public List<UUID> queryAttribute(DeviceAttribute attribute) {
        if (manager == null) throw new IllegalStateException("The device store is not loaded");
        return index.queryAttribute(attribute);
    }

    public void merge(UUID target, UUID from) {
        if(!this.devices.containsKey(target) || !this.devices.containsKey(from))
            return;
        Device targetDevice = this.devices.get(target);
        Device fromDevice = this.devices.get(from);
        remove(from);
        targetDevice.acceptMerge(fromDevice);
    }
}
