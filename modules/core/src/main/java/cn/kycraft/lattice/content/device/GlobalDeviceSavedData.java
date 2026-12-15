package cn.kycraft.lattice.content.device;

import com.mojang.datafixers.DataFixer;
import cn.kycraft.lattice.core.saved.ScopedNbtSavedData;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.saveddata.SavedData;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

public class GlobalDeviceSavedData extends SavedData {
    public static final Factory<GlobalDeviceSavedData> FACTORY =
            new Factory<>(GlobalDeviceSavedData::new, GlobalDeviceSavedData::new);

    protected ResourceLocation type;
    protected CompoundTag data = new CompoundTag();
    protected List<DeviceAttribute> attributes = new ArrayList<>();

    public GlobalDeviceSavedData(CompoundTag tag, HolderLookup.Provider provider) {
        String savedType = tag.getString("type");
        type = savedType.isEmpty() ? null : ResourceLocation.tryParse(savedType);
        data = tag.getCompound("deviceData");
        if (tag.contains("attributes", Tag.TAG_LIST)) {
            ListTag entries = tag.getList("attributes", Tag.TAG_COMPOUND);
            for (int i = 0; i < entries.size(); i++) {
                CompoundTag entry = entries.getCompound(i);
                readAttribute(entry.getString("type"), entry.getCompound("data"), provider);
            }
        } else {
            CompoundTag legacy = tag.getCompound("attributes");
            for (String key : legacy.getAllKeys()) readAttribute(key, legacy.getCompound(key).getCompound("data"), provider);
        }
    }

    private void readAttribute(String name, CompoundTag tag, HolderLookup.Provider provider) {
        ResourceLocation id = ResourceLocation.tryParse(name);
        if (id == null) return;
        DeviceRegistries.DEVICE_ATTRIBUTE.getOptional(id).ifPresent(type -> attributes.add(type.factory().apply(tag, provider)));
    }

    public GlobalDeviceSavedData() {}

    public void load(Device device) {
        data = device.save(new CompoundTag());
        type = DeviceRegistries.DEVICE.getKey(device.getType());
    }

    public void save(Device device) {
        if (Objects.equals(DeviceRegistries.DEVICE.getKey(device.getType()), type)) device.load(data.copy());
    }

    public Device create() {
        if (type == null) return null;
        DeviceType<?> deviceType = DeviceRegistries.DEVICE.getOptional(type).orElse(null);
        if (deviceType == null) return null;
        Device device = deviceType.create();
        device.load(data.copy());
        return device;
    }

    public static class Customized extends ScopedNbtSavedData<GlobalDeviceSavedData> {
        private final GlobalDeviceManager deviceManager;

        public Customized(GlobalDeviceManager deviceManager, Path path, HolderLookup.Provider provider, DataFixer fixer) {
            super("devices", FACTORY, path, provider, fixer);
            this.deviceManager = deviceManager;
        }

        @Override
        public void save(Path path, HolderLookup.Provider provider) {
            deviceManager.saveToData();
            super.save(path, provider);
        }
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider provider) {
        if (type != null) tag.putString("type", type.toString());
        tag.put("deviceData", data);
        ListTag entries = new ListTag();
        for (DeviceAttribute attribute : attributes) {
            DeviceAttributeType<?> attributeType = attribute.getType();
            if (!attributeType.persistent()) continue;
            ResourceLocation id = DeviceRegistries.DEVICE_ATTRIBUTE.getKey(attributeType);
            if (id == null) continue;
            CompoundTag entry = new CompoundTag();
            entry.putString("type", id.toString());
            entry.put("data", attribute.save(new CompoundTag(), provider));
            entries.add(entry);
        }
        tag.put("attributes", entries);
        return tag;
    }
}
