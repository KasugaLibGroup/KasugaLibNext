package cn.kycraft.lattice.testkit;

import java.util.Optional;
import java.util.Set;
import cn.kycraft.lattice.testkit.internal.multiplayer.ParticipantAccess;

/** Narrow context for one physical participant; legacy TestContext is unchanged. */
public final class ParticipantContext {
    private final String runId,topologyRunId,testId;
    private final ParticipantId participant;
    private final ParticipantEnvironment backend;
    private final Set<ParticipantCapability> declared,supplied;
    private final TestSession session;
    private final Optional<SaveRef> fixture;
    private final ParticipantAccess access;
    public ParticipantContext(String runId,String topologyRunId,String testId,ParticipantId participant,ParticipantEnvironment backend,
                              Set<ParticipantCapability> declared,TestSession session,Optional<String> fixtureId){
        this(runId,topologyRunId,testId,participant,backend,declared,session,fixtureId,null);
    }
    public ParticipantContext(String runId,String topologyRunId,String testId,ParticipantId participant,ParticipantEnvironment backend,
                              Set<ParticipantCapability> declared,TestSession session,Optional<String> fixtureId,ParticipantAccess access){
        this.runId=runId;this.topologyRunId=topologyRunId;this.testId=testId;this.participant=participant;this.backend=backend;
        this.declared=Set.copyOf(declared);this.supplied=TestCapabilities.backendCapabilities(participant.role());this.session=session;this.fixture=fixtureId.map(SaveRef::new);
        if((participant.role()==ParticipantRole.SERVER)!=(backend==ParticipantEnvironment.DEDICATED_SERVER)||participant.role()==ParticipantRole.CLIENT&&fixtureId.isPresent())throw new IllegalArgumentException("ROLE_ENVIRONMENT_OR_FIXTURE_MISMATCH");
        TestCapabilities.validate(participant,declared);
        this.access=access;
    }
    public String runId(){return runId;}
    public String topologyRunId(){return topologyRunId;}
    public String testId(){return testId;}
    public ParticipantId participant(){return participant;}
    public ParticipantEnvironment backend(){return backend;}
    public Set<ParticipantCapability> declaredCapabilities(){return declared;}
    public Set<ParticipantCapability> backendCapabilities(){return supplied;}
    public TestSession session(){return session;}
    public Optional<SaveRef> fixtureRef(){return fixture;}
    public ParticipantId requireParticipant(ParticipantId target){
        java.util.Objects.requireNonNull(target);
        Set<ParticipantId> members=access==null?Set.of(participant):access.participants();
        if(!members.contains(target))throw new IllegalArgumentException("UNKNOWN_PARTICIPANT: "+target);
        return target;
    }
    void requirePlayerParticipant(ParticipantId target){requireParticipant(target);if(target.role()!=ParticipantRole.CLIENT)throw new IllegalArgumentException("PARTICIPANT_HAS_NO_PLAYER: "+target);}
    void requireClientObservation(){
        if(participant.role()!=ParticipantRole.CLIENT)throw new IllegalStateException("ROLE_API_NOT_AVAILABLE: client observation on "+participant);
        require(ParticipantCapability.CLIENT_WORLD_READ,ParticipantCapability.WORLD_TICK);
    }
    public TestPlayer player(){return player(participant);}
    public TestPlayer player(ParticipantId target){
        requirePlayerParticipant(target);
        if(participant.role()==ParticipantRole.CLIENT&&!participant.equals(target))throw new IllegalStateException("ROLE_API_NOT_AVAILABLE: remote player control from "+participant);
        if(access==null)throw new IllegalStateException("FACADE_NOT_BOUND");
        return new TestPlayer(this,access.player(target));
    }
    public TestClientWorld clientWorld(){requireClientObservation();if(access==null)throw new IllegalStateException("FACADE_NOT_BOUND");return new TestClientWorld(this,access.observations());}
    public void require(ParticipantCapability... capabilities){for(var c:capabilities)if(!declared.contains(c)||!supplied.contains(c))throw new IllegalStateException("CAPABILITY_NOT_DECLARED_OR_AVAILABLE: "+participant+" "+c);}
}
