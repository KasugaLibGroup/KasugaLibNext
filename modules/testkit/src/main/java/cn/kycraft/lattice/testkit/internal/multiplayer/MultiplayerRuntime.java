package cn.kycraft.lattice.testkit.internal.multiplayer;

import com.google.gson.JsonObject;
import io.netty.channel.ChannelDuplexHandler;
import io.netty.channel.ChannelHandlerContext;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import cn.kycraft.lattice.testkit.*;
import cn.kycraft.lattice.testkit.report.ReportV2;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket;
import net.minecraft.network.protocol.common.ServerboundCustomPayloadPacket;
import net.minecraft.server.level.ServerPlayer;

/** One participant per JVM. Tick callbacks own game work; independent watchdog owns cancellation. */
final class MultiplayerRuntime {
    static volatile MultiplayerRuntime active;
    final ParticipantLaunchConfig config;
    private final MultiplayerFacades facades;
    private final SessionCoordinator coordinator;
    private final ConcurrentLinkedQueue<Runnable> game=new ConcurrentLinkedQueue<>();
    private final Map<ParticipantId,Connection> connections=new ConcurrentHashMap<>();
    private final Map<ParticipantId,Long> pulses=new ConcurrentHashMap<>(),progress=new ConcurrentHashMap<>(),peerTicks=new ConcurrentHashMap<>();
    private final AtomicBoolean aborted=new AtomicBoolean(),candidate=new AtomicBoolean();
    private final ScheduledExecutorService wall=Executors.newSingleThreadScheduledExecutor(r->{var t=new Thread(r,"testkit-mp-watchdog");t.setDaemon(true);return t;});
    private final List<Map<String,Object>> barrierTrace=new CopyOnWriteArrayList<>();
    private final Map<Integer,String> acceptedCommits=new HashMap<>();
    private final Map<Integer,Long> arriveTicks=new ConcurrentHashMap<>(),commitTicks=new ConcurrentHashMap<>(),commitServerTicks=new ConcurrentHashMap<>();
    private final String startedAt=java.time.Instant.now().toString();
    private final long began=System.nanoTime();
    private volatile boolean ready,started,closing;
    private volatile String rosterDigest="",uuid;
    private volatile long ticks,lastTick=System.nanoTime();
    private volatile Thread gameThread,runner;
    private volatile CompletableFuture<Void> barrierFuture;
    private final CompletableFuture<String> finalCommit=new CompletableFuture<>();
    private volatile int localEpoch;
    private String currentBarrier;
    private long barrierStarted;
    private volatile boolean cleanupComplete;
    private volatile boolean doneSent;
    private MultiplayerRuntime(ParticipantLaunchConfig config){this.config=config;coordinator=server()?new SessionCoordinator(new TestTopology(config.entry().clients()).participants(),config.entry().barriers()):null;facades=new MultiplayerFacades(config.participant(),new TestTopology(config.entry().clients()).participants(),config.topologyRunId(),wall,()->started&&!closing&&!aborted.get()&&!candidate.get());}
    void installBackend(FacadeGameBackend backend){facades.install(backend);}
    UUID playerUuid(ParticipantId id){return facades.playerUuid(id);}
    static void arm(){
        if(active!=null||System.getProperty("lattice.mp.topologyRunId")==null)return;
        try{var runtime=new MultiplayerRuntime(ParticipantLaunchConfig.read());active=runtime;runtime.boot();}
        catch(Throwable failure){System.err.println("TESTKIT_MP_STARTUP_FAILED "+failure);System.exit(2);}
    }
    private boolean server(){return config.participant().role()==ParticipantRole.SERVER;}
    boolean closing(){return closing;}
    boolean ready(){return ready;}
    void postTick(){
        gameThread=Thread.currentThread();ticks++;lastTick=System.nanoTime();
        try{facades.tick(ticks,aborted.get()||closing);}catch(Throwable failure){abort(config.participant(),failure.toString());}
        if(aborted.get()||closing)return;
        int count=game.size();for(int i=0;i<count;i++){var work=game.poll();if(work==null)break;try{work.run();}catch(Throwable failure){abort(config.participant(),failure.toString());}}
    }
    void worldReady(Map<String,Object> details,Connection connection,String playerUuid){
        if(ready)return;ready=true;uuid=playerUuid;
        if(connection!=null){connections.put(ParticipantId.server(0),connection);hook(connection,ParticipantId.server(0));}
        emit("READY",details);
        if(server())transition(coordinator.ready(config.participant(),null));
        else send(ParticipantId.server(0),"HELLO",Map.of("uuid",uuid,"dimension",details.get("dimension")),0,null,null);
        if(!server())wall.schedule(()->{if(!started)abort(config.participant(),"HELLO_ROSTER_TIMEOUT");},30,TimeUnit.SECONDS);
    }
    private void boot(){
        emit("BOOT",Map.of("pid",ProcessHandle.current().pid()));
        wall.scheduleAtFixedRate(this::monitor,100,100,TimeUnit.MILLISECONDS);
        wall.schedule(()->{if(!ready)abort(config.participant(),"WORLD_READY_TIMEOUT");},360,TimeUnit.SECONDS);
        if(!server()){
            var reader=new Thread(()->{try(var input=new java.io.BufferedReader(new java.io.InputStreamReader(System.in))){String line;while((line=input.readLine())!=null)control(line);}catch(Throwable f){abort(config.participant(),"CONTROL_READER_FAILED: "+f);}},"testkit-mp-control");reader.setDaemon(true);reader.start();
        }
    }
    private long lastPulseSent,pulseSequence;
    private void monitor(){try{
        if(closing||aborted.get())return;
        long now=System.nanoTime();
        if(ready&&now-lastTick>=2_000_000_000L){abort(config.participant(),"TARGET_TICK_STALLED");return;}
        if(started){
            for(var id:connections.keySet()){
                if(now-pulses.getOrDefault(id,now)>=2_000_000_000L){abort(id,"PULSE_INTERRUPTED");return;}
                if(now-progress.getOrDefault(id,now)>=2_000_000_000L){abort(id,"PARTICIPANT_TICK_STALLED");return;}
            }
            if(server())game.add(()->coordinator.checkDeadline(System.nanoTime()));
        }
        if(now-lastPulseSent>=250_000_000L){lastPulseSent=now;var data=Map.of("tick",ticks,"ready",ready,"pulseSeq",++pulseSequence,"runnerPhase",doneSent?"done":started?"running":ready?"hello":"starting","epoch",localEpoch);emit("PULSE",data);if(ready)for(var peer:connections.keySet())send(peer,"PULSE",data,localEpoch,null,null);}
    }catch(Throwable f){abort(config.participant(),f.toString());}}
    void packet(SessionPayload payload,Connection connection,ServerPlayer player){
        JsonObject object;
        ParticipantId sender;
        try{
            object=payload.object();sender=ParticipantId.parse(object.get("participant").getAsString());
            if(!object.get("protocol").getAsString().equals(SessionPayload.PROTOCOL)||!object.get("runId").getAsString().equals(config.runId())||!object.get("topologyRunId").getAsString().equals(config.topologyRunId())||!object.get("testId").getAsString().equals(config.testId())||!object.get("manifestDigest").getAsString().equals(config.manifestDigest())||object.get("generation").getAsInt()!=1)throw new IllegalStateException("SESSION_IDENTITY_OR_VERSION_MISMATCH");
            if(server() && sender.role()!=ParticipantRole.CLIENT || !server()&&!sender.equals(ParticipantId.server(0)))throw new IllegalStateException("ROLE_SENDER_MISMATCH");
            config.entry().member(sender);
            if(!object.get("sessionToken").getAsString().equals(config.sessionToken()))throw new IllegalStateException("SESSION_TOKEN_MISMATCH");
            String kind=object.get("kind").getAsString();
            // A daemon Pulse can precede the game-thread Hello acknowledgement.
            // Ignore that unbound Pulse; once bound, verify its actual Connection too.
            if(server()&&!kind.equals("HELLO")&&!(kind.equals("PULSE")&&!connections.containsKey(sender))&&connections.get(sender)!=connection)throw new IllegalStateException("PARTICIPANT_CONNECTION_MISMATCH");
            if(!kind.equals("HELLO")&&!kind.equals("START")&&!kind.equals("PULSE")&&started&&!object.get("rosterDigest").getAsString().equals(rosterDigest))throw new IllegalStateException("ROSTER_DIGEST_MISMATCH");
            if(kind.equals("PULSE")){
                if(!connections.containsKey(sender))return;
                long now=System.nanoTime(),value=object.getAsJsonObject("data").get("tick").getAsLong();pulses.put(sender,now);
                Long prior=peerTicks.put(sender,value);if(prior==null||prior!=value)progress.put(sender,now);return;
            }
            game.add(()->receive(object,sender,connection,player));
        }catch(Throwable failure){abort(config.participant(),failure.toString());}
    }
    private void receive(JsonObject message,ParticipantId sender,Connection connection,ServerPlayer player){
        String kind=message.get("kind").getAsString();JsonObject data=message.getAsJsonObject("data");int epoch=message.get("epoch").getAsInt();
        String barrier=text(message,"barrier"),commit=text(message,"commitId");
        if(server()){
            if(kind.equals("HELLO")){
                if(!MultiplayerServerHost.validHello(player,data,config)){game.add(()->receive(message,sender,connection,player));return;}
                Connection prior=connections.putIfAbsent(sender,connection);if(prior!=null&&prior!=connection)throw new IllegalStateException("PARTICIPANT_CONNECTION_REBIND");
                hook(connection,sender);pulses.put(sender,System.nanoTime());progress.put(sender,System.nanoTime());
                transition(coordinator.ready(sender,player.getUUID().toString()));
            }else if(kind.equals("ARRIVE"))transition(coordinator.arrive(sender,epoch,barrier,System.nanoTime(),ticks));
            else if(kind.equals("ACK"))transition(coordinator.acknowledge(sender,epoch,commit,ticks));
            else if(kind.equals("DONE"))transition(coordinator.done(sender,ticks));
            else if(kind.equals("ABORT"))abort(sender,data.get("reason").getAsString());
        }else if(kind.equals("START"))start(data);
        else if(kind.equals("RELEASE"))release(epoch,barrier,commit,data.get("serverTick").getAsLong());
        else if(kind.equals("ADVANCE"))advance(epoch,barrier,commit,data.get("serverTick").getAsLong());
        else if(kind.equals("FINAL_COMMIT")){if(!doneSent||localEpoch!=config.entry().barriers().size()||commit==null)throw new IllegalStateException("FINAL_COMMIT_BEFORE_DONE");finalCommit.complete(commit);}
        else if(kind.equals("ABORT"))abort(ParticipantId.parse(data.get("originParticipant").getAsString()),data.get("reason").getAsString());
    }
    private void transition(SessionCoordinator.Transition transition){
        if(transition==null)return;
        if(transition.kind().equals("START")){
            rosterDigest=coordinator.rosterDigest();Map<String,Object> data=Map.of("rosterDigest",rosterDigest,"roster",coordinator.roster());
            for(var peer:connections.keySet())send(peer,"START",data,0,null,null);
            game.add(()->start(SessionPayload.JSON.toJsonTree(data).getAsJsonObject()));return;
        }
        for(var peer:connections.keySet())send(peer,transition.kind(),Map.of("serverTick",transition.serverTick()),transition.epoch(),transition.barrier(),transition.commitId());
        game.add(()->{
            if(transition.kind().equals("RELEASE"))release(transition.epoch(),transition.barrier(),transition.commitId(),transition.serverTick());
            else if(transition.kind().equals("ADVANCE"))advance(transition.epoch(),transition.barrier(),transition.commitId(),transition.serverTick());
            else if(transition.kind().equals("FINAL_COMMIT"))finalCommit.complete(transition.commitId());
        });
    }
    private void start(JsonObject data){
        if(started)return;
        String digest=data.get("rosterDigest").getAsString();
        var roster=data.getAsJsonObject("roster");
        var expected=new TestTopology(config.entry().clients()).participants();
        if(roster.size()!=expected.size()||expected.stream().anyMatch(p->!roster.has(p.toString()))||!server()&&!roster.get(config.participant().toString()).getAsString().equals(uuid))throw new IllegalStateException("ROSTER_MISMATCH");
        String actual=MultiplayerManifest.digest(expected.stream().map(p->p+"="+roster.get(p.toString()).getAsString()).collect(java.util.stream.Collectors.joining("\n")).getBytes(java.nio.charset.StandardCharsets.UTF_8));
        if(!actual.equals(digest))throw new IllegalStateException("ROSTER_DIGEST_MISMATCH");
        var bindings=new HashMap<String,String>();roster.entrySet().forEach(e->bindings.put(e.getKey(),e.getValue().getAsString()));facades.bind(bindings);
        rosterDigest=digest;started=true;
        for(var p:connections.keySet()){pulses.put(p,System.nanoTime());progress.put(p,System.nanoTime());}
        emit("SESSION_START",Map.of("rosterDigest",digest,"roster",roster));
        runner=new Thread(this::run,"testkit-mp-runner");runner.setDaemon(true);runner.start();
        wall.schedule(()->{if(!candidate.get())abort(config.participant(),"TEST_LIFECYCLE_TIMEOUT");},600,TimeUnit.SECONDS);
    }
    private void run(){
        Throwable failure=null;
        var context=new ParticipantContext(config.runId(),config.topologyRunId(),config.testId(),config.participant(),config.environment(),config.entry().member(config.participant()).requires(),this::barrier,server()?Optional.of("fixture"):Optional.empty(),facades);
        LatticeMultiplayerTestCase test=null;
        try{test=(LatticeMultiplayerTestCase)Class.forName(config.entry().className()).getDeclaredConstructor().newInstance();test.runPrepare(context);test.runExecute(context);}
        catch(Throwable f){failure=f;}
        if(test!=null){try{
            var instance=test;var cleanup=new FutureTask<Void>(()->{instance.runCleanup(context);return null;});var thread=new Thread(cleanup,"testkit-mp-cleanup");thread.setDaemon(true);thread.start();
            try{cleanup.get(5,TimeUnit.SECONDS);cleanupComplete=true;}catch(Throwable f){cleanup.cancel(true);throw f;}
        }catch(Throwable f){if(failure==null)failure=f;else failure.addSuppressed(f);}}
        if(failure!=null){abort(config.participant(),"RUNNER_FAILED: "+failure);return;}
        try{
            emit("DONE",Map.of("barrierCount",localEpoch));
            doneSent=true;
            game.add(()->{if(server())transition(coordinator.done(config.participant(),ticks));else send(ParticipantId.server(0),"DONE",Map.of(),localEpoch,null,null);});
            String commit=finalCommit.get(60,TimeUnit.SECONDS);writeCandidate("PASS",commit,null,null);
        }catch(Throwable f){abort(config.participant(),"FINAL_COMMIT_FAILED: "+f);}
    }
    private void barrier(String id,java.time.Duration budget)throws Exception{
        if(Thread.currentThread()==gameThread)throw new IllegalStateException("BARRIER_ON_GAME_THREAD");
        if(!config.entry().member(config.participant()).requires().contains(ParticipantCapability.NETWORK_BARRIER))throw new IllegalStateException("CAPABILITY_NOT_DECLARED: NETWORK_BARRIER");
        if(budget.isNegative()||budget.isZero()||budget.compareTo(java.time.Duration.ofSeconds(60))>0)throw new IllegalArgumentException("BARRIER_BUDGET_INVALID");
        if(localEpoch>=config.entry().barriers().size()||!config.entry().barriers().get(localEpoch).equals(id))throw new IllegalStateException("BARRIER_ORDER_MISMATCH");
        var future=new CompletableFuture<Void>();barrierFuture=future;currentBarrier=id;barrierStarted=System.nanoTime();int epoch=localEpoch;
        game.add(()->{arriveTicks.put(epoch,ticks);emit("BARRIER_ARRIVE",Map.of("epoch",epoch,"barrier",id,"tick",ticks));if(server())transition(coordinator.arrive(config.participant(),epoch,id,System.nanoTime(),ticks));else send(ParticipantId.server(0),"ARRIVE",Map.of("tick",ticks),epoch,id,null);});
        future.get(budget.toMillis(),TimeUnit.MILLISECONDS);
    }
    private void release(int epoch,String barrier,String commit,long serverTick){
        if(epoch<localEpoch&&java.util.Objects.equals(acceptedCommits.get(epoch),commit)&&commit!=null)return;
        if(epoch!=localEpoch||barrierFuture==null||!java.util.Objects.equals(currentBarrier,barrier)||commit==null)throw new IllegalStateException("RELEASE_MISMATCH");
        String prior=acceptedCommits.putIfAbsent(epoch,commit);if(prior!=null&&!prior.equals(commit))throw new IllegalStateException("BARRIER_COMMIT_MISMATCH");
        commitTicks.putIfAbsent(epoch,ticks);commitServerTicks.putIfAbsent(epoch,serverTick);
        emit("BARRIER_RELEASE",Map.of("epoch",epoch,"barrier",barrier,"commitId",commit,"tick",ticks));
        if(server())transition(coordinator.acknowledge(config.participant(),epoch,commit,ticks));else send(ParticipantId.server(0),"ACK",Map.of("tick",ticks),epoch,barrier,commit);
    }
    private void advance(int epoch,String barrier,String commit,long serverTick){
        if(!java.util.Objects.equals(acceptedCommits.get(epoch),commit)||commit==null)throw new IllegalStateException("BARRIER_COMMIT_MISMATCH");
        if(epoch<localEpoch)return;
        if(epoch!=localEpoch||barrierFuture==null||!barrier.equals(currentBarrier))throw new IllegalStateException("ADVANCE_MISMATCH");
        barrierTrace.add(Map.of("epoch",epoch,"barrier",barrier,"commitId",commit,"tick",ticks,"serverTick",serverTick,"durationMs",(System.nanoTime()-barrierStarted)/1_000_000));
        localEpoch++;emit("BARRIER_ADVANCED",Map.of("epoch",epoch,"barrier",barrier,"commitId",commit));barrierFuture.complete(null);
    }
    private void send(ParticipantId peer,String kind,Map<String,?> data,int epoch,String barrier,String commit){
        Connection connection=connections.get(peer);if(connection==null||closing||aborted.get()&&!kind.equals("ABORT"))return;
        Map<String,Object> object=new HashMap<>();object.put("protocol",SessionPayload.PROTOCOL);object.put("runId",config.runId());object.put("topologyRunId",config.topologyRunId());object.put("testId",config.testId());object.put("manifestDigest",config.manifestDigest());object.put("participant",config.participant().toString());object.put("generation",1);object.put("kind",kind);object.put("epoch",epoch);object.put("barrier",barrier);object.put("commitId",commit);object.put("rosterDigest",rosterDigest);object.put("data",data);
        object.put("sessionToken",config.sessionToken());
        var payload=new SessionPayload(SessionPayload.JSON.toJson(object));
        connection.send(server()?new ClientboundCustomPayloadPacket(payload):new ServerboundCustomPayloadPacket(payload));
    }
    private void hook(Connection connection,ParticipantId peer){connection.channel().eventLoop().execute(()->{if(connection.channel().pipeline().get("testkit_mp_lifecycle")!=null)return;connection.channel().pipeline().addBefore("packet_handler","testkit_mp_lifecycle",new ChannelDuplexHandler(){@Override public void channelInactive(ChannelHandlerContext context)throws Exception{if(!closing)abort(peer,"CONNECTION_DISCONNECTED");super.channelInactive(context);}});});}
    void control(String line){
        if(line.startsWith("ABORT ")){abort(ParticipantId.parse(line.substring(6)),"PARENT_OBSERVED_PROCESS_EXIT");return;}
        if(line.equals("PREPARE_SHUTDOWN")){if(!candidate.get()||aborted.get()){abort(config.participant(),"SHUTDOWN_BEFORE_CANDIDATE");return;}closing=true;emit("CLOSING",Map.of());}
        else if(line.equals("SHUTDOWN")){if(!closing){abort(config.participant(),"SHUTDOWN_NOT_PREPARED");return;}emit("SHUTDOWN",Map.of());exit(0);}
    }
    void abort(ParticipantId origin,String reason){
        if(closing||!aborted.compareAndSet(false,true))return;
        game.clear();
        facades.abort(origin,reason);
        emit("FAIL",Map.of("originParticipant",origin.toString(),"reason",reason));
        for(var peer:connections.keySet())send(peer,"ABORT",Map.of("originParticipant",origin.toString(),"reason",reason),localEpoch,null,null);
        if(barrierFuture!=null)barrierFuture.completeExceptionally(new IllegalStateException(reason));finalCommit.completeExceptionally(new IllegalStateException(reason));if(runner!=null)runner.interrupt();
        try{writeCandidate("FAIL",null,origin.toString(),reason);}catch(Throwable failure){System.err.println("TESTKIT_MP_CANDIDATE_FAILED "+failure);}
        exit(2);
    }
    private void writeCandidate(String status,String commit,String origin,String reason)throws Exception{
        if(!candidate.compareAndSet(false,true))return;
        var self=ReportV2.id(config.participant().toString());
        var originId=origin==null?null:ReportV2.id(origin);
        var missing=originId==null?List.<Map<String,Object>>of():List.of(originId);
        boolean peer=origin!=null&&!origin.equals(config.participant().toString());
        String terminal=reason==null?"completed":peer?"peer_aborted":"session_failed";
        var failure=reason==null?null:ReportV2.failure("participant_lost",terminal,reason,null,null,config.topologyRunId()+":session:"+origin,self,originId,localEpoch,currentBarrier,missing);
        if(reason!=null&&!peer){var detailed=facades.steps().stream().filter(s->s.get("failure")!=null).findFirst();if(detailed.isPresent())failure=ReportV2.object(detailed.get().get("failure"),"facade failure");}
        var traces=new ArrayList<Map<String,Object>>();
        for(var trace:barrierTrace){int epoch=((Number)trace.get("epoch")).intValue();traces.add(ReportV2.map("id",trace.get("barrier"),"epoch",epoch,"status","PASS","commitId",trace.get("commitId"),"commitServerTick",commitServerTicks.get(epoch),"localArriveTick",arriveTicks.get(epoch),"localCommitTick",commitTicks.get(epoch),"durationMs",trace.get("durationMs"),"missingParticipants",List.of()));}
        if(reason!=null&&currentBarrier!=null&&localEpoch<config.entry().barriers().size()&&currentBarrier.equals(config.entry().barriers().get(localEpoch))&&traces.size()<=localEpoch)traces.add(ReportV2.map("id",currentBarrier,"epoch",localEpoch,"status",peer?"CANCELLED":reason.contains("TIMEOUT")?"TIMEOUT":"FAIL","commitId",acceptedCommits.get(localEpoch),"commitServerTick",commitServerTicks.get(localEpoch),"localArriveTick",arriveTicks.get(localEpoch),"localCommitTick",commitTicks.get(localEpoch),"durationMs",Math.max(0,(System.nanoTime()-barrierStarted)/1_000_000),"missingParticipants",missing));
        var steps=new ArrayList<Map<String,Object>>();
        for(var trace:traces)steps.add(ReportV2.map("id",trace.get("id"),"action","barrier","status",trace.get("status"),"movementMode","none","startedAt",startedAt,"durationMs",trace.get("durationMs"),"startTick",trace.get("localArriveTick"),"endTick",trace.get("localCommitTick"),"expected",null,"actual",null,"requestedPos",null,"serverReceivedPos",null,"actualPos",null,"failure",trace.get("status").equals("PASS")?null:failure,"tickClock","none","startServerEpoch",trace.get("epoch"),"endServerEpoch",trace.get("epoch"),"barrierId",trace.get("id")));
        steps.addAll(facades.steps());
        var tags=List.of(Class.forName(config.entry().className()).getAnnotation(LatticeMultiplayerTest.class).tags());
        var identity=ReportV2.map("runId",config.runId(),"topologyRunId",config.topologyRunId(),"requestedTestId",config.testId(),"testId",config.testId(),"className",config.entry().className(),"tags",tags,"backend",config.environment().name().toLowerCase(java.util.Locale.ROOT),"selectedBackend",config.environment().name().toLowerCase(java.util.Locale.ROOT),"manifestDigest",config.manifestDigest(),"protocolVersion",SessionPayload.PROTOCOL,"rosterDigest",rosterDigest.isEmpty()?null:rosterDigest,"topology",ReportV2.map("kind","dedicated","serverCount",1,"clientCount",config.entry().clients()),"expectedParticipants",ReportV2.roster(config.entry().clients()),"participant",ReportV2.descriptor(config.participant().toString(),server()?null:uuid),"reportOrigin","game_host","declaredCapabilities",config.entry().member(config.participant()).requires().stream().map(Enum::name).sorted().toList(),"backendCapabilities",TestCapabilities.backendCapabilities(config.participant().role()).stream().map(Enum::name).sorted().toList());
        var value=ReportV2.participant(identity);
        var mods=net.neoforged.fml.ModList.get().getMods().stream().map(m->ReportV2.map("id",m.getModId(),"version",m.getVersion().toString(),"sha256",null)).sorted(java.util.Comparator.comparing(m->String.valueOf(m.get("id")))).toList();
        var env=ReportV2.environment();env.put("minecraftVersion",net.minecraft.SharedConstants.getCurrentVersion().getName());env.put("mods",mods);env.put("neoforgeVersion",mods.stream().filter(m->m.get("id").equals("neoforge")).map(m->m.get("version")).findFirst().orElse(null));
        value.putAll(ReportV2.map("environment",env,"startedAt",startedAt,"durationMs",Math.max(0,(System.nanoTime()-began)/1_000_000),"status",status,"exitCode",status.equals("PASS")?0:1,"terminalState",terminal,"processTermination","unknown","process",ReportV2.map("pid",ProcessHandle.current().pid(),"launcherExitCode",null,"lastPulseSeq",pulseSequence,"lastTargetTick",ticks),"cleanupStatus",cleanupComplete?"completed":"incomplete","fixture",server()?ReportV2.fixture(config.entry().fixtureId(),ParticipantLaunchConfig.required("fixtureSha256"),"worlds/fixture",ready?"loaded":"failed"):ReportV2.fixture(null,null,null,"not_used"),"summary",ReportV2.summary(steps),"result",ReportV2.map("steps",steps,"failure",failure),"session",ReportV2.map("completedEpochs",barrierTrace.size(),"finalCommitId",commit,"barriers",traces)));
        Path target=config.evidenceDirectory().resolve("report.json");ReportV2.write(target,value,true);
        emit("CANDIDATE_WRITTEN",Map.of("path",target.toString(),"status",status,"finalCommitId",commit==null?"":commit));
    }
    private void exit(int code){wall.schedule(()->System.exit(code),50,TimeUnit.MILLISECONDS);}
    private static String text(JsonObject object,String key){return object.get(key).isJsonNull()?null:object.get(key).getAsString();}
    synchronized void emit(String kind,Map<String,?> data){Map<String,Object> e=new HashMap<>();e.put("event",kind);e.put("participant",config.participant().toString());e.put("runId",config.runId());e.put("topologyRunId",config.topologyRunId());e.put("testId",config.testId());e.put("hostNanos",System.nanoTime());e.putAll(data);System.out.println("TESTKIT_MP "+SessionPayload.JSON.toJson(e));System.out.flush();}
}
