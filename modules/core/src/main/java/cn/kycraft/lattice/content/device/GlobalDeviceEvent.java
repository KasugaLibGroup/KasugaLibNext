package cn.kycraft.lattice.content.device;

import net.minecraft.server.MinecraftServer;
import net.neoforged.bus.api.Event;
import org.jetbrains.annotations.Nullable;

import java.util.UUID;

/** A committed change to the world's global device store, published on the server thread. */
public final class GlobalDeviceEvent extends Event {
    public enum Action { LOAD, CREATE, CHANGE, REMOVE, MERGE, ATTRIBUTE_ADD, ATTRIBUTE_REMOVE }

    public record Source(UUID id, Device device) {}

    private final MinecraftServer server;
    private final Action action;
    private final UUID id;
    private final Device device;
    private final @Nullable Source source;
    private final @Nullable DeviceAttribute attribute;

    GlobalDeviceEvent(MinecraftServer server, Action action, UUID id, Device device,
                      @Nullable Source source, @Nullable DeviceAttribute attribute) {
        this.server = server;
        this.action = action;
        this.id = id;
        this.device = device;
        this.source = source;
        this.attribute = attribute;
    }

    public MinecraftServer server() { return server; }
    public Action action() { return action; }
    public UUID id() { return id; }
    public Device device() { return device; }
    public @Nullable Source source() { return source; }
    public @Nullable DeviceAttribute attribute() { return attribute; }
}
