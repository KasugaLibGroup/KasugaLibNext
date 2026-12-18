package cn.kycraft.lattice.core.saved;

import net.minecraft.Util;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.io.*;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.function.BiFunction;

/** A menu-scoped, read-only client view. The server decides which documents this menu can see. */
public final class ExternalNbtView<T> {
    private static final int CHUNK = 64 * 1024;
    private static final Map<ResourceLocation, ExternalNbtView<?>> TYPES = new HashMap<>();
    private final ResourceLocation type;
    private final BiFunction<CompoundTag, HolderLookup.Provider, T> decoder;
    private final Map<UUID, T> values = new HashMap<>();
    private final Set<UUID> failed = new HashSet<>();
    private final Map<UUID, ByteArrayOutputStream> requests = new HashMap<>();
    private Object session;
    private long version;

    public ExternalNbtView(
            ResourceLocation type, BiFunction<CompoundTag, HolderLookup.Provider, T> decoder) {
        this.type = type;
        this.decoder = decoder;
        if (TYPES.putIfAbsent(type, this) != null)
            throw new IllegalArgumentException("Duplicate view " + type);
    }

    public T get(UUID id) {
        return requests.containsKey(id) ? null : values.get(id);
    }

    public boolean failed(UUID id) {
        return failed.contains(id);
    }

    public long version() {
        return version;
    }

    public void clear() {
        requests.clear();
        values.clear();
        failed.clear();
        session = null;
        version++;
    }

    /** Called on the client thread when the owning menu changes or closes. */
    public void useSession(Object current) {
        if (session == current) return;
        clear();
        session = current;
    }

    public void send(ServerPlayer player, int menu, UUID id, CompoundTag snapshot) {
        if (snapshot == null) {
            PacketDistributor.sendToPlayer(
                    player, new Part(type, menu, id, true, true, new byte[0]));
            return;
        }
        try {
            var buffer = new ByteArrayOutputStream();
            NbtIo.writeCompressed(snapshot, buffer);
            var bytes = buffer.toByteArray();
            for (int offset = 0; offset < bytes.length; offset += CHUNK) {
                int end = Math.min(bytes.length, offset + CHUNK);
                PacketDistributor.sendToPlayer(
                        player,
                        new Part(
                                type,
                                menu,
                                id,
                                offset == 0,
                                end == bytes.length,
                                Arrays.copyOfRange(bytes, offset, end)));
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private void accept(Part p, IPayloadContext ctx) {
        var player = ctx.player();
        if (player.containerMenu.containerId != p.menu) return;
        useSession(player.containerMenu);
        if (p.first) {
            requests.put(p.id, new ByteArrayOutputStream());
            failed.remove(p.id);
            version++;
        }
        var request = requests.get(p.id);
        if (request == null) return;
        if (request.size() > (64 << 20) - p.bytes.length) {
            reject(p.id);
            return;
        }
        request.writeBytes(p.bytes);
        if (!p.last) return;
        if (request.size() == 0) {
            reject(p.id);
            return;
        }
        var registries = player.registryAccess();
        var menu = player.containerMenu;
        CompletableFuture.supplyAsync(
                        () -> {
                            try (var input = new ByteArrayInputStream(request.toByteArray())) {
                                return decoder.apply(
                                        NbtIo.readCompressed(
                                                input, NbtAccounter.create(512L << 20)),
                                        registries);
                            } catch (IOException e) {
                                throw new UncheckedIOException(e);
                            }
                        },
                        Util.backgroundExecutor())
                .whenComplete(
                        (value, error) ->
                                ctx.enqueueWork(
                                        () -> {
                                            if (requests.get(p.id) != request) return;
                                            if (player.containerMenu != menu) {
                                                requests.remove(p.id);
                                                return;
                                            }
                                            if (error != null) {
                                                reject(p.id);
                                                return;
                                            }
                                            requests.remove(p.id);
                                            failed.remove(p.id);
                                            values.put(p.id, value);
                                            version++;
                                        }));
    }

    private void reject(UUID id) {
        requests.remove(id);
        values.remove(id);
        failed.add(id);
        version++;
    }

    private record Part(
            ResourceLocation document, int menu, UUID id, boolean first, boolean last, byte[] bytes)
            implements CustomPacketPayload {
        static final Type<Part> TYPE =
                new Type<>(ResourceLocation.parse("lattice:external_nbt_view"));

        @Override
        public Type<Part> type() {
            return TYPE;
        }
    }

    static void register(RegisterPayloadHandlersEvent event) {
        StreamCodec<RegistryFriendlyByteBuf, Part> codec =
                StreamCodec.of(
                        (b, p) -> {
                            b.writeResourceLocation(p.document);
                            b.writeVarInt(p.menu);
                            b.writeUUID(p.id);
                            b.writeBoolean(p.first);
                            b.writeBoolean(p.last);
                            b.writeByteArray(p.bytes);
                        },
                        b ->
                                new Part(
                                        b.readResourceLocation(),
                                        b.readVarInt(),
                                        b.readUUID(),
                                        b.readBoolean(),
                                        b.readBoolean(),
                                        b.readByteArray(CHUNK)));
        event.registrar("1")
                .playToClient(
                        Part.TYPE,
                        codec,
                        (p, ctx) -> {
                            var view = TYPES.get(p.document);
                            if (view != null) view.accept(p, ctx);
                        });
    }
}
