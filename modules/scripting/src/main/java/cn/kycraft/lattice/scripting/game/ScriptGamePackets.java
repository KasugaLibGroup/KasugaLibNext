package cn.kycraft.lattice.scripting.game;

import cn.kycraft.lattice.Lattice;
import cn.kycraft.lattice.scripting.ScriptingSystem;
import cn.kycraft.lattice.scripting.game.client.ScriptGameClient;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.Connection;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.registration.NetworkRegistry;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;
import org.jetbrains.annotations.Nullable;

import java.util.Map;
import java.util.UUID;
import java.util.function.Predicate;

@EventBusSubscriber(modid = Lattice.MODID)
public final class ScriptGamePackets {
    private static final int MAX_PACKAGE_LENGTH = 192;
    private static final int MAX_CHANNEL_LENGTH = 96;
    // Each of the six text fields can expand sixfold when escaped as JSON.
    private static final int MAX_LIVE_ANSWERS = 24 * 1024;

    private ScriptGamePackets() {}

    @SubscribeEvent
    public static void register(RegisterPayloadHandlersEvent event) {
        PayloadRegistrar registrar = event.registrar("1").optional();
        registrar.playBidirectional(Message.TYPE, Message.CODEC, (message, context) -> {
            if (context.player() instanceof ServerPlayer player) receive(message, player);
            else ScriptGameClient.receive(message);
        });
        registrar.playBidirectional(Rpc.TYPE, Rpc.CODEC, (packet, context) -> {
            if (context.player() instanceof ServerPlayer player) {
                ScriptGameRuntime game = Lattice.getBean(ScriptingSystem.class).gameRuntime(player.getServer());
                if (game != null) receiveRpc(game, packet, player.getUUID(), player.connection.getConnection());
            } else {
                ScriptGameClient.receive(packet);
            }
        });
        registrar.playToClient(Form.TYPE, Form.CODEC, (form, context) -> ScriptGameClient.open(form));
        registrar.playToServer(Reply.TYPE, Reply.CODEC, (reply, context) -> {
            if (!(context.player() instanceof ServerPlayer player)) return;
            ScriptGameRuntime game = Lattice.getBean(ScriptingSystem.class).gameRuntime(player.getServer());
            if (game != null) game.pendingForms.receive(player, reply);
        });
        registrar.playToClient(FormFrame.TYPE, FormFrame.CODEC, (form, context) -> ScriptGameClient.open(form));
        registrar.playToServer(FormInput.TYPE, FormInput.CODEC, (input, context) -> {
            if (!(context.player() instanceof ServerPlayer player)) return;
            ScriptGameRuntime game = Lattice.getBean(ScriptingSystem.class).gameRuntime(player.getServer());
            if (game != null) game.pendingForms.receive(player, input);
        });
        registrar.playToClient(NativeMenuSupport.TYPE, NativeMenuSupport.CODEC, (support, context) -> {});
        registrar.playToServer(NativeMenuInput.TYPE, NativeMenuInput.CODEC, (input, context) -> {
            if (!(context.player() instanceof ServerPlayer player)
                    || player.containerMenu.containerId != input.containerId()
                    || !(player.containerMenu instanceof ScriptNativeMenu menu)) return;
            menu.receiveInput(player, input.session(), input.control(), input.value());
        });
    }

    static boolean nativeMenus(ServerPlayer player) {
        return NetworkRegistry.hasChannel(player.connection, NativeMenuSupport.TYPE.id());
    }

    private record NativeMenuSupport() implements CustomPacketPayload {
        private static final Type<NativeMenuSupport> TYPE = ScriptGamePackets.type("script_native_menu");
        private static final StreamCodec<FriendlyByteBuf, NativeMenuSupport> CODEC = StreamCodec.unit(new NativeMenuSupport());

        @Override public Type<NativeMenuSupport> type() { return TYPE; }
    }

    public record NativeMenuInput(int containerId, UUID session, String control, String value) implements CustomPacketPayload {
        private static final Type<NativeMenuInput> TYPE = ScriptGamePackets.type("script_native_menu_input");
        private static final StreamCodec<FriendlyByteBuf, NativeMenuInput> CODEC = StreamCodec.ofMember(
                NativeMenuInput::write, buffer -> new NativeMenuInput(buffer.readVarInt(),
                        buffer.readUUID(), buffer.readUtf(MAX_CHANNEL_LENGTH),
                        buffer.readUtf(ScriptMenuDefinition.MAX_INPUT_LENGTH)));

