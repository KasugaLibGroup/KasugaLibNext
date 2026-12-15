package test.lattice.modelling;

import cn.kycraft.lattice.testkit.*;
import java.time.Duration;
import static cn.kycraft.lattice.testkit.ParticipantRole.*;
import static cn.kycraft.lattice.testkit.ParticipantCapability.*;

@LatticeMultiplayerTest(id="mp-sneak-sync",fixtureId="vanilla-flat-v1",clients=2,tags={"multiplayer-sync"},
 participants={@Participant(role=SERVER,index=0,requires={WORLD_TICK,SAVE_LOADING,SERVER_FIXTURE_CONTROL,NETWORK_BARRIER}),
 @Participant(role=CLIENT,index=0,requires={WORLD_TICK,PLAYER_STATE,CLIENT_INPUT,CLIENT_WORLD_READ,NETWORK_BARRIER}),
 @Participant(role=CLIENT,index=1,requires={WORLD_TICK,CLIENT_WORLD_READ,NETWORK_BARRIER})},barriers={"setup","baseline","crouched","restored"})
public final class MultiplayerSneakSyncTest extends LatticeMultiplayerTestCase {
    private static final ParticipantId S=ParticipantId.server(0),A=ParticipantId.client(0),B=ParticipantId.client(1);
    private static boolean standing(ClientPlayerSnapshot p){return !p.shiftKeyDown()&&p.pose().equals("STANDING");}
    private static boolean crouched(ClientPlayerSnapshot p){return p.shiftKeyDown()&&p.pose().equals("CROUCHING");}
    @Override protected void execute(ParticipantContext ctx)throws Exception {
        if(ctx.participant().equals(S)){
            ctx.player(A).teleportTo(new Vec3(0.5,-60,2.5));ctx.player(B).teleportTo(new Vec3(2.5,-60,0.5));
        }
        ctx.session().barrier("setup",Duration.ofSeconds(60));
        if(ctx.participant().equals(A)){
            ctx.player().sneak(false);
            ctx.clientWorld().player(A).await(p->standing(p)&&MultiplayerBlockSyncTest.near(p.position(),new Vec3(0.5,-60,2.5)),80,3);
        }else if(ctx.participant().equals(B)){
            var before=ctx.clientWorld().player(A).await(p->standing(p)&&MultiplayerBlockSyncTest.near(p.position(),new Vec3(0.5,-60,2.5)),80,3);
            MultiplayerBlockSyncTest.requireLocal(before.sourceParticipant(),before.worldKind(),B);
            if(SyncPacketDrop.isEnabled("sneak"))SyncPacketDrop.player(before.entityRef());
        }
        ctx.session().barrier("baseline",Duration.ofSeconds(60));
        if(ctx.participant().equals(A)){
            ctx.player().sneak(true);
            ctx.clientWorld().player(A).await(MultiplayerSneakSyncTest::crouched,80,3);
        }else if(ctx.participant().equals(B)){
            var after=ctx.clientWorld().player(A).await(MultiplayerSneakSyncTest::crouched,80,3);
            MultiplayerBlockSyncTest.requireLocal(after.sourceParticipant(),after.worldKind(),B);
        }
        ctx.session().barrier("crouched",Duration.ofSeconds(60));
        if(ctx.participant().equals(A))ctx.player().sneak(false);
        if(!ctx.participant().equals(S))ctx.clientWorld().player(A).await(MultiplayerSneakSyncTest::standing,80,3);
        ctx.session().barrier("restored",Duration.ofSeconds(60));
    }
    @Override protected void cleanup(ParticipantContext ctx){if(ctx.participant().equals(A))ctx.player().sneak(false);}
}
