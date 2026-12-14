package lib.kasuga.probe;

import com.google.gson.JsonObject;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelInboundHandlerAdapter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicInteger;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.RemotePlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket;
import net.minecraft.network.protocol.game.ClientboundSectionBlocksUpdatePacket;
import net.minecraft.network.protocol.game.ClientboundSetEntityDataPacket;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;

public final class ProbeSyncClient {
    private static final ConcurrentLinkedQueue<ProbeSyncWire> queue=new ConcurrentLinkedQueue<>();
    private static volatile Trial current;
    private static boolean installed,finished,desiredSneak;
    private static volatile boolean filterInstalled;
    private static int index;
    private static final AtomicInteger dropped=new AtomicInteger();
    private static final class Trial {
        final int id;final String chain;final BlockPos target;final UUID uuidA;final boolean negative;
        volatile boolean baseline,reported;boolean aReady;volatile boolean filtering;volatile int entityId=-1;
        int stable;long waitTick,waitNanos,firstTick=-1,firstMillis=-1;
        Map<String,Object> first;
        final List<Map<String,Object>> stableSamples=new ArrayList<>();
        Trial(JsonObject d){id=d.get("trial").getAsInt();chain=d.get("chain").getAsString();target=new BlockPos(d.get("x").getAsInt(),d.get("y").getAsInt(),d.get("z").getAsInt());uuidA=UUID.fromString(d.get("uuidA").getAsString());negative=d.get("negative").getAsBoolean();}
    }
    public static void receive(ProbeSyncWire msg){queue.add(msg);}
    public static void tick(Minecraft mc,Connection connection,int roleIndex){
        index=roleIndex;
        if(index==1 && !installed){
            installed=true;
            connection.channel().eventLoop().execute(()->{
                connection.channel().pipeline().addBefore("packet_handler","mp_probe_sync_filter",new ChannelInboundHandlerAdapter(){
                    @Override public void channelRead(ChannelHandlerContext ctx,Object packet)throws Exception{
                        var t=current;
                        boolean reject=false;
                        if(t!=null && t.negative && t.filtering){
                            if(t.chain.equals("block")){
                                if(packet instanceof ClientboundBlockUpdatePacket p) reject=p.getPos().equals(t.target)&&p.getBlockState().is(Blocks.STONE);
                                if(packet instanceof ClientboundSectionBlocksUpdatePacket p){
                                    boolean[] hit={false};p.runUpdates((pos,state)->{if(pos.equals(t.target)&&state.is(Blocks.STONE))hit[0]=true;});reject=hit[0];
                                }
                            }else if(packet instanceof ClientboundSetEntityDataPacket p){
                                reject=p.id()==t.entityId;
                            }
                        }
                        if(reject){
                            dropped.incrementAndGet();
                            ProbeRuntime.emit("NATIVE_PACKET_DROPPED",Map.of("trial",t.id,"chain",t.chain,"packet",packet.getClass().getSimpleName(),"sourceParticipant","client:1","worldKind","client"));
                            return;
                        }
                        super.channelRead(ctx,packet);
                    }
                });
                filterInstalled=true;
            });
        }
        ProbeSyncWire msg;
        while((msg=queue.poll())!=null){
            if(msg.kind().equals("PREPARE")){
                desiredSneak=false;mc.options.keyShift.setDown(false);current=new Trial(msg.data());dropped.set(0);
            }else if(msg.kind().equals("ACT") && index==0){
                var t=current;
                if(t==null||t.id!=msg.data().get("trial").getAsInt()){ProbeRuntime.fail("wrong_action_trial","client:0");return;}
                if(t.chain.equals("block")){
                    BlockPos q=t.target.below();
                    var result=mc.gameMode.useItemOn(mc.player,InteractionHand.MAIN_HAND,new BlockHitResult(new Vec3(q.getX()+0.5,q.getY()+1.0,q.getZ()+0.5),Direction.UP,q,false));
                    ProbeRuntime.emit("CLIENT_ACTION",Map.of("trial",t.id,"chain",t.chain,"predictedResult",result.toString()));
                }else desiredSneak=true;
            }else if(msg.kind().equals("COMPLETE")){
                desiredSneak=false;mc.options.keyShift.setDown(false);finished=true;
                ProbeRuntime.emit("SYNC_FINISHED",Map.of());
            }
        }
        if(index==0)mc.options.keyShift.setDown(desiredSneak);
        if(finished || current==null || mc.level==null || mc.player==null)return;
        var t=current;
        if(index==0){
            if(!t.aReady && mc.player.position().distanceTo(new Vec3(t.target.getX()+0.5,t.target.getY(),t.target.getZ()+2.5))<0.05
                    && !mc.player.getAbilities().flying && !mc.player.isShiftKeyDown() && mc.player.getPose()==Pose.STANDING
                    && mc.player.getInventory().getItem(0).is(Blocks.STONE.asItem())){
                t.aReady=true;mc.player.getInventory().selected=0;
                PacketDistributor.sendToServer(ProbeSyncWire.of("A_READY",0,Map.of("trial",t.id)));
            }
            return;
        }
        if(!filterInstalled || t.reported)return;
        Map<String,Object> sample=sample(mc,t);
        boolean matches=sample!=null && (t.chain.equals("block")
                ? sample.get("blockId").equals(t.baseline?"minecraft:stone":"minecraft:air")
                : Boolean.valueOf(t.baseline).equals(sample.get("shiftKeyDown")) && sample.get("pose").equals(t.baseline?"CROUCHING":"STANDING"));
        if(matches){
            if(t.baseline && t.first==null){t.first=sample;t.firstTick=ProbeRuntime.ticks;t.firstMillis=System.currentTimeMillis();}
            t.stable++;t.stableSamples.add(sample);
        }else{t.stable=0;t.stableSamples.clear();}
        if(t.stable>=3){
            if(!t.baseline){
                ProbeRuntime.emit("SYNC_BASELINE",Map.of("trial",t.id,"chain",t.chain,"samples",List.copyOf(t.stableSamples),"sourceParticipant","client:1","worldKind","client"));
                if(t.chain.equals("sneak"))t.entityId=(Integer)sample.get("entityId");
                t.waitTick=ProbeRuntime.ticks;t.waitNanos=System.nanoTime();
                t.baseline=true;t.filtering=t.negative;t.stable=0;t.stableSamples.clear();
                PacketDistributor.sendToServer(ProbeSyncWire.of("BASELINE",1,Map.of("trial",t.id)));
            }else report(t,"OBSERVED",sample);
        }
        if(t.baseline && !t.reported && (ProbeRuntime.ticks-t.waitTick>=200 || System.nanoTime()-t.waitNanos>=12_000_000_000L))report(t,"TIMEOUT",sample);
    }
    public static void monitor(){
        var t=current;
        if(!ProbeRuntime.ROLE.equals("client:1") || t==null || !t.baseline || t.reported)return;
        if(System.nanoTime()-t.waitNanos>=12_000_000_000L){
            ProbeRuntime.emit("SYNC_WALL_TIMEOUT",Map.of("trial",t.id,"chain",t.chain,"sourceParticipant","client:1","worldKind","client"));
            ProbeRuntime.fail("sync_condition_wall_timeout","client:1");
        }
    }
    private static Map<String,Object> sample(Minecraft mc,Trial t){
        Map<String,Object> out=new HashMap<>();
        out.put("sourceParticipant","client:1");out.put("worldKind","client");out.put("dimension",mc.level.dimension().location().toString());out.put("sampleTick",ProbeRuntime.ticks);out.put("wallMillis",System.currentTimeMillis());
        if(t.chain.equals("block")){
            if(!mc.level.getChunkSource().hasChunk(t.target.getX()>>4,t.target.getZ()>>4))return null;
            var state=mc.level.getBlockState(t.target);out.put("blockId",BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString());out.put("position",List.of(t.target.getX(),t.target.getY(),t.target.getZ()));
        }else{
            var entity=mc.level.getPlayerByUUID(t.uuidA);
            if(!(entity instanceof RemotePlayer) || entity.isRemoved())return null;
            out.put("uuid",entity.getUUID().toString());out.put("entityId",entity.getId());out.put("shiftKeyDown",entity.isShiftKeyDown());out.put("pose",entity.getPose().name());
        }
        return out;
    }
    private static void report(Trial t,String kind,Map<String,Object> finalSample){
        t.reported=true;
        Map<String,Object> data=new HashMap<>();data.put("trial",t.id);data.put("chain",t.chain);data.put("firstClientTick",t.firstTick);data.put("firstWallMillis",t.firstMillis);data.put("firstSample",t.first);data.put("stableSamples",List.copyOf(t.stableSamples));data.put("finalSample",finalSample);data.put("waitedTicks",ProbeRuntime.ticks-t.waitTick);data.put("wallWaitMs",(System.nanoTime()-t.waitNanos)/1_000_000.0);data.put("droppedNativePackets",dropped.get());data.put("sourceParticipant","client:1");data.put("worldKind","client");
        ProbeRuntime.emit("SYNC_"+kind,data);
        PacketDistributor.sendToServer(ProbeSyncWire.of(kind,1,data));
    }
}
