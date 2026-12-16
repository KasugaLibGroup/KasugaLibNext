package builder.lattice

import groovy.json.JsonSlurper
import cn.kycraft.lattice.testkit.report.ReportV2
import org.gradle.api.GradleException
import org.gradle.api.Project
import org.gradle.api.tasks.SourceSetContainer
import org.gradle.process.ExecOperations
import java.util.concurrent.*

/** Serial topology executions, concurrent physical participants, independent stage3a evidence. */
final class MultiplayerExecution {
    private final Project project
    private final ExecOperations exec
    private final Map additional
    MultiplayerExecution(Project project, ExecOperations exec, Map additional) { this.project=project;this.exec=exec;this.additional=additional }
    void run() {
        String runId=UUID.randomUUID().toString()
        File root=project.rootProject.projectDir
        File evidence=new File(root,'build/testkit-mp/'+runId+'/run.json')
        long begin=System.nanoTime()
        String startedAt=TestkitSupport.timestamp()
        File summary=new File(root,'build/reports/lattice-test/'+runId+'/summary.json')
        List<Map> topologies=[];List<String> topologyPaths=[]
        Map plan=null
        Map run=[format:'testkit-mp-stage3b-run-1',runId:runId,status:'FAIL',exitCode:1,groups:[],failure:null]
        try {
            if(project.findProperty('topology')!='dedicated')throw new IllegalArgumentException('UNKNOWN_TOPOLOGY')
            invoke([GradleTestTask.wrapper(root),GradleTestTask.compileTaskPath(project.path),'--no-configuration-cache','--no-daemon','--console=plain'],new File(evidence.parentFile,'compile.log'),1200)
            def source=project.extensions.getByType(SourceSetContainer).getByName('inGameTest')
            Collection<File> directories=source.output.classesDirs.files
            List<File> manifests=directories.collect{new File(it,'META-INF/lattice/test-manifest-v2.json')}.findAll{it.isFile()}
            List<File> policies=directories.collect{new File(it,'META-INF/lattice/topology-capabilities-v1.json')}.findAll{it.isFile()}
            if(manifests.size()!=1||policies.size()!=1)throw new IllegalArgumentException('MANIFEST_OR_ROLE_POLICY_MISSING')
            Map request=[:];['testId','testClass','testTag','clients','clientMode','backend','manifestDigest'].each{key->request[key]=project.findProperty(key)?.toString()}
            plan=MultiplayerPlan.create(manifests.first(),policies.first(),directories,request)
            // Validate the whole selected batch before any game process starts.
            plan.tests.each { test -> TestkitSupport.readFixture(new File(project.projectDir,'src/inGameTest/fixtures/'+test.fixtureId),test.fixtureId as String,project.findProperty('minecraft_version').toString(),test) }
            List<String> extra=GradleTestTask.additionalProjectPropertyArguments(additional)
            plan.tests.each { Map test ->
                File groupDirectory=new File(evidence.parentFile,UUID.randomUUID().toString())
                Map execution=group(test,plan,groupDirectory,runId,extra)
                run.groups << execution
                topologies << execution.topologyReport;topologyPaths << execution.topologyReportPath
            }
            run.status=run.groups.every{it.status=='PASS'}?'PASS':'FAIL';run.exitCode=run.status=='PASS'?0:1
        } catch(Throwable failure) {
            run.failure=[phase:'preflight_or_launch',reason:failure.toString()]
            if(plan!=null&&run.groups.empty)plan.tests.each { test ->
                String topologyRunId=UUID.randomUUID().toString()
                Map group=[runId:runId,topologyRunId:topologyRunId,status:'FAIL',failure:[originParticipant:null,reason:failure.toString()],participants:[:],fixture:null,finalCommitId:null,durationMs:0L,startedAt:null,requestedClientCount:project.findProperty('clients')==null?null:project.findProperty('clients').toString().toInteger(),
                           reportDirectory:new File(root,'build/reports/lattice-test/'+runId+'/'+TestkitSupport.slug(test.id as String)+'/'+topologyRunId).absolutePath]
                Map top=MultiplayerReports.finish(test,plan,group,root)
                run.groups<<group;topologies<<top;topologyPaths<<group.topologyReportPath
            }
        } finally {
            run.durationMs=(System.nanoTime()-begin)/1_000_000
            Map failure=run.failure==null?null:ReportV2.failure('preflight','preflight_rejected',run.failure.reason.toString(),null,null,runId+':preflight',null,null,null,null,[])
            Map request=[clients:project.findProperty('clients'),clientMode:project.findProperty('clientMode')]
            Map aggregate=MultiplayerReports.aggregate(runId,startedAt,run.durationMs as long,topologies,topologyPaths,request,failure)
            ReportV2.write(summary.toPath(),aggregate,false)
            run.summaryPath=summary.absolutePath;run.status=aggregate.status;run.exitCode=aggregate.exitCode
            TestkitSupport.writeAtomic(evidence,run)
            project.logger.lifecycle('TESTKIT_MP_RUN '+evidence.absolutePath+' status='+run.status)
        }
        if(run.exitCode!=0)throw new GradleException('Multiplayer tests failed; evidence: '+evidence.absolutePath)
    }
    private Map group(Map test,Map plan,File directory,String runId,List<String> extra) {
        directory.mkdirs();long began=System.nanoTime()
        Map result=[format:'testkit-mp-stage3b-group-1',runId:runId,topologyRunId:directory.name,testId:test.id,
                    manifestDigest:plan.manifestDigest,expectedParticipants:test.participants.collect{it.participant},
                    status:'FAIL',failure:null,participants:[:],events:[],shutdownOrder:[],finalCommitId:null]
        result.reportDirectory=new File(project.rootProject.projectDir,'build/reports/lattice-test/'+runId+'/'+TestkitSupport.slug(test.id as String)+'/'+directory.name).absolutePath
        result.startedAt=TestkitSupport.timestamp()
        result.requestedClientCount=project.findProperty('clients')==null?null:project.findProperty('clients').toString().toInteger()
        Map<String,Process> processes=[:]
        List<Thread> readers=[]
        BlockingQueue<Map> inbox=new LinkedBlockingQueue<>()
        long killedAt=0,abortAt=0
        boolean abortSent=false,closing=false,shutdownSent=false,serverStopSent=false
        Set<String> ready=[] as Set, candidates=[] as Set, closingAck=[] as Set, advanced=[] as Set
        Set<String> started=[] as Set
        Set<String> done=[] as Set
        Map<String,Long> lastPulse=[:]
        String injection=project.findProperty('mpFailureTarget')?.toString()
        String reportScenario=project.findProperty('mpReportScenario')?.toString()
        boolean reportInjected=false
        long helloDeadline=0,lifecycleDeadline=0,reportDeadline=0
        try {
            if(injection!=null && !(injection in ['server:0','client:0']))throw new IllegalArgumentException('INVALID_FAILURE_INJECTION')
            Map fixture=TestkitSupport.readFixture(new File(project.projectDir,'src/inGameTest/fixtures/'+test.fixtureId),test.fixtureId as String,
                    project.findProperty('minecraft_version').toString(),test)
            File serverGame=new File(directory,'server-0/game');serverGame.mkdirs()
            File stagedGame=new File(directory,'fixture-preparation')
            File staged=TestkitSupport.unpackFixture(fixture,stagedGame,runId,test.id as String,'DEDICATED_SERVER')
            File world=new File(serverGame,'worlds/fixture');world.parentFile.mkdirs();java.nio.file.Files.move(staged.toPath(),world.toPath())
            if(System.nanoTime()-began>=120_000_000_000L)throw new IllegalStateException('FIXTURE_PREPARATION_TIMEOUT')
            result.fixture=[id:fixture.id,sha256:fixture.sha256,world:world.absolutePath]
            new File(serverGame,'server.properties').text='server-ip=127.0.0.1\nserver-port=0\nonline-mode=false\nenforce-secure-profile=false\nlevel-name=fixture\nenable-query=false\nenable-rcon=false\nview-distance=4\nsimulation-distance=4\nspawn-protection=0\n'
            new File(serverGame,'eula.txt').text='eula=true\n'
            test.participants.each { member ->
                File game=new File(directory,member.participant.replace(':','-')+'/game')
                File config=new File(game,'config/fml.toml');config.parentFile.mkdirs();config.text='earlyWindowControl = false\n'
                if(member.role=='client')new File(game,'options.txt').text='onboardAccessibility:false\nrenderDistance:4\nsimulationDistance:4\nmaxFps:60\npauseOnLostFocus:false\n'
            }
            Map properties=['launchDirectory':directory.absolutePath,'clients':test.clients.toString(),'clientMode':plan.clientMode,
                            'runId':runId,'topologyRunId':directory.name,'testId':test.id,'manifestDigest':plan.manifestDigest,
                            'sessionToken':UUID.randomUUID().toString(),
                            'reportDirectory':result.reportDirectory,'fixtureSha256':fixture.sha256,
                            'dataVersion':fixture.dataVersion.toString(),'dimensions':fixture.dimensions.join(','),
                            'serverCapabilities':test.participants.find{it.role=='server'}.backendCapabilities.join(','),
                            'clientCapabilities':test.participants.find{it.role=='client'}.backendCapabilities.join(','),
                            'acceptanceHold':(injection!=null).toString()]
            if(project.findProperty('mpAnchor')!=null)properties.anchor=project.findProperty('mpAnchor').toString()
            if(project.findProperty('mpObservationNegative')!=null)properties.observationNegative=project.findProperty('mpObservationNegative').toString()
            List<String> command=[GradleTestTask.wrapper(project.rootProject.projectDir),GradleTestTask.taskPath(project.path,'exportTestkitMultiplayerLaunch'),
                                  '--no-configuration-cache','--no-daemon','--console=plain']
            properties.each{k,v->command.add('-Plattice.mp.'+k+'='+v)};command.addAll(extra)
            invoke(command,new File(directory,'prepare.log'),240)
            Map launches=TestkitSupport.parseObject(new File(directory,'launches.json'),'launches')
            def launch={String role ->
                Map spec=launches[role];ProcessBuilder builder=new ProcessBuilder(spec.command as List<String>);builder.directory(new File(spec.cwd as String));builder.redirectErrorStream(true);builder.environment().putAll(spec.environment as Map<String,String>)
                Process process=builder.start();processes[role]=process
                result.participants[role]=[pid:process.pid(),command:spec.command,startedNanos:System.nanoTime(),startedAt:TestkitSupport.timestamp(),readyMs:null,
                                           processExitCode:null,candidate:null,lastPulseTick:null]
                process.onExit().thenAccept{p->inbox.add([event:'PROCESS_EXIT',participant:role,processExitCode:p.exitValue(),receivedNanos:System.nanoTime()])}
                Thread reader=new Thread({
                    new File(directory,role.replace(':','-')+'.log').withWriter('UTF-8'){writer->
                        process.inputStream.withReader('UTF-8'){input->input.eachLine{line->writer.write(line+'\n');writer.flush();int marker=line.indexOf('TESTKIT_MP ');if(marker>=0){try{Map item=new JsonSlurper().parseText(line.substring(marker+11)) as Map;item.receivedNanos=System.nanoTime();inbox.add(item)}catch(Exception ignored){}}}}
                    }
                } as Runnable,'testkit-mp-log-'+role);reader.daemon=true;reader.start();readers<<reader
            }
            def control={String role,String action ->if(processes[role]?.alive){
                try{String text=(role=='server:0'?'testkit_mp ':'')+action+'\n';processes[role].outputStream.write(text.getBytes('UTF-8'));processes[role].outputStream.flush();if(action.startsWith('ABORT '))result.participants[role].abortRequested=true}
                catch(IOException error){if(result.failure==null)result.failure=[originParticipant:role,reason:'PROCESS_CONTROL_UNAVAILABLE: '+error]}
            }}
            launch('server:0')
            long launchDeadline=System.nanoTime()+360_000_000_000L
            long closeDeadline=0
            while(true) {
                Map event
                while((event=inbox.poll())!=null) {
                    String role=event.participant
                    if(!result.expectedParticipants.contains(role))continue
                    if(event.event!='PROCESS_EXIT'&&(event.runId!=runId||event.topologyRunId!=directory.name||event.testId!=test.id))continue
                    if(event.event!='PULSE')result.events<<event
                    if(event.event=='PULSE'){lastPulse[role]=event.receivedNanos;result.participants[role].lastPulseTick=event.tick;result.participants[role].lastPulseSeq=event.pulseSeq}
                    else if(event.event=='READY') {
                        if(ready.contains(role))throw new IllegalStateException('DUPLICATE_READY: '+role)
                        ready.add(role);lastPulse[role]=event.receivedNanos
                        result.participants[role].readyMs=(event.receivedNanos-result.participants[role].startedNanos)/1_000_000
                        result.participants[role].ready=event
                        if(role=='server:0') {
                            result.port=event.port
                            test.participants.findAll{it.role=='client'}.each{member->
                                String id=member.participant
                                [launches[id].vmArgsFile,launches[id].programArgsFile].each{path->File file=new File(path as String);file.text=file.text.replace('TESTKIT_MP_PORT',event.port.toString())}
                                launch(id)
                            }
                            launchDeadline=System.nanoTime()+360_000_000_000L
                        }
                        if(ready.size()==test.participants.size())helloDeadline=event.receivedNanos+30_000_000_000L
                    } else if(event.event=='SESSION_START') {
                        started.add(role)
                        if(lifecycleDeadline==0)lifecycleDeadline=event.receivedNanos+600_000_000_000L
                    } else if(event.event=='BARRIER_ADVANCED')advanced.add(role)
                    else if(event.event=='DONE'){done.add(role);if(done.size()==test.participants.size()&&reportDeadline==0)reportDeadline=event.receivedNanos+30_000_000_000L}
                    else if(event.event=='FAIL' && result.failure==null)result.failure=[originParticipant:event.originParticipant,reason:event.reason]
                    else if(event.event=='CANDIDATE_WRITTEN') {
                        File file=MultiplayerReports.participantFile(result,role)
                        Map member=test.participants.find{it.participant==role}
                        if(!reportInjected&&role=='client:0'&&reportScenario=='invalid_json'){reportInjected=true;file.text='{this is deliberately invalid JSON\n'}
                        try {
                            Map candidate=MultiplayerReports.candidate(test,plan,result,member)
                            result.participants[role].candidate=candidate;candidates.add(role)
                            if(candidate.status!='PASS'&&result.failure==null)result.failure=[originParticipant:candidate.result.failure?.originParticipant==null?role:ReportV2.idText(candidate.result.failure.originParticipant),reason:candidate.result.failure?.message?:'HOST_FAILED']
                        }catch(Throwable invalid){
                            Object observedVersion=null;try{observedVersion=ReportV2.read(file.toPath()).schemaVersion}catch(Exception ignored){}
                            MultiplayerReports.preserve(file,'report.invalid.json')
                            result.participants[role].invalidFailure=[message:invalid.toString(),actual:[schemaVersion:observedVersion,error:invalid.toString()]]
                            if(result.failure==null)result.failure=[originParticipant:role,reason:invalid.toString()]
                        }
                    } else if(event.event=='CLOSING')closingAck.add(role)
                    else if(event.event=='PROCESS_EXIT') {
                        result.participants[role].processExitCode=event.processExitCode
                        result.participants[role].exitNanos=event.receivedNanos
                        result.shutdownOrder<<role
                        if((!closing||event.processExitCode!=0)&&result.failure==null)result.failure=[originParticipant:role,reason:'PROCESS_EXIT: '+event.processExitCode]
                    }
                }
                long now=System.nanoTime()
                if(injection!=null&&killedAt==0&&advanced.size()==test.participants.size()) {
                    killedAt=now;result.injectedFailure=[participant:injection,signal:'SIGKILL'];processes[injection].destroyForcibly()
                }
                if(result.failure==null&&!closing&&ready.size()<test.participants.size()&&now>=launchDeadline)result.failure=[originParticipant:'server:0',reason:'WORLD_READY_TIMEOUT']
                if(result.failure==null&&!closing&&helloDeadline!=0&&started.size()<test.participants.size()&&now>=helloDeadline)result.failure=[originParticipant:'server:0',reason:'HELLO_ROSTER_TIMEOUT']
                if(result.failure==null&&!closing&&lifecycleDeadline!=0&&now>=lifecycleDeadline)result.failure=[originParticipant:'server:0',reason:'TEST_LIFECYCLE_TIMEOUT']
                if(result.failure==null&&!closing&&reportDeadline!=0&&now>=reportDeadline)result.failure=[originParticipant:'server:0',reason:'REPORT_FINALIZATION_TIMEOUT']
                if(result.failure==null&&!closing)ready.each{role->if(now-lastPulse.get(role,now)>=2_000_000_000L)result.failure=[originParticipant:role,reason:'PULSE_INTERRUPTED']}
                if(result.failure!=null) {
                    if(!abortSent){abortSent=true;abortAt=now;String origin=injection?:result.failure.originParticipant?:'server:0';processes.keySet().each{control(it,'ABORT '+origin)}}
                    if(now-abortAt>=1_500_000_000L)processes.values().findAll{it.alive}.each{terminate(it)}
                    if(processes.values().every{!it.alive})break
                } else if(candidates.size()==test.participants.size()&&!closing) {
                    List<Map> values=result.participants.values().collect{it.candidate}
                    if(values.any{it.status!='PASS'||it.session.finalCommitId==null||it.cleanupStatus!='completed'}||values.collect{it.session.finalCommitId}.toSet().size()!=1||values.collect{it.rosterDigest}.toSet().size()!=1)
                        throw new IllegalStateException('CANDIDATE_SET_OR_FINAL_COMMIT_MISMATCH')
                    if(reportScenario=='pass_then_crash'&&!reportInjected){reportInjected=true;killedAt=now;result.injectedFailure=[participant:'client:0',signal:'SIGKILL',after:'PASS candidate'];processes['client:0'].destroyForcibly();continue}
                    if(reportScenario=='pass_then_crash'&&reportInjected){Thread.sleep(20);continue}
                    result.finalCommitId=values.first().session.finalCommitId;closing=true;closeDeadline=reportDeadline?:now+30_000_000_000L
                    processes.keySet().each{control(it,'PREPARE_SHUTDOWN')}
                }
                if(closing&&result.failure==null) {
                    if(closingAck.size()==test.participants.size()&&!shutdownSent){shutdownSent=true;processes.keySet().findAll{it!='server:0'}.each{control(it,'SHUTDOWN')}}
                    if(shutdownSent&&processes.findAll{k,v->k!='server:0'}.values().every{!it.alive}&&!serverStopSent){serverStopSent=true;control('server:0','SHUTDOWN')}
                    if(serverStopSent&&processes.values().every{!it.alive}){result.status='PASS';break}
                    if(now>=closeDeadline)result.failure=[originParticipant:'server:0',reason:'SHUTDOWN_TIMEOUT']
                }
                if(now-began>=1_800_000_000_000L){result.failure=[originParticipant:'server:0',reason:'TOPOLOGY_WALL_TIMEOUT']}
                Thread.sleep(20)
            }
        } catch(Throwable failure) {
            result.failure=[originParticipant:'server:0',reason:failure.toString()];result.status='FAIL'
        } finally {
            processes.values().findAll{it.alive}.each{terminate(it)}
            processes.each{role,process->process.waitFor(5,TimeUnit.SECONDS);if(!process.alive)result.participants[role].processExitCode=process.exitValue()}
            readers.each{it.join(1000)}
            Map event;while((event=inbox.poll())!=null)if(event.event=='PROCESS_EXIT'&&result.participants.containsKey(event.participant)){
                result.participants[event.participant].exitNanos=event.receivedNanos
                if(!result.shutdownOrder.contains(event.participant))result.shutdownOrder<<event.participant
            }
            if(killedAt!=0){long last=result.participants.values().collect{it.exitNanos?:System.nanoTime()}.max();result.closeAfterKillMs=(last-killedAt)/1_000_000}
            if(result.failure!=null||result.participants.size()!=test.participants.size()||result.participants.values().any{it.processExitCode==null||it.processExitCode!=0})result.status='FAIL'
            if(result.status=='PASS'&&(result.shutdownOrder.last()!='server:0'||closingAck.size()!=test.participants.size())){result.status='FAIL';result.failure=[originParticipant:'server:0',reason:'SHUTDOWN_ORDER_OR_ACK_MISMATCH']}
            result.durationMs=(System.nanoTime()-began)/1_000_000;result.exitCode=result.status=='PASS'?0:1
            result.missingCandidates=result.expectedParticipants.findAll{result.participants[it]?.candidate==null}
            result.topologyReport=MultiplayerReports.finish(test,plan,result,project.rootProject.projectDir)
            result.status=result.topologyReport.status;result.exitCode=result.topologyReport.exitCode
            TestkitSupport.writeAtomic(new File(directory,'stage3b.json'),result)
        }
        result
    }
    private static void terminate(Process process){process.toHandle().descendants().forEach{it.destroyForcibly()};process.destroyForcibly()}
    private void invoke(List<String> command,File log,long timeout) {
        log.parentFile.mkdirs()
        ExecutorService worker=Executors.newSingleThreadExecutor({Runnable r->Thread t=new Thread(r,'testkit-mp-prepare');t.daemon=true;t} as ThreadFactory)
        Future future=worker.submit({log.withOutputStream{output->exec.exec{spec->spec.workingDir(project.rootProject.projectDir);spec.commandLine(command);spec.standardOutput=output;spec.errorOutput=output;spec.ignoreExitValue=true}.exitValue}} as Callable)
        try{int exit=future.get(timeout,TimeUnit.SECONDS) as int;if(exit!=0)throw new GradleException('Compile/prepare exited '+exit+'; '+log)}
        finally{future.cancel(true);worker.shutdownNow();worker.awaitTermination(5,TimeUnit.SECONDS)}
    }
}
