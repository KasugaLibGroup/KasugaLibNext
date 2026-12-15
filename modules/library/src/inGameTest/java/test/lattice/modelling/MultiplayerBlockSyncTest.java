package test.lattice.modelling;

import cn.kycraft.lattice.testkit.*;
import java.time.Duration;
import static cn.kycraft.lattice.testkit.ParticipantRole.*;
import static cn.kycraft.lattice.testkit.ParticipantCapability.*;

@LatticeMultiplayerTest(id="mp-block-sync",fixtureId="vanilla-flat-v1",clients=2,tags={"multiplayer-sync"},
 participants={@Participant(role=SERVER,index=0,requires={WORLD_TICK,SAVE_LOADING,SERVER_FIXTURE_CONTROL,NETWORK_BARRIER}),
 @Participant(role=CLIENT,index=0,requires={WORLD_TICK,PLAYER_STATE,CLIENT_INPUT,CLIENT_WORLD_READ,NETWORK_BARRIER}),
 @Participant(role=CLIENT,index=1,requires={WORLD_TICK,CLIENT_WORLD_READ,NETWORK_BARRIER})},barriers={"setup","baseline","observed"})
public final class MultiplayerBlockSyncTest extends LatticeMultiplayerTestCase {
    private static final ParticipantId S=ParticipantId.server(0),A=ParticipantId.client(0),B=ParticipantId.client(1);
    private static final BlockPos Q=new BlockPos(0,-61,0),P=new BlockPos(0,-60,0);
    @Override protected void execute(ParticipantContext ctx)throws Exception {
        if(ctx.participant().equals(S)){
            ctx.player(A).teleportTo(new Vec3(0.5,-60,2.5));ctx.player(B).teleportTo(new Vec3(2.5,-60,0.5));
            int slot=ctx.player(A).getItem(ItemId.of("minecraft:stone"),1);ctx.player(A).selectSlot(slot);
        }
        ctx.session().barrier("setup",Duration.ofSeconds(60));
        if(!ctx.participant().equals(S)){
            var world=ctx.clientWorld();
            world.awaitBlock(Q,b->b.blockId().equals("minecraft:grass_block"),80,3);
            var before=world.awaitBlock(P,b->b.blockId().equals("minecraft:air"),80,3);
            requireLocal(before.sourceParticipant(),before.worldKind(),ctx.participant());
            if(ctx.participant().equals(A)){
                world.player(A).await(p->near(p.position(),new Vec3(0.5,-60,2.5))&&p.mainHandItemId().equals("minecraft:stone")&&p.mainHandCount()>0,80,3);
            } else if(SyncPacketDrop.isEnabled("block"))SyncPacketDrop.block(P);
        }
        ctx.session().barrier("baseline",Duration.ofSeconds(60));
        if(ctx.participant().equals(A)){
            ctx.player().useItemOn(Q);
            ctx.clientWorld().awaitBlock(P,b->b.blockId().equals("minecraft:stone"),80,3);
        }else if(ctx.participant().equals(B)){
            var after=ctx.clientWorld().awaitBlock(P,b->b.blockId().equals("minecraft:stone"),80,3);
            requireLocal(after.sourceParticipant(),after.worldKind(),B);
        }
        ctx.session().barrier("observed",Duration.ofSeconds(60));
    }
    static boolean near(Vec3 actual,Vec3 expected){return Math.abs(actual.x()-expected.x())<0.05&&Math.abs(actual.y()-expected.y())<0.05&&Math.abs(actual.z()-expected.z())<0.05;}
    static void requireLocal(ParticipantId actual,String kind,ParticipantId expected){if(!actual.equals(expected)||!kind.equals("client"))throw new AssertionError("CLIENT_LOCAL_OBSERVATION_REQUIRED");}
}
