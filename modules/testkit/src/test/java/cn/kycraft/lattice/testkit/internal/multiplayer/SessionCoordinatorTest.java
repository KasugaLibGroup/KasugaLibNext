package cn.kycraft.lattice.testkit.internal.multiplayer;

import cn.kycraft.lattice.testkit.*;
import org.junit.jupiter.api.Test;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

class SessionCoordinatorTest {
    private final List<ParticipantId> roster=new TestTopology(2).participants();
    private SessionCoordinator started(){
        var session=new SessionCoordinator(roster,List.of("ready"));
        assertNull(session.ready(roster.get(0),null));
        assertNull(session.ready(roster.get(1),"uuid-A"));
        assertEquals("START",session.ready(roster.get(2),"uuid-B").kind());
        return session;
    }
    @Test void fixedQuorumAndTwoPhaseBarrierCannotPassWithOneMemberMissing(){
        var s=started();
        assertThrows(IllegalStateException.class,()->s.done(roster.get(0),1));
        assertNull(s.arrive(roster.get(0),0,"ready",1,10));
        assertNull(s.arrive(roster.get(1),0,"ready",2,10));
        assertEquals(java.util.Set.of(roster.get(2)),s.missingArrivals());
        var release=s.arrive(roster.get(2),0,"ready",3,11);
        assertEquals("RELEASE",release.kind());
        assertNull(s.acknowledge(roster.get(0),0,release.commitId(),12));
        assertNull(s.acknowledge(roster.get(1),0,release.commitId(),12));
        assertThrows(IllegalStateException.class,()->s.done(roster.get(0),12));
        assertEquals("ADVANCE",s.acknowledge(roster.get(2),0,release.commitId(),13).kind());
        assertNull(s.acknowledge(roster.get(2),0,release.commitId(),14));
        assertNull(s.arrive(roster.get(0),0,"ready",4,14));
        assertNull(s.done(roster.get(0),14));
        assertNull(s.done(roster.get(1),15));
        var commit=s.done(roster.get(2),16);
        assertEquals("FINAL_COMMIT",commit.kind());
        assertNotNull(commit.commitId());
        assertNull(s.done(roster.get(2),17));
    }
    @Test void rejectsDuplicatePlayerBindingAndUnexpectedMember(){
        var s=new SessionCoordinator(roster,List.of("ready"));
        s.ready(roster.get(1),"same");
        assertThrows(IllegalStateException.class,()->s.ready(roster.get(2),"same"));
        assertThrows(IllegalStateException.class,()->s.ready(ParticipantId.client(2),"other"));
    }
    @Test void wallDeadlineNamesTheMissingParticipant(){
        var s=started();s.arrive(roster.get(0),0,"ready",1,10);
        var failure=assertThrows(IllegalStateException.class,()->s.checkDeadline(60_000_000_002L));
        assertTrue(failure.getMessage().contains("client:0"));
        assertTrue(failure.getMessage().contains("client:1"));
    }
}
