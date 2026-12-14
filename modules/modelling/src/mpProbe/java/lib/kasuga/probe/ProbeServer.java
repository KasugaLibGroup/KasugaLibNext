package lib.kasuga.probe;

import io.netty.channel.ChannelFuture;
import java.net.InetSocketAddress;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import net.minecraft.server.MinecraftServer;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.server.dedicated.DedicatedServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerConnectionListener;
import net.minecraft.world.level.storage.LevelResource;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.handling.IPayloadContext;

@EventBusSubscriber(modid="kasuga_lib")
public final class ProbeServer {
    private static volatile MinecraftServer server;
    private static final Map<Integer,ServerPlayer> players=new ConcurrentHashMap<>();
    private static final Map<Integer,Long> pulses=new ConcurrentHashMap<>();
    private static final Set<Integer> seen=ConcurrentHashMap.newKeySet();
    private static volatile boolean released, barrierDone;
    private static int readyTicks;
    private static long barrierStart;
    @SubscribeEvent public static void commands(RegisterCommandsEvent e){
        if(!ProbeRuntime.ROLE.equals("server:0"))return;
        e.getDispatcher().register(net.minecraft.commands.Commands.literal("mp_probe_control")
            .then(net.minecraft.commands.Commands.argument("action",com.mojang.brigadier.arguments.StringArgumentType.greedyString())
                .executes(ctx->{ProbeRuntime.control(com.mojang.brigadier.arguments.StringArgumentType.getString(ctx,"action"));return 1;})));
    }
    @SubscribeEvent public static void started(ServerStartedEvent e) {
        if(!ProbeRuntime.ROLE.equals("server:0")) return;
        server=e.getServer();
        ProbeRuntime.emit("WORLD_STARTED",Map.of("dedicated",server instanceof DedicatedServer));
    }
    @SubscribeEvent public static void tick(ServerTickEvent.Post e) {
        if(e.getServer()!=server || !ProbeRuntime.ROLE.equals("server:0")) return;
        ProbeRuntime.tick();
        if(ProbeRuntime.readyAt==0) {
            if(!server.isReady() || server.overworld()==null) return;
            if(++readyTicks<2) return;
            try {
                if(!(server instanceof DedicatedServer)) throw new IllegalStateException("not_dedicated");
                Path actual=server.getWorldPath(LevelResource.ROOT).toRealPath();
                Path expected=Path.of(System.getProperty("kasuga.mpProbe.world")).toRealPath();
                if(!actual.equals(expected) || !Files.isRegularFile(actual.resolve("level.dat"))) throw new IllegalStateException("wrong_fixture");
                var root=NbtIo.readCompressed(actual.resolve("level.dat"),NbtAccounter.unlimitedHeap());
                int dataVersion=root.getCompound("Data").getInt("DataVersion");
                if(dataVersion!=3955) throw new IllegalStateException("fixture_data_version:"+dataVersion);
                var dimensions=new java.util.TreeSet<String>();
                server.getAllLevels().forEach(level->dimensions.add(level.dimension().location().toString()));
                var field=ServerConnectionListener.class.getDeclaredField("channels"); field.setAccessible(true);
                var channels=(java.util.List<?>)field.get(server.getConnection());
                InetSocketAddress address=null;
                synchronized(channels) {
                    for(Object value:channels) {
                        var future=(ChannelFuture)value;
                        if(future.isSuccess() && future.channel().isActive() && future.channel().localAddress() instanceof InetSocketAddress a) address=a;
                    }
                }
                if(address==null || address.getPort()<1 || !address.getAddress().isLoopbackAddress()) throw new IllegalStateException("bound_address_missing");
                ProbeRuntime.ready(Map.of("port",address.getPort(),"address",address.toString(),"world",actual.toString(),
                        "dedicated",true,"configuredPort",server.getPort(),"dimensions",dimensions,"dataVersion",dataVersion));
            } catch(Throwable failure) {
                failure.printStackTrace(); ProbeRuntime.fail("world_or_bound_address_failed:"+failure,"server:0");
            }
        }
        if(!released && players.size()==2) {
            if(server.getPlayerList().getPlayers().size()!=2) { ProbeRuntime.fail("wrong_player_count","unknown"); return; }
            if(players.get(0).getUUID().equals(players.get(1).getUUID())) { ProbeRuntime.fail("duplicate_uuid","client:1"); return; }
            released=true; barrierStart=System.nanoTime();
            ProbeRuntime.emit("BARRIER_ARRIVE",Map.of("participant","server:0","tick",ProbeRuntime.ticks));
            players.forEach((index,player)->PacketDistributor.sendToPlayer(player,new ProbeWire(ProbeRuntime.RUN,"RELEASE",index,player.getUUID().toString())));
        }
        if(released && !barrierDone && seen.size()==2) {
            barrierDone=true;
            ProbeRuntime.emit("BARRIER_DONE",Map.of("participants",java.util.List.of("server:0","client:0","client:1"),
                    "roundTripMs",(System.nanoTime()-barrierStart)/1_000_000.0,
                    "uuids",java.util.List.of(players.get(0).getUUID().toString(),players.get(1).getUUID().toString())));
            players.forEach((index,player)->PacketDistributor.sendToPlayer(player,new ProbeWire(ProbeRuntime.RUN,"DONE",index,player.getUUID().toString())));
        }
        if(barrierDone && ProbeSyncWire.enabled()) ProbeSyncServer.tick(server,players);
    }
    public static void receive(ProbeWire p,IPayloadContext context) {
        if(p.index()<0 || p.index()>1 || !(context.player() instanceof ServerPlayer player)) { ProbeRuntime.fail("invalid_sender","unknown"); return; }
        if(!player.getUUID().toString().equals(p.uuid())) { ProbeRuntime.fail("uuid_mismatch","client:"+p.index()); return; }
        if(p.kind().equals("ARRIVE")) {
            var previous=players.putIfAbsent(p.index(),player);
            if(previous!=null && !previous.getUUID().equals(player.getUUID())) ProbeRuntime.fail("duplicate_index","client:"+p.index());
            pulses.put(p.index(),System.nanoTime());
            ProbeRuntime.emit("BARRIER_ARRIVE",Map.of("participant","client:"+p.index(),"uuid",p.uuid(),
                    "memoryConnection",context.connection().isMemoryConnection(),"remote",context.connection().getRemoteAddress().toString()));
        } else if(players.get(p.index())==player) {
            pulses.put(p.index(),System.nanoTime());
            if(p.kind().equals("SEEN")) seen.add(p.index());
        }
    }
    public static void monitor() {
        if(!ProbeRuntime.armed || !barrierDone) return;
        players.forEach((index,player)->{
            if(!player.connection.getConnection().isConnected()) ProbeRuntime.fail("game_connection_closed","client:"+index);
            if(System.nanoTime()-pulses.getOrDefault(index,0L)>TimeUnit.SECONDS.toNanos(2)) ProbeRuntime.fail("game_payload_heartbeat_lost","client:"+index);
        });
    }
}