        private void write(FriendlyByteBuf buffer) {
            buffer.writeVarInt(containerId);
            buffer.writeUUID(session);
            buffer.writeUtf(control, MAX_CHANNEL_LENGTH);
            buffer.writeUtf(value, ScriptMenuDefinition.MAX_INPUT_LENGTH);
        }

        @Override public Type<NativeMenuInput> type() { return TYPE; }
    }

    private static void receive(Message message, ServerPlayer player) {
        ScriptGameRuntime game = Lattice.getBean(ScriptingSystem.class).gameRuntime(player.getServer());
        if (game != null) receive(game, message, player.getUUID());
    }

    public static void receive(ScriptGameRuntime game, Message message, UUID player) {
        try {
            game.receive(message.packageName(), GameData.name(message.channel()), message.encoded(), player);
        } catch (IllegalArgumentException invalid) {
            // Malformed data is discarded before a script callback is queued.
        }
    }

    static boolean send(ServerPlayer player, CustomPacketPayload packet) {
        if (!NetworkRegistry.hasChannel(player.connection, packet.type().id())) return false;
        PacketDistributor.sendToPlayer(player, packet);
        return true;
    }

    public static void receiveRpc(ScriptGameRuntime game, Rpc packet, @Nullable UUID player, Connection connection) {
        try {
            GameData.name(packet.channel());
            game.receiveRpc(packet, new ScriptNetwork.Peer(player, connection));
        } catch (IllegalArgumentException invalid) {
            // Ignore malformed data before dispatching to the package thread.
        }
    }

    static Map<String, Boolean> capabilities(Predicate<ResourceLocation> hasChannel) {
        return Map.of("messages", hasChannel.test(Message.TYPE.id()), "requests", hasChannel.test(Rpc.TYPE.id()),
                "forms", hasChannel.test(Form.TYPE.id()) && hasChannel.test(Reply.TYPE.id()),
                "liveForms", liveForms(hasChannel));
    }

    static boolean liveForms(Predicate<ResourceLocation> hasChannel) {
        return hasChannel.test(FormFrame.TYPE.id()) && hasChannel.test(FormInput.TYPE.id());
    }

    private static <T extends CustomPacketPayload> CustomPacketPayload.Type<T> type(String id) {
        return new CustomPacketPayload.Type<>(ResourceLocation.fromNamespaceAndPath(Lattice.MODID, id));
    }

    public record Message(String packageName, String channel, String encoded) implements CustomPacketPayload {
        private static final Type<Message> TYPE = ScriptGamePackets.type("script_game_message");
        private static final StreamCodec<FriendlyByteBuf, Message> CODEC = StreamCodec.ofMember(
                Message::write, buffer -> new Message(buffer.readUtf(MAX_PACKAGE_LENGTH),
                        buffer.readUtf(MAX_CHANNEL_LENGTH), buffer.readUtf(ScriptNetwork.MAX_PAYLOAD)));

        public Message {
            if (packageName.isEmpty() || packageName.length() > MAX_PACKAGE_LENGTH) {
                throw new IllegalArgumentException("Invalid script package name for networking");
            }
        }

        private void write(FriendlyByteBuf buffer) {
            buffer.writeUtf(packageName, MAX_PACKAGE_LENGTH);
            buffer.writeUtf(channel, MAX_CHANNEL_LENGTH);
            buffer.writeUtf(encoded, ScriptNetwork.MAX_PAYLOAD);
        }

        @Override public Type<Message> type() { return TYPE; }
    }

    public enum RpcKind { REQUEST, SUCCESS, FAILURE }

    public record Rpc(String packageName, String channel, UUID id, RpcKind kind, String body) implements CustomPacketPayload {
        private static final Type<Rpc> TYPE = ScriptGamePackets.type("script_game_rpc");
        private static final StreamCodec<FriendlyByteBuf, Rpc> CODEC = StreamCodec.ofMember(
                Rpc::write, buffer -> new Rpc(buffer.readUtf(MAX_PACKAGE_LENGTH), buffer.readUtf(MAX_CHANNEL_LENGTH),
                        buffer.readUUID(), buffer.readEnum(RpcKind.class), buffer.readUtf(ScriptNetwork.MAX_PAYLOAD)));

