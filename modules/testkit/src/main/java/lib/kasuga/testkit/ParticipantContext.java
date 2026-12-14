package lib.kasuga.testkit;

import java.util.Optional;
import java.util.Set;

/** Narrow context for one physical participant; legacy TestContext is unchanged. */
public final class ParticipantContext {
    private final String runId,topologyRunId,testId;
    private final ParticipantId participant;
    private final ParticipantEnvironment backend;
    private final Set<ParticipantCapability> declared,supplied;
    private final TestSession session;
    private final Optional<SaveRef> fixture;
    public ParticipantContext(String runId,String topologyRunId,String testId,ParticipantId participant,ParticipantEnvironment backend,
                              Set<ParticipantCapability> declared,TestSession session,Optional<String> fixtureId){
        this.runId=runId;this.topologyRunId=topologyRunId;this.testId=testId;this.participant=participant;this.backend=backend;
        this.declared=Set.copyOf(declared);this.supplied=TestCapabilities.backendCapabilities(participant.role());this.session=session;this.fixture=fixtureId.map(SaveRef::new);
        if((participant.role()==ParticipantRole.SERVER)!=(backend==ParticipantEnvironment.DEDICATED_SERVER)||participant.role()==ParticipantRole.CLIENT&&fixtureId.isPresent())throw new IllegalArgumentException("ROLE_ENVIRONMENT_OR_FIXTURE_MISMATCH");
        TestCapabilities.validate(participant,declared);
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
    public void require(ParticipantCapability... capabilities){for(var c:capabilities)if(!declared.contains(c)||!supplied.contains(c))throw new IllegalStateException("CAPABILITY_NOT_DECLARED_OR_AVAILABLE: "+participant+" "+c);}
}
