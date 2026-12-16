package cn.kycraft.lattice.testkit.internal.multiplayer;

import com.google.gson.JsonObject;
import io.netty.channel.ChannelFuture;
import java.net.InetSocketAddress;
import java.nio.file.Path;
import java.util.Map;
import java.util.TreeSet;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.dedicated.DedicatedServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerConnectionListener;
import net.minecraft.world.level.storage.LevelResource;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

@EventBusSubscriber(modid="lattice")
public final class MultiplayerServerHost {
    private static MinecraftServer server;
    private static int readyTicks;
    @SubscribeEvent public static void commands(RegisterCommandsEvent event){
        if(System.getProperty("lattice.mp.topologyRunId")==null)return;
        event.getDispatcher().register(net.minecraft.commands.Commands.literal("testkit_mp")
            .then(net.minecraft.commands.Commands.argument("action",com.mojang.brigadier.arguments.StringArgumentType.greedyString()).executes(ctx->{
                var runtime=MultiplayerRuntime.active;if(runtime!=null)runtime.control(com.mojang.brigadier.arguments.StringArgumentType.getString(ctx,"action"));return 1;
            })));
    }
    @SubscribeEvent public static void started(ServerStartedEvent event){
        if(System.getProperty("lattice.mp.topologyRunId")!=null)server=event.getServer();
    }
    @SubscribeEvent public static void tick(ServerTickEvent.Post event){
        var runtime=MultiplayerRuntime.active;if(runtime==null||event.getServer()!=server)return;
        if(runtime.config.participant().role()!=cn.kycraft.lattice.testkit.ParticipantRole.SERVER)return;
        runtime.installBackend(new DedicatedPlayerBackend(server,runtime));
        runtime.postTick();if(runtime.ready()||runtime.closing())return;
        if(!(server instanceof DedicatedServer)||!server.isRunning()||!server.isReady()||server.overworld()==null)return;
        try{
            var dimensions=new TreeSet<String>();server.getAllLevels().forEach(level->dimensions.add(level.dimension().location().toString()));
            if(!dimensions.equals(new TreeSet<>(runtime.config.dimensions())))throw new IllegalStateException("FIXTURE_DIMENSIONS_MISMATCH");
            Path actual=server.getWorldPath(LevelResource.ROOT).toRealPath();
            if(!actual.equals(runtime.config.world().toRealPath()))throw new IllegalStateException("FIXTURE_WORLD_PATH_MISMATCH");
            var root=NbtIo.readCompressed(actual.resolve("level.dat"),NbtAccounter.unlimitedHeap());
            if(root.getCompound("Data").getInt("DataVersion")!=runtime.config.dataVersion())throw new IllegalStateException("FIXTURE_DATA_VERSION_MISMATCH");
            BlockPos anchor=server.overworld().getSharedSpawnPos();
            String requested=System.getProperty("lattice.mp.anchor");
            if(requested!=null&&!requested.isBlank()){String[] parts=requested.split(",");anchor=new BlockPos(Integer.parseInt(parts[0]),Integer.parseInt(parts[1]),Integer.parseInt(parts[2]));}
            if(!server.overworld().getChunkSource().hasChunk(anchor.getX()>>4,anchor.getZ()>>4)){readyTicks=0;return;}
            var field=ServerConnectionListener.class.getDeclaredField("channels");field.setAccessible(true);var channels=(java.util.List<?>)field.get(server.getConnection());
            InetSocketAddress address=null;
            synchronized(channels){for(Object value:channels){var future=(ChannelFuture)value;if(future.isSuccess()&&future.channel().isOpen()&&future.channel().isActive()&&future.channel().localAddress() instanceof InetSocketAddress bound)address=bound;}}
            if(address==null||address.getPort()<1||!address.getAddress().isLoopbackAddress()){readyTicks=0;return;}
            if(++readyTicks<2)return;
            runtime.worldReady(Map.of("port",address.getPort(),"world",actual.toString(),"dimensions",dimensions,"dataVersion",runtime.config.dataVersion(),"dedicated",true,"anchor",anchor.toShortString()),null,null);
        }catch(Throwable failure){runtime.abort(runtime.config.participant(),failure.toString());}
    }
    static boolean validHello(ServerPlayer player,JsonObject data,ParticipantLaunchConfig config){
        if(player==null||server.getPlayerList().getPlayer(player.getUUID())!=player)throw new IllegalStateException("HELLO_PLAYER_NOT_REGISTERED");
        if(!player.getUUID().toString().equals(data.get("uuid").getAsString())||player.connection.getConnection().isMemoryConnection())throw new IllegalStateException("HELLO_PLAYER_UUID_OR_CONNECTION_MISMATCH");
        if(!player.serverLevel().dimension().location().toString().equals(data.get("dimension").getAsString()))throw new IllegalStateException("HELLO_DIMENSION_MISMATCH");
        if(server.getPlayerList().getPlayers().size()>config.entry().clients())throw new IllegalStateException("UNEXPECTED_PLAYER_COUNT");
        try{var pending=player.connection.getClass().getDeclaredField("awaitingPositionFromClient");pending.setAccessible(true);return pending.get(player.connection)==null;}
        catch(ReflectiveOperationException failure){throw new IllegalStateException("TELEPORT_ACK_UNOBSERVABLE",failure);}
    }
}
