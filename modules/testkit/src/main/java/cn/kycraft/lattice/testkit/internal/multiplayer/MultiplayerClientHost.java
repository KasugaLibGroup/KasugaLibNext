package cn.kycraft.lattice.testkit.internal.multiplayer;

import java.net.InetSocketAddress;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;

@EventBusSubscriber(modid="lattice",value=Dist.CLIENT)
public final class MultiplayerClientHost {
    private static int readyTicks;
    @SubscribeEvent public static void tick(ClientTickEvent.Post event){
        var runtime=MultiplayerRuntime.active;if(runtime==null)return;
        var client=Minecraft.getInstance();runtime.installBackend(new ClientPlayerBackend(client,runtime.config.participant()));
        runtime.postTick();if(runtime.closing())return;
        if(runtime.ready()){
            if(client.getConnection()==null||!client.getConnection().getConnection().isConnected())runtime.abort(cn.kycraft.lattice.testkit.ParticipantId.server(0),"CONNECTION_DISCONNECTED");
            return;
        }
        if(client.level==null||client.player==null||client.gameMode==null||client.getConnection()==null||client.screen!=null||client.getOverlay()!=null){readyTicks=0;return;}
        if(client.getSingleplayerServer()!=null){runtime.abort(runtime.config.participant(),"INTEGRATED_SERVER_FORBIDDEN");return;}
        var connection=client.getConnection().getConnection();
        if(connection.isMemoryConnection()||!connection.isConnected()||!(connection.getRemoteAddress() instanceof InetSocketAddress address)||address.getPort()!=runtime.config.port()){runtime.abort(runtime.config.participant(),"REMOTE_CONNECTION_MISMATCH");return;}
        if(client.player.level()!=client.level||client.level.getEntity(client.player.getId())!=client.player||!client.level.getChunkSource().hasChunk(client.player.chunkPosition().x,client.player.chunkPosition().z)){readyTicks=0;return;}
        if(++readyTicks<2)return;
        runtime.worldReady(Map.of("uuid",client.player.getUUID().toString(),"dimension",client.level.dimension().location().toString(),"remote",connection.getRemoteAddress().toString(),"memoryConnection",false,"integratedServer",false),connection,client.player.getUUID().toString());
    }
}
