package cn.kycraft.lattice.content.device;

import com.mojang.logging.LogUtils;
import io.micronaut.context.annotation.Context;
import jakarta.inject.Inject;
import jakarta.inject.Named;
import cn.kycraft.lattice.core.saved.CustomSavedDataManager;
import net.minecraft.server.MinecraftServer;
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
    private final IEventBus eventBus;
    HashMap<UUID, Device> devices = new HashMap<>();
    GlobalDeviceSavedData.Customized manager;
    private MinecraftServer server;

    @Inject() CustomSavedDataManager dataManager;

    AttributeIndex index = new AttributeIndex();

    public GlobalDeviceManager(@Named("forgeEventBus")IEventBus eventBus) {
        this.eventBus = eventBus;
        eventBus.addListener(this::onServerStarted);
        eventBus.addListener(this::onServerStopped);
    }
    public void onServerStarted(ServerStartedEvent event) {
        devices.clear();
        server = event.getServer();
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
        for (Map.Entry<UUID, Device> entry : Map.copyOf(devices).entrySet()) {
            publish(GlobalDeviceEvent.Action.LOAD, entry.getKey(), entry.getValue(), null, null);
        }
    }

    public void onServerStopped(ServerStoppedEvent event) {
        devices.clear();
        index.clear();
        manager = null;
        server = null;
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
        publish(GlobalDeviceEvent.Action.ATTRIBUTE_ADD, deviceId, devices.get(deviceId), null, attribute);
    }

    public void removeAttribute(UUID deviceId, DeviceAttribute attribute) {
        if(!this.devices.containsKey(deviceId))
            return;
        GlobalDeviceSavedData savedData = manager.computeIfAbsent(deviceId.toString());
        if (!savedData.attributes.remove(attribute)) return;
        index.notifyAttributeRemoved(deviceId, attribute);
        savedData.setDirty();
        publish(GlobalDeviceEvent.Action.ATTRIBUTE_REMOVE, deviceId, devices.get(deviceId), null, attribute);
    }

    public List<DeviceAttribute> getAttributes(UUID deviceId) {
        if(!this.devices.containsKey(deviceId))
            return List.of();
        return manager.computeIfAbsent(deviceId.toString()).attributes;
    }

    public void remove(UUID deviceId) {
        Device device = devices.get(deviceId);
        if (device == null) return;
        for (DeviceAttribute attribute : getAttributes(deviceId)) {
            index.notifyAttributeRemoved(deviceId, attribute);
        }
        this.devices.remove(deviceId);
        manager.remove(deviceId.toString());
        publish(GlobalDeviceEvent.Action.REMOVE, deviceId, device, null, null);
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
        publish(GlobalDeviceEvent.Action.CREATE, id, device, null, null);
        return id;
    }

    public void markChanged(UUID id) {
        Device device = devices.get(id);
        if (device == null) return;
        device.setDirty();
        publish(GlobalDeviceEvent.Action.CHANGE, id, device, null, null);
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
        if (target.equals(from)) return;
        Device targetDevice = this.devices.get(target);
        Device fromDevice = this.devices.get(from);
        if (targetDevice == null || fromDevice == null) return;
        List<DeviceAttribute> attributes = List.copyOf(getAttributes(from));
        targetDevice.acceptMerge(fromDevice);
        GlobalDeviceSavedData destination = manager.computeIfAbsent(target.toString());
        for (DeviceAttribute attribute : attributes) {
            if (destination.attributes.contains(attribute)) continue;
            index.notifyAttributeAdded(target, attribute);
            destination.attributes.add(attribute);
            destination.setDirty();
        }
        remove(from);
        publish(GlobalDeviceEvent.Action.MERGE, target, targetDevice, new GlobalDeviceEvent.Source(from, fromDevice), null);
    }

    private void publish(GlobalDeviceEvent.Action action, UUID id, Device device,
                         @Nullable GlobalDeviceEvent.Source source, @Nullable DeviceAttribute attribute) {
        eventBus.post(new GlobalDeviceEvent(server, action, id, device, source, attribute));
    }
}
