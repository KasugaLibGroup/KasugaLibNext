package builder.lattice

import cn.kycraft.lattice.testkit.report.ReportV2

/** Final reports always derive from the fixed launch plan and observed game processes. */
final class MultiplayerReports {
    static Map identity(Map test,Map plan,Map group,Map member) {
        String role=member.participant
        [runId:group.runId,topologyRunId:group.topologyRunId,requestedTestId:test.id,testId:test.id,className:test.className,tags:test.tags,
         manifestDigest:plan.manifestDigest,protocolVersion:'testkit-mp/1',rosterDigest:null,
         topology:[kind:'dedicated',serverCount:1,clientCount:test.clients],expectedParticipants:ReportV2.roster(test.clients as int),
         participant:ReportV2.descriptor(role,null),backend:null,selectedBackend:member.role=='server'?'dedicated_server':plan.clientMode,
         declaredCapabilities:new ArrayList(member.declaredCapabilities).sort(),backendCapabilities:new ArrayList(member.backendCapabilities).sort(),reportOrigin:'launcher_synthetic']
    }
    static File participantFile(Map group,String role){new File(group.reportDirectory as String,'participants/'+role.replace(':','-')+'/report.json')}
    static Map candidate(Map test,Map plan,Map group,Map member) {
        Map value=ReportV2.read(participantFile(group,member.participant).toPath())
        ReportV2.identity(value,identity(test,plan,group,member),test.barriers,true)
        Map state=group.participants[member.participant]
        if((value.process.pid as Number).longValue()!=(state.pid as Number).longValue())throw new IllegalArgumentException('participant.process.pid: does not match actual game JVM')
        if(state.ready?.uuid!=null&&value.participant.playerUuid!=state.ready.uuid)throw new IllegalArgumentException('participant.playerUuid: does not match local ready UUID')
        if(member.role=='server'&&value.status=='PASS'&&!ReportV2.same(value.fixture,ReportV2.fixture(test.fixtureId,group.fixture.sha256,'worlds/fixture','loaded')))throw new IllegalArgumentException('participant.fixture: does not match validated server fixture')
        value
    }
    static void preserve(File source,String name){if(source.isFile()){File target=new File(source.parentFile,name);if(!target.exists())java.nio.file.Files.move(source.toPath(),target.toPath())}}
    static Map failure(Map group,String self,String code,String phase,Object actual=null,Object expected=null) {
        String origin=group.failure?.originParticipant
        List missing=origin==null?[]:[ReportV2.id(origin)]
        ReportV2.failure(phase,code,group.failure?.reason?.toString()?:code,expected,actual,
                group.topologyRunId+':session:'+(origin?:'unknown'),self==null?null:ReportV2.id(self),origin==null?null:ReportV2.id(origin),null,null,missing)
    }
    static Map finish(Map test,Map plan,Map group,File root) {
        List<Map> participants=[]
        test.participants.each { Map member ->
            String role=member.participant;Map state=group.participants[role]?:[:];File file=participantFile(group,role)
            Map report=null
            if(file.isFile())try{report=candidate(test,plan,group,member)}catch(Throwable invalid){
                Object version=null;try{version=ReportV2.read(file.toPath()).schemaVersion}catch(Exception ignored){}
                preserve(file,'report.invalid.json');state.invalidFailure=[message:invalid.toString(),actual:[schemaVersion:version,error:invalid.toString()]]
                if(group.failure==null)group.failure=[originParticipant:role,reason:invalid.toString()]
            }
            if(report==null) {
                report=ReportV2.participant(identity(test,plan,group,member))
                boolean started=state.pid!=null
                report.backend=started?report.selectedBackend:null;report.startedAt=started?state.startedAt:null
                report.process=[pid:state.pid,launcherExitCode:null,lastPulseSeq:state.lastPulseSeq,lastTargetTick:state.lastPulseTick]
                report.processExitCode=state.processExitCode;report.processTermination=state.processExitCode==null?(started?'unknown':'not_started'):(state.processExitCode==0?'normal_exit':'nonzero_exit')
                report.cleanupStatus=started?'incomplete':'not_started'
                String terminal=state.invalidFailure?'report_validation_failed':!started?'preflight_rejected':(group.failure?.originParticipant==role&&state.processExitCode!=null&&state.processExitCode!=0)?'process_crashed':group.failure?.originParticipant!=role?'peer_aborted':'session_failed'
                report.terminalState=terminal
                if(member.role=='server')report.fixture=ReportV2.fixture(test.fixtureId,group.fixture?.sha256,group.fixture==null?null:'worlds/fixture',group.fixture==null?'failed':'prepared')
                report.result.failure=failure(group,role,terminal,state.invalidFailure?'report_validation':!started?'preflight':'participant_lost',state.invalidFailure?.actual,[schemaVersion:2,participant:ReportV2.id(role)])
            } else {
                report.processExitCode=state.processExitCode
                report.processTermination=state.processExitCode==null?'unknown':state.processExitCode==0?'normal_exit':'nonzero_exit'
                report.process.lastPulseSeq=state.lastPulseSeq;report.process.lastTargetTick=state.lastPulseTick
                if(report.status=='PASS'&&(state.processExitCode==null||state.processExitCode!=0)) {
                    if(group.failure==null)group.failure=[originParticipant:role,reason:'PROCESS_EXIT: '+state.processExitCode]
                    boolean peer=state.abortRequested==true&&group.failure?.originParticipant!=role
                    preserve(file,peer?'report.pre-abort.json':'report.pre-crash.json')
                    report.status='FAIL';report.exitCode=1;report.terminalState=peer?'peer_aborted':'process_crashed'
                    report.result.failure=failure(group,role,report.terminalState,peer?'participant_lost':'process_exit',[processExitCode:state.processExitCode],[processExitCode:0])
                }
            }
            report.durationMs=state.startedNanos==null?0L:Math.max(0L,((state.exitNanos?:System.nanoTime())-state.startedNanos)/1_000_000 as long)
            if(state.pid!=null)report.startedAt=state.startedAt
            ReportV2.identity(report,identity(test,plan,group,member),test.barriers,false)
            File rawDirectory=new File(root,'build/testkit-mp/'+group.runId+'/'+group.topologyRunId)
            File console=new File(rawDirectory,role.replace(':','-')+'.log')
            if(console.isFile()){file.parentFile.mkdirs();java.nio.file.Files.copy(console.toPath(),new File(file.parentFile,'console.log').toPath(),java.nio.file.StandardCopyOption.REPLACE_EXISTING);report.summary.consoleLogPath='console.log'}
            File clientLog=new File(rawDirectory,role.replace(':','-')+'/game/logs/latest.log')
            if(member.role=='client'&&clientLog.isFile()){java.nio.file.Files.copy(clientLog.toPath(),new File(file.parentFile,'client.log').toPath(),java.nio.file.StandardCopyOption.REPLACE_EXISTING);report.summary.clientLogPath='client.log'}
            ReportV2.write(file.toPath(),report,false);participants<<report
        }
        int passed=participants.count{it.status=='PASS'},missing=participants.count{it.reportOrigin=='launcher_synthetic'},notStarted=participants.count{it.processTermination=='not_started'}
        boolean pass=group.status=='PASS'&&group.failure==null&&passed==participants.size()&&missing==0&&notStarted==0
        List<Map> refs=participants.withIndex().collect{p,index->[participant:[role:p.participant.role,index:p.participant.index,generation:p.participant.generation],backend:p.backend,schemaVersion:2,reportPath:relative(root,participantFile(group,test.participants[index].participant)),status:p.status,exitCode:p.exitCode,processExitCode:p.processExitCode,terminalState:p.terminalState,reportOrigin:p.reportOrigin]}
        Map common=participants.find{it.reportOrigin=='game_host'&&it.rosterDigest!=null}
        Map rootFailure=participants.find{it.status=='FAIL'&&ReportV2.idText(it.participant)==group.failure?.originParticipant}?:participants.find{it.status=='FAIL'}
        Map topologyFailure=pass?null:(rootFailure?.result?.failure==null?failure(group,null,'session_failed','participant_lost'):new LinkedHashMap(rootFailure.result.failure))
        if(topologyFailure!=null)topologyFailure.participant=null
        Map top=[schemaVersion:2,reportType:'topology',runId:group.runId,topologyRunId:group.topologyRunId,requestedTestId:test.id,testId:test.id,className:test.className,tags:test.tags,
                 requestedTopology:'dedicated',requestedClientCount:group.requestedClientCount,clientMode:plan.clientMode,selectionReason:group.requestedClientCount==null?'declared_topology':'runtime_topology_override',
                 manifestDigest:plan.manifestDigest,protocolVersion:'testkit-mp/1',rosterDigest:common?.rosterDigest,expectedParticipants:ReportV2.roster(test.clients as int),
                 fixture:ReportV2.fixture(test.fixtureId,group.fixture?.sha256,group.fixture==null?null:'worlds/fixture',group.fixture==null?'failed':participants[0].fixture.status),startedAt:group.startedAt,durationMs:group.durationMs as long,
                 status:pass?'PASS':'FAIL',exitCode:pass?0:1,terminalState:pass?'completed':rootFailure?.terminalState?:'session_failed',finalCommitId:group.finalCommitId?:common?.session?.finalCommitId,
                 participantReports:refs,expectedCount:participants.size(),passedCount:passed,failedCount:participants.size()-passed,missingCount:missing,notStartedCount:notStarted,
                 failure:topologyFailure]
        ReportV2.topology(top,participants)
        File file=new File(group.reportDirectory as String,'topology-report.json');ReportV2.write(file.toPath(),top,false)
        group.topologyReportPath=relative(root,file);top
    }
    static Map aggregate(String runId,String startedAt,long duration,List<Map> topologies,List<String> paths,Map request,Map preflightFailure) {
        int passed=topologies.count{it.status=='PASS'},notRun=topologies.count{it.notStartedCount==it.expectedCount}
        boolean pass=!topologies.empty&&passed==topologies.size()&&preflightFailure==null
        Integer requestedClients=null
        try{if(request.clients!=null&&request.clients.toString().toInteger()>0)requestedClients=request.clients.toString().toInteger()}catch(NumberFormatException ignored){}
        String clientMode=request.clientMode in ['headless_client','windowed_client']?request.clientMode:'headless_client'
        Map value=[schemaVersion:2,reportType:'aggregate',runId:runId,startedAt:startedAt,durationMs:duration,status:pass?'PASS':'FAIL',exitCode:pass?0:1,totalCount:topologies.size(),passedCount:passed,failedCount:topologies.size()-passed,notRunCount:notRun,
                   failure:preflightFailure,requestedTopology:'dedicated',requestedClientCount:requestedClients,clientMode:clientMode,
                   topologyReports:topologies.withIndex().collect{t,index->[testId:t.testId,topologyRunId:t.topologyRunId,reportPath:paths[index],status:t.status,exitCode:t.exitCode,terminalState:t.terminalState]}]
        ReportV2.aggregate(value,topologies);value
    }
    static String relative(File root,File path){root.toPath().toAbsolutePath().normalize().relativize(path.toPath().toAbsolutePath().normalize()).toString().replace(File.separatorChar,'/' as char)}
}
