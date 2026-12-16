package cn.kycraft.lattice.testkit.internal.multiplayer;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

record SessionPayload(String json) implements CustomPacketPayload {
    static final String PROTOCOL="testkit-mp/1";
    static final Gson JSON=new com.google.gson.GsonBuilder().serializeNulls().create();
    static final Type<SessionPayload> TYPE=new Type<>(ResourceLocation.fromNamespaceAndPath("lattice","testkit/multiplayer"));
    static final StreamCodec<FriendlyByteBuf,SessionPayload> CODEC=StreamCodec.ofMember((p,b)->b.writeUtf(p.json),(b)->new SessionPayload(b.readUtf(65536)));
    JsonObject object(){return JSON.fromJson(json,JsonObject.class);}
    @Override public Type<SessionPayload> type(){return TYPE;}
}
