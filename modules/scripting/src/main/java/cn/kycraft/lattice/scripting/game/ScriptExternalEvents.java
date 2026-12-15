package cn.kycraft.lattice.scripting.game;

import cn.kycraft.lattice.Lattice;
import cn.kycraft.lattice.scripting.ScriptingSystem;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.neoforged.bus.api.Event;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.ICancellableEvent;
import net.neoforged.bus.api.IEventBus;
import org.jetbrains.annotations.Nullable;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.function.Function;

/** Lets a host mod publish selected event data to the scripts on the event's logical side. */
public final class ScriptExternalEvents {
    private static final String PREFIX = "external:";
    private static final Map<Key, Boolean> BINDINGS = new ConcurrentHashMap<>();

    private ScriptExternalEvents() {}

    public interface Subscription extends AutoCloseable {
        @Override void close();
    }

    public static <E extends Event> Subscription bindServer(IEventBus bus, Class<E> type, ResourceLocation id,
            EventPriority priority, Function<E, @Nullable MinecraftServer> server, Function<E, Map<String, Object>> snapshot) {
        return bind(bus, type, id, priority, Objects.requireNonNull(server), snapshot, null);
    }

    public static <E extends Event & ICancellableEvent> Subscription bindCancellableServer(IEventBus bus, Class<E> type,
            ResourceLocation id, EventPriority priority, Function<E, @Nullable MinecraftServer> server,
            Function<E, Map<String, Object>> snapshot) {
        return bind(bus, type, id, priority, Objects.requireNonNull(server), snapshot, event -> event.setCanceled(true));
    }

    public static <E extends Event> Subscription bindClient(IEventBus bus, Class<E> type, ResourceLocation id,
            EventPriority priority, Function<E, Map<String, Object>> snapshot) {
        return bind(bus, type, id, priority, null, snapshot, null);
    }

    static @Nullable String name(String event) {
        if (!event.startsWith(PREFIX)) return null;
        String id = GameData.name(event.substring(PREFIX.length()));
        return PREFIX + GameData.id(id);
    }

    static boolean canIntercept(String name) {
        return Boolean.TRUE.equals(BINDINGS.get(new Key(name, true)));
    }

    private static <E extends Event> Subscription bind(IEventBus bus, Class<E> type, ResourceLocation id,
            EventPriority priority, @Nullable Function<E, @Nullable MinecraftServer> server,
            Function<E, Map<String, Object>> snapshot, @Nullable Consumer<E> cancel) {
        String name = PREFIX + GameData.name(id.toString());
        Key key = new Key(name, server != null);
        AtomicBoolean active = new AtomicBoolean(true);
        Consumer<E> listener = event -> {
            if (!active.get() || !Lattice.isRunning()) return;
            MinecraftServer owner = server == null ? null : server.apply(event);
            if (server != null && owner == null) return;
            ScriptGameRuntime runtime = Lattice.getBean(ScriptingSystem.class).gameRuntime(owner);
            if (runtime == null || !runtime.listens(name)) return;

            Map<String, Object> fields = new LinkedHashMap<>(snapshot.apply(event));
            Object target = fields.get("id");
            String targetId = target == null ? id.toString() : GameData.id((String) target).toString();
            fields.put("event", name);
            fields.put("id", targetId);
            if (runtime.emit(name, targetId, fields) && cancel != null) cancel.accept(event);
        };
        if (BINDINGS.putIfAbsent(key, cancel != null) != null) {
            throw new IllegalArgumentException("Duplicate external event on the same logical side: " + name);
        }
        try {
            bus.addListener(priority, type, listener);
        } catch (RuntimeException failure) {
            BINDINGS.remove(key);
            throw failure;
        }
        return () -> {
            if (!active.compareAndSet(true, false)) return;
            try {
                bus.unregister(listener);
            } finally {
                BINDINGS.remove(key);
            }
        };
    }

    private record Key(String name, boolean server) {}
}
