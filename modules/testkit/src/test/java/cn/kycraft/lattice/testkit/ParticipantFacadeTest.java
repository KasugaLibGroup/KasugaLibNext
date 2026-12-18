package cn.kycraft.lattice.testkit;

import cn.kycraft.lattice.testkit.internal.GameOperations;
import cn.kycraft.lattice.testkit.internal.multiplayer.*;
import org.junit.jupiter.api.Test;
import java.lang.reflect.Proxy;
import java.util.*;
import java.util.function.Predicate;
import static org.junit.jupiter.api.Assertions.*;

class ParticipantFacadeTest {
    private int backendCalls;
    private ParticipantContext context(ParticipantId self,Set<ParticipantCapability> capabilities){
        var observations=new ObservationOperations(){
            public UUID playerUuid(ParticipantId id){backendCalls++;return UUID.nameUUIDFromBytes(id.toString().getBytes());}
            public ClientBlockSnapshot block(BlockPos p){throw new AssertionError("unexpected game read");}
            public ClientPlayerSnapshot player(UUID uuid){throw new AssertionError("unexpected game read");}
            public ClientBlockSnapshot awaitBlock(BlockPos p,Predicate<ClientBlockSnapshot> c,int b,int s){throw new AssertionError("unexpected game wait");}
            public ClientPlayerSnapshot awaitPlayer(UUID u,Predicate<ClientPlayerSnapshot> c,int b,int s){throw new AssertionError("unexpected game wait");}
        };
        var access=new ParticipantAccess(){
            public Set<ParticipantId> participants(){return Set.copyOf(new TestTopology(2).participants());}
            public GameOperations player(ParticipantId id){backendCalls++;return (GameOperations)Proxy.newProxyInstance(GameOperations.class.getClassLoader(),new Class[]{GameOperations.class},(p,m,a)->null);}
            public ObservationOperations observations(){backendCalls++;return observations;}
        };
        return new ParticipantContext("run","group","test",self,self.role()==ParticipantRole.SERVER?ParticipantEnvironment.DEDICATED_SERVER:ParticipantEnvironment.HEADLESS_CLIENT,capabilities,(id,b)->{},Optional.empty(),access);
    }
    @Test void nonexistentParticipantFailsBeforeAnyBackendCall(){
        var ctx=context(ParticipantId.client(0),Set.of(ParticipantCapability.WORLD_TICK,ParticipantCapability.CLIENT_WORLD_READ));
        var failure=assertThrows(IllegalArgumentException.class,()->ctx.player(ParticipantId.client(5)));
        assertTrue(failure.getMessage().contains("UNKNOWN_PARTICIPANT"));assertEquals(0,backendCalls);
        assertThrows(IllegalArgumentException.class,()->ctx.clientWorld().player(ParticipantId.client(5)));
    }
    @Test void serverCannotAcquireClientObservationEvenWithAnInstalledBackend(){
        var ctx=context(ParticipantId.server(0),Set.of(ParticipantCapability.WORLD_TICK,ParticipantCapability.SERVER_FIXTURE_CONTROL));
        var failure=assertThrows(IllegalStateException.class,ctx::clientWorld);
        assertTrue(failure.getMessage().contains("ROLE_API_NOT_AVAILABLE"));assertEquals(0,backendCalls);
        assertThrows(IllegalArgumentException.class,()->context(ParticipantId.server(0),Set.of(ParticipantCapability.CLIENT_WORLD_READ)));
    }
    @Test void missingObservationDeclarationFailsBeforeSampling(){
        var ctx=context(ParticipantId.client(0),Set.of(ParticipantCapability.WORLD_TICK));
        assertTrue(assertThrows(IllegalStateException.class,ctx::clientWorld).getMessage().contains("CAPABILITY_NOT_DECLARED"));assertEquals(0,backendCalls);
    }
    @Test void serverReusesTestPlayerAndClientCanObserveButNotControlAnotherClient(){
        var server=context(ParticipantId.server(0),Set.of(ParticipantCapability.WORLD_TICK,ParticipantCapability.SERVER_FIXTURE_CONTROL));
        assertInstanceOf(TestPlayer.class,server.player(ParticipantId.client(0)));assertThrows(IllegalArgumentException.class,server::player);
        var client=context(ParticipantId.client(0),Set.of(ParticipantCapability.WORLD_TICK,ParticipantCapability.CLIENT_WORLD_READ));
        assertThrows(IllegalStateException.class,()->client.player(ParticipantId.client(1)));
        assertNotNull(client.clientWorld().player(ParticipantId.client(1)).uuid());
        assertThrows(IllegalArgumentException.class,()->client.clientWorld().player(ParticipantId.server(0)));
    }
}