        public Rpc {
            if (packageName.isEmpty() || packageName.length() > MAX_PACKAGE_LENGTH) {
                throw new IllegalArgumentException("Invalid script package name for networking");
            }
        }

        private void write(FriendlyByteBuf buffer) {
            buffer.writeUtf(packageName, MAX_PACKAGE_LENGTH);
            buffer.writeUtf(channel, MAX_CHANNEL_LENGTH);
            buffer.writeUUID(id);
            buffer.writeEnum(kind);
            buffer.writeUtf(body, ScriptNetwork.MAX_PAYLOAD);
        }

        @Override public Type<Rpc> type() { return TYPE; }
    }

    public record Form(UUID id, String definition) implements CustomPacketPayload {
        private static final Type<Form> TYPE = ScriptGamePackets.type("script_game_form");
        private static final StreamCodec<FriendlyByteBuf, Form> CODEC = StreamCodec.ofMember(
                Form::write, buffer -> new Form(buffer.readUUID(), buffer.readUtf(ScriptFormDefinition.MAX_LENGTH)));

        private void write(FriendlyByteBuf buffer) {
            buffer.writeUUID(id);
            buffer.writeUtf(definition, ScriptFormDefinition.MAX_LENGTH);
        }

        @Override public Type<Form> type() { return TYPE; }
    }

    public record Reply(UUID id, boolean cancelled, String answers) implements CustomPacketPayload {
        private static final Type<Reply> TYPE = ScriptGamePackets.type("script_game_form_reply");
        private static final StreamCodec<FriendlyByteBuf, Reply> CODEC = StreamCodec.ofMember(
                Reply::write, buffer -> new Reply(buffer.readUUID(), buffer.readBoolean(),
                        buffer.readUtf(ScriptFormDefinition.MAX_LENGTH)));

        private void write(FriendlyByteBuf buffer) {
            buffer.writeUUID(id);
            buffer.writeBoolean(cancelled);
            buffer.writeUtf(answers, ScriptFormDefinition.MAX_LENGTH);
        }

        @Override public Type<Reply> type() { return TYPE; }
    }

    public record FormFrame(UUID id, int revision, String definition) implements CustomPacketPayload {
        private static final Type<FormFrame> TYPE = ScriptGamePackets.type("script_game_form_frame");
        private static final StreamCodec<FriendlyByteBuf, FormFrame> CODEC = StreamCodec.ofMember(
                FormFrame::write, buffer -> new FormFrame(buffer.readUUID(), buffer.readVarInt(),
                        buffer.readUtf(ScriptFormDefinition.MAX_LENGTH)));

        private void write(FriendlyByteBuf buffer) {
            buffer.writeUUID(id);
            buffer.writeVarInt(revision);
            buffer.writeUtf(definition, ScriptFormDefinition.MAX_LENGTH);
        }

        @Override public Type<FormFrame> type() { return TYPE; }
    }

    public enum FormInputKind { CHANGE, ACTION, SUBMIT, CANCEL }

    public record FormInput(UUID id, int revision, FormInputKind kind, String action, String values) implements CustomPacketPayload {
        private static final Type<FormInput> TYPE = ScriptGamePackets.type("script_game_form_input");
        private static final StreamCodec<FriendlyByteBuf, FormInput> CODEC = StreamCodec.ofMember(
                FormInput::write, buffer -> new FormInput(buffer.readUUID(), buffer.readVarInt(),
                        buffer.readEnum(FormInputKind.class), buffer.readUtf(MAX_CHANNEL_LENGTH),
                        buffer.readUtf(MAX_LIVE_ANSWERS)));

        private void write(FriendlyByteBuf buffer) {
            buffer.writeUUID(id);
            buffer.writeVarInt(revision);
            buffer.writeEnum(kind);
            buffer.writeUtf(action, MAX_CHANNEL_LENGTH);
            buffer.writeUtf(values, MAX_LIVE_ANSWERS);
        }

        @Override public Type<FormInput> type() { return TYPE; }
    }
}
