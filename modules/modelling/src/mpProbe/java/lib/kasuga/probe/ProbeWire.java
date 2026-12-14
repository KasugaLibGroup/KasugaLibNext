package lib.kasuga.probe;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** One disposable barrier; deliberately not the proposed testkit protocol. */
public record ProbeWire(String runId, String kind, int index, String uuid) implements CustomPacketPayload {
    public static final Type<ProbeWire> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath("kasuga_lib", "mp_probe"));
    public static final StreamCodec<FriendlyByteBuf, ProbeWire> CODEC = StreamCodec.ofMember(
            ProbeWire::write, ProbeWire::read);
    private void write(FriendlyByteBuf b) { b.writeUtf(runId); b.writeUtf(kind); b.writeInt(index); b.writeUtf(uuid); }
    private static ProbeWire read(FriendlyByteBuf b) { return new ProbeWire(b.readUtf(128), b.readUtf(32), b.readInt(), b.readUtf(64)); }
    @Override public Type<ProbeWire> type() { return TYPE; }
}
