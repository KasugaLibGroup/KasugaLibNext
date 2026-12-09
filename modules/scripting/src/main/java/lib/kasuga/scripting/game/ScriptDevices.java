package lib.kasuga.scripting.game;

import lib.kasuga.content.device.DeviceRegistries;
import lib.kasuga.content.device.DeviceAttribute;
import lib.kasuga.content.device.DeviceAttributeType;
import lib.kasuga.content.device.DeviceType;
import lib.kasuga.scripting.ScriptException;
import lib.kasuga.scripting.security.Api;
import lib.kasuga.scripting.value.ReusableScriptHandle;
import lib.kasuga.scripting.value.ScriptFunction;
import lib.kasuga.scripting.value.ScriptValue;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public final class ScriptDevices implements ReusableScriptHandle {
    private record Address(UUID id) {}
    private final ScriptGame game;
    private final Map<String, ScriptDeviceGraph> graphs = new HashMap<>();
    private final GameHandles<Address, ScriptDevice> handles = new GameHandles<>();

    ScriptDevices(ScriptGame game) { this.game = game; }

    @Api public ScriptDeviceGraph graph(String name) {
        game.requireOwner();
        game.runtime.server();
        String id = GameData.name(name);
        ScriptDeviceGraph graph = graphs.get(id);
        if (graph != null) return graph;
        if (graphs.size() >= 128) throw new IllegalStateException("Too many device graphs in this script package");
        graph = new ScriptDeviceGraph(game, id);
        graphs.put(id, graph);
        return graph;
    }

    @Api public List<String> types() {
        game.requireOwner();
        return DeviceRegistries.DEVICE.entrySet().stream().map(entry -> entry.getKey().location().toString()).sorted().toList();
    }

    @Api public ScriptDevice get(String id) {
        game.requireOwner();
        return handles.get(new Address(UUID.fromString(id)), address -> new ScriptDevice(game, address.id()));
    }

    @Api public void create(String type, ScriptFunction callback) throws ScriptException {
        ResourceLocation key = GameData.id(type);
        game.runtime.server();
        game.call(callback, () -> {
            DeviceType<?> deviceType = DeviceRegistries.DEVICE.getOptional(key)
                    .orElseThrow(() -> new IllegalArgumentException("Unknown device type: " + key));
            UUID id = game.runtime.deviceManager().createDevice(deviceType);
            return getFromHost(id);
        });
    }

    @Api public void list(ScriptFunction callback) throws ScriptException {
        game.runtime.server();
        game.call(callback, () -> game.runtime.deviceManager().getDeviceIds().stream()
                .map(this::getFromHost).toList());
    }

    @Api public int behavior(String type, String hook, ScriptFunction listener) throws ScriptException {
        return game.behavior(ScriptContentKind.DEVICE, type, hook, listener);
    }

    @Api public void findByAttribute(String type, ScriptValue data,
                                     ScriptFunction callback) throws ScriptException {
        game.runtime.server();
        ResourceLocation id = GameData.id(type);
        String encoded = GameData.encode(data, 16_384);
        game.call(callback, () -> {
            ScriptDeviceAttribute parsed = attribute(id, encoded);
            return game.runtime.deviceManager().queryAttribute(parsed).stream()
                    .map(this::getFromHost).toList();
        });
    }

    ScriptDevice getFromHost(UUID id) {
        return handles.get(new Address(id), address -> new ScriptDevice(game, address.id()));
    }

    ScriptDeviceAttribute attribute(ResourceLocation type, String value) {
        DeviceAttributeType<?> definition = DeviceRegistries.DEVICE_ATTRIBUTE.getOptional(type)
                .orElseThrow(() -> new IllegalArgumentException("Unknown device attribute: " + type));
        CompoundTag tag = new CompoundTag();
        tag.putString("value", value);
        DeviceAttribute parsed = definition.factory().apply(tag, game.runtime.server().registryAccess());
        if (!(parsed instanceof ScriptDeviceAttribute scripted)) {
            throw new IllegalArgumentException("Device attribute is not script-managed: " + type);
        }
        return scripted;
    }

}
