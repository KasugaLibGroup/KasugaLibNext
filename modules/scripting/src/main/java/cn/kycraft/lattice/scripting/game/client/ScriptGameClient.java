package cn.kycraft.lattice.scripting.game.client;

import cn.kycraft.lattice.Lattice;
import cn.kycraft.lattice.rendering.output.mc.MinecraftWorldViews;
import cn.kycraft.lattice.scripting.ScriptingSystem;
import cn.kycraft.lattice.scripting.game.ScriptFormDefinition;
import cn.kycraft.lattice.scripting.game.ScriptGamePackets;
import cn.kycraft.lattice.scripting.game.ScriptGameRuntime;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.registration.NetworkRegistry;

import java.util.Map;
import java.util.UUID;

@EventBusSubscriber(modid = Lattice.MODID, value = Dist.CLIENT)
public final class ScriptGameClient {
    private ScriptGameClient() {}

    public static void execute(Runnable action) { Minecraft.getInstance().execute(action); }

    public static Level currentLevel() { return MinecraftWorldViews.sourceLevel(); }

    static ClientLevel level() {
        ClientLevel level = MinecraftWorldViews.sourceLevel();
        if (level == null) throw new IllegalStateException("This operation requires a client world");
        return level;
    }

    static Entity findEntity(ClientLevel level, UUID id) {
        for (Entity entity : level.entitiesForRendering()) {
            if (id.equals(entity.getUUID())) return entity;
        }
        throw new IllegalArgumentException("Entity is outside the client view: " + id);
    }

    public static boolean send(CustomPacketPayload packet) {
        if (!hasChannel(packet.type().id())) return false;
        PacketDistributor.sendToServer(packet);
        return true;
    }

    public static boolean hasChannel(ResourceLocation channel) {
        ClientPacketListener connection = Minecraft.getInstance().getConnection();
        return connection != null && NetworkRegistry.hasChannel(connection, channel);
    }

    public static Connection connection() {
        ClientPacketListener listener = Minecraft.getInstance().getConnection();
        return listener == null ? null : listener.getConnection();
    }

    public static boolean sendCommand(String command) {
        ClientPacketListener connection = Minecraft.getInstance().getConnection();
        if (connection == null) return false;
        connection.sendCommand(command);
        return true;
    }

    public static void receive(ScriptGamePackets.Message message) {
        ScriptGameRuntime runtime = runtime();
        if (runtime != null) ScriptGamePackets.receive(runtime, message, null);
    }

    public static void receive(ScriptGamePackets.Rpc packet) {
        ScriptGameRuntime runtime = runtime();
        Connection connection = connection();
        if (runtime != null && connection != null) ScriptGamePackets.receiveRpc(runtime, packet, null, connection);
    }

    @SubscribeEvent
    public static void key(InputEvent.Key event) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player == null || minecraft.screen != null) return;
        clientEvent("client.key", Map.of("key", event.getKey(), "action", event.getAction(), "modifiers", event.getModifiers()));
    }

    @SubscribeEvent
    public static void mouse(InputEvent.MouseButton.Post event) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player == null || minecraft.screen != null) return;
        clientEvent("client.mouse", Map.of("button", event.getButton(), "action", event.getAction(), "modifiers", event.getModifiers()));
    }

    @SubscribeEvent
    public static void joined(ClientPlayerNetworkEvent.LoggingIn event) {
        clientEvent("client.join", Map.of("player", event.getPlayer().getStringUUID()));
    }

    @SubscribeEvent
    public static void left(ClientPlayerNetworkEvent.LoggingOut event) {
        ScriptGameRuntime runtime = runtime();
        if (runtime != null) runtime.networkDisconnected(null);
        clientEvent("client.leave", Map.of());
    }

    private static void clientEvent(String event, Map<String, Object> fields) {
        ScriptGameRuntime runtime = runtime();
        if (runtime != null) runtime.clientEvent(event, fields);
    }

    private static ScriptGameRuntime runtime() {
        return Lattice.getBean(ScriptingSystem.class).gameRuntime(null);
    }

    public static void open(ScriptGamePackets.Form form) {
        Minecraft client = Minecraft.getInstance();
        Screen screen = client.screen;
        if (form.definition().isEmpty()) {
            if (screen instanceof ScriptFormScreen current) current.dismiss(form.id());
            return;
        }
        Screen previous = screen instanceof ScriptFormScreen current ? current.previous() : screen;
        try {
            ScriptFormDefinition definition = ScriptFormDefinition.parse(form.definition());
            client.setScreen(new ScriptFormScreen(form.id(), previous, definition));
        } catch (IllegalArgumentException invalid) {
            send(new ScriptGamePackets.Reply(form.id(), true, "{}"));
        }
    }

    public static void open(ScriptGamePackets.FormFrame frame) {
        Minecraft client = Minecraft.getInstance();
        ScriptFormScreen current = client.screen instanceof ScriptFormScreen screen ? screen : null;
        boolean active = current != null && current.revision() > 0 && current.matches(frame.id());
        if (frame.definition().isEmpty()) {
            if (active && frame.revision() >= current.revision()) current.dismiss(frame.id());
            return;
        }
        if (active ? frame.revision() <= current.revision() : frame.revision() != 1) return;
        try {
            ScriptFormDefinition definition = ScriptFormDefinition.parseLive(frame.definition());
            if (active) {
                current.update(definition, frame.revision());
                return;
            }
            Screen previous = current == null ? client.screen : current.previous();
            client.setScreen(new ScriptFormScreen(frame.id(), previous, definition, frame.revision()));
        } catch (IllegalArgumentException invalid) {
            send(new ScriptGamePackets.FormInput(frame.id(), frame.revision(), ScriptGamePackets.FormInputKind.CANCEL, "", "{}"));
            if (active) current.dismiss(frame.id());
        }
    }
}
