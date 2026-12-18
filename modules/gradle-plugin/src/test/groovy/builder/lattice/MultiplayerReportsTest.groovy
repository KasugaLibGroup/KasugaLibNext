package builder.lattice

import cn.kycraft.lattice.testkit.report.ReportV2
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.time.Instant
import java.util.concurrent.TimeUnit
import static org.junit.jupiter.api.Assertions.*

class MultiplayerReportsTest {
    @TempDir File directory
    private Map setup() {
        List server='WORLD_TICK,SAVE_LOADING,SERVER_READ,SERVER_FIXTURE_CONTROL,NETWORK_BARRIER'.split(',').toList().sort()
        List client='WORLD_TICK,PLAYER_STATE,CLIENT_RENDERING,CLIENT_INPUT,CLIENT_WORLD_READ,NETWORK_BARRIER'.split(',').toList().sort()
        Map test=[id:'mp',className:'sample.Mp',tags:[],fixtureId:'world',clients:2,barriers:['ready'],participants:[
            [participant:'server:0',role:'server',declaredCapabilities:['NETWORK_BARRIER'],backendCapabilities:server],
            [participant:'client:0',role:'client',declaredCapabilities:['NETWORK_BARRIER'],backendCapabilities:client],
            [participant:'client:1',role:'client',declaredCapabilities:['NETWORK_BARRIER'],backendCapabilities:client]]]
        Map plan=[manifestDigest:'a'.repeat(64),clientMode:'headless_client']
        Map group=[runId:'run',topologyRunId:'group',status:'PASS',failure:null,participants:[:],fixture:[sha256:'b'.repeat(64)],finalCommitId:'final',durationMs:10L,startedAt:'2026-12-14T00:00:00Z',requestedClientCount:2,reportDirectory:new File(directory,'reports').absolutePath]
        test.participants.eachWithIndex{m,i->
            Map identity=MultiplayerReports.identity(test,plan,group,m);identity.reportOrigin='game_host';identity.backend=identity.selectedBackend;identity.rosterDigest='c'.repeat(64)
            identity.participant.playerUuid=m.role=='server'?null:UUID.nameUUIDFromBytes(m.participant.bytes).toString()
            Map p=ReportV2.participant(identity)
            Map step=ReportV2.map('id','ready','action','barrier','status','PASS','movementMode','none','startedAt',group.startedAt,'durationMs',10L,'startTick',3,'endTick',4,'expected',null,'actual',null,'requestedPos',null,'serverReceivedPos',null,'actualPos',null,'failure',null,'tickClock','none','startServerEpoch',0,'endServerEpoch',0,'barrierId','ready')
            p.putAll([startedAt:group.startedAt,status:'PASS',exitCode:0,terminalState:'completed',cleanupStatus:'completed',processTermination:'unknown',process:[pid:100+i,launcherExitCode:null,lastPulseSeq:1,lastTargetTick:4],summary:ReportV2.summary([step]),result:[steps:[step],failure:null],session:[completedEpochs:1,finalCommitId:'final',barriers:[[id:'ready',epoch:0,status:'PASS',commitId:'barrier-commit',commitServerTick:5,localArriveTick:3,localCommitTick:4,durationMs:10L,missingParticipants:[]]]]])
            if(m.role=='server')p.fixture=ReportV2.fixture('world','b'.repeat(64),'worlds/fixture','loaded')
            group.participants[m.participant]=[pid:100+i,processExitCode:0,startedAt:group.startedAt,startedNanos:System.nanoTime()-10_000_000L,exitNanos:System.nanoTime(),ready:[uuid:identity.participant.playerUuid]]
            ReportV2.write(MultiplayerReports.participantFile(group,m.participant).toPath(),p,true)
        }
        String canonical=test.participants.collect{member->Map p=ReportV2.read(MultiplayerReports.participantFile(group,member.participant).toPath());member.participant+'='+(p.participant.playerUuid?:'-')}.join('\n')
        String hash=java.security.MessageDigest.getInstance('SHA-256').digest(canonical.bytes).encodeHex().toString()
        test.participants.each{member->File file=MultiplayerReports.participantFile(group,member.participant);Map p=ReportV2.read(file.toPath());p.rosterDigest=hash;ReportV2.write(file.toPath(),p,true)}
        [test:test,plan:plan,group:group]
    }
    private Map finish(Map fixture){MultiplayerReports.finish(fixture.test,fixture.plan,fixture.group,directory)}
    private void aborted(Map fixture,String victim,boolean rawPeerFailure=false) {
        fixture.group.status='FAIL';fixture.group.failure=[originParticipant:victim,reason:'PROCESS_EXIT: 137']
        fixture.group.participants.each{role,state->state.processExitCode=role==victim?137:2;state.abortRequested=role!=victim}
        if(rawPeerFailure)fixture.test.participants.findAll{it.participant!=victim}.each{member->
            File file=MultiplayerReports.participantFile(fixture.group,member.participant);Map p=ReportV2.read(file.toPath())
            p.status='FAIL';p.exitCode=1;p.terminalState='peer_aborted';p.cleanupStatus='incomplete';p.session.finalCommitId=null
            p.result.failure=MultiplayerReports.failure(fixture.group,member.participant,'peer_aborted','participant_lost')
            ReportV2.write(file.toPath(),p,true)
        }
    }
    private String independent(Map fixture,Map topology,String status,boolean valid=true) {
        Map a=MultiplayerReports.aggregate('run',fixture.group.startedAt?:'2026-12-14T00:00:00Z',10L,[topology],[fixture.group.topologyReportPath],[clients:'2',clientMode:'headless_client'],null)
        File summary=new File(directory,'summary.json');ReportV2.write(summary.toPath(),a,false)
        File verifier=new File(System.getProperty('lattice.testkit.sourceRoot'),'modules/gradle-plugin/src/test/resources/verify-testkit-report.py')
        Process process=new ProcessBuilder('python3',verifier.absolutePath,summary.absolutePath,'--status',status,'--schema','2','--root',directory.absolutePath).redirectErrorStream(true).start()
        assertTrue(process.waitFor(20,TimeUnit.SECONDS));String output=process.inputStream.text;assertEquals(valid?0:1,process.exitValue(),output);output
    }
    @Test void completeHostSetRequiresRealExitAndIndependentValidation() {
        Map f=setup();Map candidate=ReportV2.read(MultiplayerReports.participantFile(f.group,'client:0').toPath())
        assertThrows(IllegalArgumentException){ReportV2.validate(candidate,false)}
        Map top=finish(f);assertEquals('PASS',top.status);assertEquals(0,top.missingCount);assertTrue(independent(f,top,'PASS').contains('"valid": true'))
        candidate.remove('rosterDigest');assertThrows(IllegalArgumentException){ReportV2.validate(candidate,true)}
    }
    @Test void missingKilledMemberDoesNotCountSyntheticReportAsOriginal() {
        Map f=setup();aborted(f,'client:0',true);assertTrue(MultiplayerReports.participantFile(f.group,'client:0').delete())
        Map top=finish(f);assertEquals('FAIL',top.status);assertEquals(1,top.missingCount);assertEquals(3,top.failedCount)
        assertEquals([role:'client',index:0],top.failure.originParticipant);independent(f,top,'FAIL')
    }
    @Test void invalidJsonIsRetainedAndPeersKeepTheirOriginalOrigin() {
        Map f=setup();aborted(f,'client:0');MultiplayerReports.participantFile(f.group,'client:0').text='{bad json'
        Map top=finish(f);assertEquals(1,top.missingCount);assertEquals('report_validation_failed',top.terminalState)
        assertTrue(new File(MultiplayerReports.participantFile(f.group,'client:0').parentFile,'report.invalid.json').exists())
        assertEquals('game_host',top.participantReports[0].reportOrigin);assertEquals('peer_aborted',top.participantReports[0].terminalState);independent(f,top,'FAIL')
    }
    @Test void passFollowedByCrashRetainsPassAndOverridesWithProcessCrashed() {
        Map f=setup();aborted(f,'client:0');Map top=finish(f)
        assertEquals(0,top.missingCount);assertEquals('process_crashed',top.terminalState)
        File file=MultiplayerReports.participantFile(f.group,'client:0')
        assertEquals('PASS',ReportV2.read(new File(file.parentFile,'report.pre-crash.json').toPath()).status)
        assertEquals('process_crashed',ReportV2.read(file.toPath()).terminalState);independent(f,top,'FAIL')
    }
    @Test void versionMismatchIsRetainedInFailureActualAndCannotBecomePass() {
        Map f=setup();aborted(f,'client:0');File file=MultiplayerReports.participantFile(f.group,'client:0')
        Map raw=ReportV2.read(file.toPath());raw.schemaVersion=1;TestkitSupport.writeAtomic(file,raw)
        Map top=finish(f);assertEquals(1,top.missingCount);Map p=ReportV2.read(file.toPath())
        assertEquals(1,p.result.failure.actual.schemaVersion.intValue());assertEquals(2,p.result.failure.expected.schemaVersion.intValue());independent(f,top,'FAIL')
    }
    @Test void wrongDigestAndMissingDeclaredBarrierAreRejected() {
        Map f=setup();Map member=f.test.participants[1];Map p=ReportV2.read(MultiplayerReports.participantFile(f.group,member.participant).toPath())
        p.manifestDigest='d'.repeat(64);assertThrows(IllegalArgumentException){ReportV2.identity(p,MultiplayerReports.identity(f.test,f.plan,f.group,member),['ready'],true)}
        p.manifestDigest=f.plan.manifestDigest;assertThrows(IllegalArgumentException){ReportV2.identity(p,MultiplayerReports.identity(f.test,f.plan,f.group,member),['ready','later'],true)}
    }
    @Test void independentValidatorRejectsMixedVersionAndRecomputedCounterMismatch() {
        Map f=setup();Map top=finish(f);File member=MultiplayerReports.participantFile(f.group,'client:0');Map raw=ReportV2.read(member.toPath())
        raw.schemaVersion=1;TestkitSupport.writeAtomic(member,raw)
        assertTrue(independent(f,top,'PASS',false).contains('aggregate.topologyReports'))
        raw.schemaVersion=2;TestkitSupport.writeAtomic(member,raw)
        File topology=new File(f.group.reportDirectory,'topology-report.json');Map bad=ReportV2.read(topology.toPath());bad.failedCount=1;TestkitSupport.writeAtomic(topology,bad)
        assertTrue(independent(f,top,'PASS',false).contains('topology.failedCount'))
    }
    @Test void knownPlanPreflightFailureSynthesizesEveryUnstartedParticipant() {
        Map f=setup();f.test.participants.each{member->assertTrue(MultiplayerReports.participantFile(f.group,member.participant).delete())}
        f.group.participants.clear();f.group.status='FAIL';f.group.failure=[originParticipant:null,reason:'fixture missing'];f.group.fixture=null;f.group.finalCommitId=null;f.group.startedAt=null
        Map top=finish(f);assertEquals(3,top.missingCount);assertEquals(3,top.notStartedCount);assertEquals(3,top.failedCount);assertEquals('preflight_rejected',top.terminalState)
        assertTrue(independent(f,top,'FAIL').contains('"notRunCount": 1'))
    }
}
