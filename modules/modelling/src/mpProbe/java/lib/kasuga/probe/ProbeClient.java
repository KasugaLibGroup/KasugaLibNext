package lib.kasuga.probe;

import java.util.Map;
import java.util.concurrent.ConcurrentLinkedQueue;
import net.minecraft.client.Minecraft;
import net.minecraft.network.Connection;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.handling.IPayloadContext;

@EventBusSubscriber(modid="kasuga_lib",value=Dist.CLIENT)
public final class ProbeClient {
    private static volatile Connection connection;
    private static final ConcurrentLinkedQueue<String> messages=new ConcurrentLinkedQueue<>();
    private static int readyTicks;
    private static long lastPulse;
    private static String uuid;
    private static boolean done;
    @SubscribeEvent public static void tick(ClientTickEvent.Post e) {
        if(!ProbeRuntime.ROLE.startsWith("client:") || ProbeRuntime.closing) return;
        ProbeRuntime.tick();
        var mc=Minecraft.getInstance();
        if(ProbeRuntime.readyAt!=0 && (mc.getConnection()==null || connection==null || !connection.isConnected())){
            ProbeRuntime.fail("game_connection_closed","server:0");return;
        }
        if(ProbeRuntime.readyAt==0) {
            if(mc.level==null || mc.player==null || mc.gameMode==null || mc.getConnection()==null
                    || mc.screen!=null || mc.getOverlay()!=null) return;
            if(mc.getSingleplayerServer()!=null || mc.getConnection().getConnection().isMemoryConnection()) {
                ProbeRuntime.fail("integrated_or_memory_connection",ProbeRuntime.ROLE); return;
            }
            if(mc.player.level()!=mc.level || mc.level.getEntity(mc.player.getId())!=mc.player
                    || !mc.level.getChunkSource().hasChunk(mc.player.chunkPosition().x,mc.player.chunkPosition().z)) return;
            if(++readyTicks<2) return;
            connection=mc.getConnection().getConnection(); uuid=mc.player.getUUID().toString();
            ProbeRuntime.ready(Map.of("uuid",uuid,"dimension",mc.level.dimension().location().toString(),
                    "remote",connection.getRemoteAddress().toString(),"memoryConnection",false,"integratedServer",false));
            PacketDistributor.sendToServer(new ProbeWire(ProbeRuntime.RUN,"ARRIVE",index(),uuid));
        }
        String message;
        while((message=messages.poll())!=null) {
            if(message.equals("RELEASE")) {
                ProbeRuntime.emit("BARRIER_RELEASE",Map.of("tick",ProbeRuntime.ticks));
                PacketDistributor.sendToServer(new ProbeWire(ProbeRuntime.RUN,"SEEN",index(),uuid));
            } else if(message.equals("DONE")) {
                done=true; ProbeRuntime.emit("BARRIER_DONE",Map.of("tick",ProbeRuntime.ticks));
            }
        }
        if(System.nanoTime()-lastPulse>250_000_000L) {
            lastPulse=System.nanoTime(); PacketDistributor.sendToServer(new ProbeWire(ProbeRuntime.RUN,"PULSE",index(),uuid));
        }
        if(done && ProbeSyncWire.enabled()) ProbeSyncClient.tick(mc,connection,index());
    }
    private static int index() { return Integer.parseInt(ProbeRuntime.ROLE.substring(7)); }
    public static void receive(ProbeWire p,IPayloadContext c) { messages.add(p.kind()); }
    public static void monitor() {
        if(ProbeSyncWire.enabled())ProbeSyncClient.monitor();
        if(ProbeRuntime.armed && done && connection!=null && !connection.isConnected())
            ProbeRuntime.fail("game_connection_closed","server:0");
    }
}
