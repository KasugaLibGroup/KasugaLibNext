package cn.kycraft.lattice.scripting;

import cn.kycraft.lattice.Lattice;
import cn.kycraft.lattice.scripting.client.ScriptSceneClient;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.registration.NetworkRegistry;

@EventBusSubscriber(modid = Lattice.MODID)
public record ScriptScenePayload(ResourceLocation dimension, String json) implements CustomPacketPayload {
    private static final int MAX_LENGTH = 24_576;
    private static final Type<ScriptScenePayload> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(Lattice.MODID, "script_scene"));
    private static final StreamCodec<FriendlyByteBuf, ScriptScenePayload> CODEC = StreamCodec.ofMember(
            ScriptScenePayload::write, buffer -> new ScriptScenePayload(buffer.readResourceLocation(), buffer.readUtf(MAX_LENGTH)));

    @SubscribeEvent
    public static void register(RegisterPayloadHandlersEvent event) {
        event.registrar("1").optional().playToClient(TYPE, CODEC, (payload, context) -> ScriptSceneClient.receive(payload));
    }

    static void send(ServerPlayer player, ServerLevel level, String json) {
        if (json.length() > MAX_LENGTH) throw new IllegalArgumentException("Script scene is too large");
        if (NetworkRegistry.hasChannel(player.connection, TYPE.id())) {
            PacketDistributor.sendToPlayer(player, new ScriptScenePayload(level.dimension().location(), json));
        }
    }

    private void write(FriendlyByteBuf buffer) {
        buffer.writeResourceLocation(dimension);
        buffer.writeUtf(json, MAX_LENGTH);
    }

    @Override public Type<ScriptScenePayload> type() { return TYPE; }
}
