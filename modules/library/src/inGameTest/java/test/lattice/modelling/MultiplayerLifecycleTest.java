package test.lattice.modelling;

import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import cn.kycraft.lattice.testkit.*;
import static cn.kycraft.lattice.testkit.ParticipantRole.*;
import static cn.kycraft.lattice.testkit.ParticipantCapability.*;

@LatticeMultiplayerTest(id="multiplayer-lifecycle",fixtureId="vanilla-flat-v1",tags={"vanilla"},clients=2,
    participants={
        @Participant(role=SERVER,index=0,requires={WORLD_TICK,SAVE_LOADING,NETWORK_BARRIER}),
        @Participant(role=CLIENT,index=0,requires={WORLD_TICK,NETWORK_BARRIER}),
        @Participant(role=CLIENT,index=1,requires={WORLD_TICK,NETWORK_BARRIER})
    },barriers={"ready"})
public final class MultiplayerLifecycleTest extends LatticeMultiplayerTestCase {
    @Override protected void execute(ParticipantContext context)throws Exception{
        context.require(NETWORK_BARRIER);
        if(context.participant().role()==SERVER && context.backendCapabilities().contains(CLIENT_INPUT))throw new AssertionError("server received client capability");
        if(context.participant().role()==CLIENT && context.backendCapabilities().contains(SERVER_READ))throw new AssertionError("client received server capability");
        context.session().barrier("ready",Duration.ofSeconds(60));
        if(Boolean.getBoolean("lattice.mp.acceptanceHold"))new CompletableFuture<Void>().get(60,TimeUnit.SECONDS);
    }
}
