package lib.kasuga.probe;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import java.util.Map;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** Disposable synchronization-chain controls; never transports world state to mutate a client. */
public record ProbeSyncWire(String runId,String kind,int index,String json) implements CustomPacketPayload {
    private static final Gson JSON=new Gson();
    public static final Type<ProbeSyncWire> TYPE=new Type<>(ResourceLocation.fromNamespaceAndPath("kasuga_lib","mp_probe_sync"));
    public static final StreamCodec<FriendlyByteBuf,ProbeSyncWire> CODEC=StreamCodec.ofMember(ProbeSyncWire::write,ProbeSyncWire::read);
    public static boolean enabled(){return !System.getProperty("kasuga.mpProbe.syncVariant","").isEmpty();}
    public static ProbeSyncWire of(String kind,int index,Map<String,?> data){return new ProbeSyncWire(ProbeRuntime.RUN,kind,index,JSON.toJson(data));}
    public JsonObject data(){return JSON.fromJson(json,JsonObject.class);}
    private void write(FriendlyByteBuf b){b.writeUtf(runId);b.writeUtf(kind);b.writeInt(index);b.writeUtf(json);}
    private static ProbeSyncWire read(FriendlyByteBuf b){return new ProbeSyncWire(b.readUtf(128),b.readUtf(32),b.readInt(),b.readUtf(16384));}
    @Override public Type<ProbeSyncWire> type(){return TYPE;}
}
