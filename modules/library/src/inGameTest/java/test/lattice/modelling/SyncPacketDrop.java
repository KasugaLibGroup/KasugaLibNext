package test.lattice.modelling;

import cn.kycraft.lattice.testkit.BlockPos;
import cn.kycraft.lattice.testkit.EntityRef;
import net.minecraft.client.Minecraft;
import net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket;
import net.minecraft.network.protocol.game.ClientboundSectionBlocksUpdatePacket;
import net.minecraft.network.protocol.game.ClientboundSetEntityDataPacket;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelInboundHandlerAdapter;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

/** Acceptance-only packet loss, separate from the public facade implementation. */
final class SyncPacketDrop {
    static boolean isEnabled(String kind){return System.getProperty("lattice.mp.observationNegative","").equals(kind);}
    static void block(BlockPos pos)throws Exception{install(pos,null);}
    static void player(EntityRef player)throws Exception{install(null,player);}
    private static void install(BlockPos block,EntityRef player)throws Exception{
        if(!System.getProperty("lattice.mp.participant","").equals("client:1"))throw new IllegalStateException("NEGATIVE_OBSERVER_ONLY");
        var ready=new CompletableFuture<Void>();var client=Minecraft.getInstance();
        client.execute(()->{
            try {
                final int entityId=player==null?-1:client.level.getPlayerByUUID(player.uuid()).getId();
                var channel=client.getConnection().getConnection().channel();
                channel.eventLoop().execute(()->{
                    try {channel.pipeline().addBefore("packet_handler","testkit_acceptance_drop",new ChannelInboundHandlerAdapter(){
                        @Override public void channelRead(ChannelHandlerContext ctx,Object packet)throws Exception{
                            boolean reject=false;
                            if(block!=null){
                                if(packet instanceof ClientboundBlockUpdatePacket p)reject=p.getPos().getX()==block.x()&&p.getPos().getY()==block.y()&&p.getPos().getZ()==block.z();
                                if(packet instanceof ClientboundSectionBlocksUpdatePacket p){boolean[] hit={false};p.runUpdates((pos,state)->{if(pos.getX()==block.x()&&pos.getY()==block.y()&&pos.getZ()==block.z())hit[0]=true;});reject=hit[0];}
                            }else if(packet instanceof ClientboundSetEntityDataPacket p)reject=p.id()==entityId;
                            if(reject){System.out.println("TESTKIT_NATIVE_PACKET_DROPPED "+packet.getClass().getSimpleName()+" sourceParticipant=client:1 worldKind=client");return;}
                            super.channelRead(ctx,packet);
                        }
                    });ready.complete(null);}catch(Throwable error){ready.completeExceptionally(error);}
                });
            }catch(Throwable error){ready.completeExceptionally(error);}
        });
        ready.get(5,TimeUnit.SECONDS);
    }
}
