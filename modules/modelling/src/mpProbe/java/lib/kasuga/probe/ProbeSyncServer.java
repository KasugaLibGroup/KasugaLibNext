package lib.kasuga.probe;

import com.google.gson.JsonObject;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentLinkedQueue;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.game.ClientboundSetCarriedItemPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.handling.IPayloadContext;

@EventBusSubscriber(modid="kasuga_lib")
public final class ProbeSyncServer {
    private static final ConcurrentLinkedQueue<ProbeSyncWire> queue=new ConcurrentLinkedQueue<>();
    private static MinecraftServer server;
    private static Map<Integer,ServerPlayer> players;
    private static final List<String> chains=new ArrayList<>();
    private static int trial=-1;
    private static String phase="INIT",chain;
    private static boolean aReady,bReady,actionSeen;
    private static BlockPos target,support;
    private static long phaseNanos;
    private static final String VARIANT=System.getProperty("kasuga.mpProbe.syncVariant","");
    @SubscribeEvent public static void clock(ServerTickEvent.Pre e){
        if(!ProbeSyncWire.enabled() || !ProbeRuntime.ROLE.equals("server:0")) return;
        ProbeRuntime.emit("SERVER_TICK",Map.of("serverTick",e.getServer().getTickCount(),"wallMillis",System.currentTimeMillis()));
    }
    public static void receive(ProbeSyncWire msg,IPayloadContext context){
        if(!(context.player() instanceof ServerPlayer player) || players==null || players.get(msg.index())!=player){
            ProbeRuntime.fail("sync_sender_mismatch","unknown");return;
        }
        queue.add(msg);
    }
    public static void tick(MinecraftServer current,Map<Integer,ServerPlayer> roster){
        server=current;players=roster;
        if(phase.equals("INIT")){
            if(VARIANT.equals("positive")){for(int i=0;i<5;i++)chains.add("block");for(int i=0;i<5;i++)chains.add("sneak");}
            else chains.add(VARIANT.equals("block-negative")?"block":"sneak");
            next();
        }
        ProbeSyncWire msg;
        while((msg=queue.poll())!=null){
            JsonObject data=msg.data();
            if(!data.has("trial") || data.get("trial").getAsInt()!=trial)continue;
            if(msg.kind().equals("A_READY"))aReady=true;
            if(msg.kind().equals("BASELINE") && msg.index()==1)bReady=true;
            if(msg.kind().equals("OBSERVED") || msg.kind().equals("TIMEOUT")){
                if(msg.index()!=1 || !actionSeen){ProbeRuntime.fail("observer_before_authoritative_action","client:1");return;}
                Map<String,Object> detail=new HashMap<>();
                detail.put("trial",trial);detail.put("chain",chain);detail.put("observation",data);
                detail.put("status",msg.kind().equals("OBSERVED")?"PASS":"FAIL");
                ProbeRuntime.emit("SYNC_RESULT",detail);
                if(msg.kind().equals("TIMEOUT")){
                    if(VARIANT.equals("positive")){ProbeRuntime.fail("client_observation_timeout","client:1");return;}
                    finish();
                }else if(!VARIANT.equals("positive")){
                    ProbeRuntime.fail("negative_control_false_green","client:1");return;
                }else next();
            }
        }
        if(phase.equals("SETUP") && aReady && bReady){
            phase="ACTION";phaseNanos=System.nanoTime();
            send(0,"ACT",Map.of("trial",trial,"chain",chain));
        }
        if(phase.equals("ACTION") && System.nanoTime()-phaseNanos>15_000_000_000L)
            ProbeRuntime.fail("server_action_or_observation_timeout",actionSeen?"client:1":"client:0");
        if(phase.equals("SETUP") && System.nanoTime()-phaseNanos>15_000_000_000L)
            ProbeRuntime.fail("local_baseline_not_ready","client:1");
    }
    private static void next(){
        trial++;
        if(trial>=chains.size()){finish();return;}
        chain=chains.get(trial);aReady=false;bReady=false;actionSeen=false;phase="SETUP";phaseNanos=System.nanoTime();
        target=new BlockPos(trial*2,-60,0);support=target.below();
        var level=server.overworld();
        level.setBlock(support,Blocks.STONE.defaultBlockState(),3);
        level.setBlock(target,Blocks.AIR.defaultBlockState(),3);
        for(int i=0;i<2;i++){
            var p=players.get(i);p.setGameMode(GameType.SURVIVAL);p.getAbilities().flying=false;p.onUpdateAbilities();
            p.teleportTo(target.getX()+0.5+(i==1?2:0),target.getY(),target.getZ()+0.5+(i==0?2:0));
        }
        var actor=players.get(0);
        actor.getInventory().setItem(0,new ItemStack(Blocks.STONE,32));actor.getInventory().selected=0;
        actor.containerMenu.broadcastChanges();actor.connection.send(new ClientboundSetCarriedItemPacket(0));
        Map<String,Object> detail=Map.of("trial",trial,"chain",chain,"x",target.getX(),"y",target.getY(),"z",target.getZ(),
                "uuidA",actor.getUUID().toString(),"negative",!VARIANT.equals("positive"));
        send(0,"PREPARE",detail);send(1,"PREPARE",detail);
        ProbeRuntime.emit("SYNC_PREPARE",detail);
    }
    @SubscribeEvent public static void placed(BlockEvent.EntityPlaceEvent e){
        if(server==null || !phase.equals("ACTION") || !chain.equals("block") || actionSeen) return;
        if(e.getEntity()==players.get(0) && e.getPos().equals(target) && !e.isCanceled()){
            if(!server.overworld().getBlockState(target).is(Blocks.STONE)){ProbeRuntime.fail("server_block_not_stone","server:0");return;}
            action("entity_place_event");
        }
    }
    @SubscribeEvent public static void posed(PlayerTickEvent.Post e){
        if(server==null || !phase.equals("ACTION") || !chain.equals("sneak") || actionSeen) return;
        if(e.getEntity()==players.get(0) && players.get(0).isShiftKeyDown() && players.get(0).getPose()==Pose.CROUCHING)
            action("player_tick_post_pose");
    }
    private static void action(String mechanism){
        actionSeen=true;
        ProbeRuntime.emit("SYNC_ACTION",Map.of("trial",trial,"chain",chain,"serverTick",server.getTickCount(),
                "wallMillis",System.currentTimeMillis(),"mechanism",mechanism,"sourceParticipant","server:0","worldKind","server"));
    }
    private static void finish(){
        phase="FINISHED";
        send(0,"COMPLETE",Map.of());send(1,"COMPLETE",Map.of());
        ProbeRuntime.emit("SYNC_FINISHED",Map.of("variant",VARIANT,"trialCount",chains.size()));
    }
    private static void send(int index,String kind,Map<String,?> data){PacketDistributor.sendToPlayer(players.get(index),ProbeSyncWire.of(kind,index,data));}
}
