package cn.kycraft.lattice.testkit.internal.multiplayer;

import cn.kycraft.lattice.testkit.*;
import cn.kycraft.lattice.testkit.internal.GameOperations;
import cn.kycraft.lattice.testkit.report.ReportV2;
import java.lang.reflect.Proxy;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import java.util.function.*;

/** Owns tick jobs, wall deadlines and v2 evidence for role facades; no client class dependency. */
final class MultiplayerFacades implements ParticipantAccess,ObservationOperations {
    private final ParticipantId self;
    private final Set<ParticipantId> members;
    private final String topologyRunId;
    private final ScheduledExecutorService wall;
    private final BooleanSupplier active;
    private final Map<ParticipantId,UUID> roster=new ConcurrentHashMap<>();
    private final ConcurrentLinkedQueue<Job<?>> jobs=new ConcurrentLinkedQueue<>();
    private final List<Map<String,Object>> steps=new CopyOnWriteArrayList<>();
    private final AtomicLong sequence=new AtomicLong();
    private volatile FacadeGameBackend backend;
    private volatile long ticks;
    private volatile Thread gameThread;
    private record Result<T>(boolean done,T value){}
    private final class Job<T> {
        final CompletableFuture<T> future=new CompletableFuture<>();
        final LongFunction<Result<T>> work;
        final long start=ticks;
        final int budget;
        final Supplier<RuntimeException> timeout;
        Job(LongFunction<Result<T>> work,int budget,Supplier<RuntimeException> timeout){this.work=work;this.budget=budget;this.timeout=timeout;}
        void tick(){if(future.isDone())return;try{Result<T> result=work.apply(ticks);if(result.done())future.complete(result.value());else if(ticks-start>=budget)future.completeExceptionally(timeout.get());}catch(Throwable e){future.completeExceptionally(e);}}
    }
    MultiplayerFacades(ParticipantId self,List<ParticipantId> participants,String topologyRunId,ScheduledExecutorService wall,BooleanSupplier active){this.self=self;members=Set.copyOf(participants);this.topologyRunId=topologyRunId;this.wall=wall;this.active=active;}
    void install(FacadeGameBackend backend){if(this.backend==null)this.backend=backend;}
    void bind(Map<String,String> roster){roster.forEach((id,uuid)->{if(!uuid.equals("-"))this.roster.put(ParticipantId.parse(id),UUID.fromString(uuid));});}
    void tick(long value,boolean release){ticks=value;gameThread=Thread.currentThread();if(backend!=null)backend.tick(release);int count=jobs.size();for(int i=0;i<count;i++){var job=jobs.poll();if(job==null)break;if(!release)job.tick();if(!job.future.isDone())jobs.add(job);}}
    void abort(ParticipantId origin,String reason){for(var job:jobs)job.future.completeExceptionally(new PeerAbort(origin,reason));jobs.clear();}
    List<Map<String,Object>> steps(){return List.copyOf(steps);}
    @Override public Set<ParticipantId> participants(){return members;}
    private void member(ParticipantId id){if(!members.contains(id))throw new IllegalArgumentException("UNKNOWN_PARTICIPANT: "+id);if(id.role()!=ParticipantRole.CLIENT)throw new IllegalArgumentException("PARTICIPANT_HAS_NO_PLAYER: "+id);}
    @Override public UUID playerUuid(ParticipantId id){member(id);var uuid=roster.get(id);if(uuid==null)throw new IllegalStateException("ROSTER_NOT_BOUND: "+id);return uuid;}
    @Override public ObservationOperations observations(){if(self.role()!=ParticipantRole.CLIENT)throw new IllegalStateException("ROLE_API_NOT_AVAILABLE: client observation on "+self);return this;}
    @Override public GameOperations player(ParticipantId target){
        member(target);if(self.role()==ParticipantRole.CLIENT&&!self.equals(target))throw new IllegalStateException("ROLE_API_NOT_AVAILABLE: remote player control");
        return (GameOperations)Proxy.newProxyInstance(GameOperations.class.getClassLoader(),new Class<?>[]{GameOperations.class},(proxy,method,args)->{
            if(method.getDeclaringClass()==Object.class)return switch(method.getName()){case "toString"->"TestPlayer("+self+"->"+target+")";case "hashCode"->System.identityHashCode(proxy);case "equals"->proxy==args[0];default->null;};
            String operation=method.getName();int budget=(int)args[args.length-1];var invoked=new AtomicBoolean();var result=new AtomicReference<Object>();
            return request(operation,budget,ReportV2.map("targetParticipant",target.toString()),tick->{
                try{if(invoked.compareAndSet(false,true))result.set(backend.playerAction(target,operation,args));return new Result<>(backend.actionComplete(target,operation),result.get());}
                catch(RuntimeException e){throw e;}catch(Exception e){throw new IllegalStateException("PLAYER_ACTION_FAILED",e);}
            },()->new IllegalStateException("ACTION_BUDGET_EXHAUSTED: "+operation+" ticks="+budget),value->ReportV2.map("result",json(value),"sourceParticipant",self.toString(),"worldKind",self.role()==ParticipantRole.CLIENT?"client":"server","targetParticipant",target.toString()));
        });
    }
    @Override public ClientBlockSnapshot block(BlockPos position){return request("client-block",40,ReportV2.map("position",position(position)),tick->new Result<>(true,backend.block(position,tick).orElseThrow(()->new IllegalStateException("CLIENT_CHUNK_NOT_LOADED: "+position))),()->new IllegalStateException("CLIENT_READ_TIMEOUT"),MultiplayerFacades::json);}
    @Override public ClientPlayerSnapshot player(UUID uuid){return request("client-player",40,ReportV2.map("uuid",uuid.toString()),tick->new Result<>(true,backend.player(uuid,tick).orElseThrow(()->new IllegalStateException("CLIENT_PLAYER_NOT_TRACKED: "+uuid))),()->new IllegalStateException("CLIENT_READ_TIMEOUT"),MultiplayerFacades::json);}
    @Override public ClientBlockSnapshot awaitBlock(BlockPos position,Predicate<ClientBlockSnapshot> predicate,int budget,int stable){var condition=new StableObservation<>(self,budget,stable,predicate,ClientBlockSnapshot::stableValue);return observe("await-client-block",budget,stable,ReportV2.map("position",position(position)),condition,tick->backend.block(position,tick));}
    @Override public ClientPlayerSnapshot awaitPlayer(UUID uuid,Predicate<ClientPlayerSnapshot> predicate,int budget,int stable){var condition=new StableObservation<>(self,budget,stable,predicate,ClientPlayerSnapshot::stableValue);return observe("await-client-player",budget,stable,ReportV2.map("uuid",uuid.toString()),condition,tick->backend.player(uuid,tick));}
    private <T extends TestValue> T observe(String operation,int budget,int stable,Map<String,Object> expected,StableObservation<T> condition,LongFunction<Optional<T>> sample){
        expected.putAll(ReportV2.map("budgetTicks",budget,"stableTicks",stable,"sourceParticipant",self.toString(),"worldKind","client"));
        return request(operation,budget,expected,tick->{var match=condition.sample(tick,sample.apply(tick));return new Result<>(match.isPresent(),match.orElse(null));},()->condition.timeout("wall_clock_limit"),value->{var out=new LinkedHashMap<>(ReportV2.object(value.toJsonValue(),"snapshot"));out.put("stableSamples",condition.stableSamples().stream().map(TestValue::toJsonValue).toList());out.put("waitedTicks",condition.waitedTicks());return out;});
    }
    private <T> T request(String operation,int budget,Map<String,Object> expected,LongFunction<Result<T>> work,Supplier<RuntimeException> timeout,Function<T,Object> actual){
        if(Thread.currentThread()==gameThread)throw new IllegalStateException("FACADE_WAIT_ON_GAME_THREAD");
        if(!active.getAsBoolean()||backend==null)throw new IllegalStateException("SESSION_NOT_ACTIVE");
        if(budget<1)throw new IllegalArgumentException("POSITIVE_TICK_BUDGET_REQUIRED");
        long start=System.nanoTime(),startTick=ticks;String startedAt=Instant.now().toString();String id="facade-"+sequence.incrementAndGet();
        Job<T> job=new Job<>(work,budget,timeout);jobs.add(job);long millis=Math.max(5000L,budget*250L);var deadline=wall.schedule(()->job.future.completeExceptionally(timeout.get()),millis,TimeUnit.MILLISECONDS);
        T value=null;Throwable failure=null;
        try{value=job.future.get(millis+1000,TimeUnit.MILLISECONDS);return value;}
        catch(ExecutionException e){failure=e.getCause();if(failure instanceof RuntimeException r)throw r;if(failure instanceof Error error)throw error;throw new IllegalStateException(failure);}
        catch(TimeoutException e){failure=timeout.get();throw (RuntimeException)failure;}
        catch(InterruptedException e){Thread.currentThread().interrupt();failure=e;throw new IllegalStateException("FACADE_CANCELLED",e);}
        finally{
            deadline.cancel(false);job.future.cancel(false);
            String code=failure instanceof ClientObservationTimeout?"client_observation_timeout":failure instanceof PeerAbort?"peer_aborted":"facade_action_failed";
            ParticipantId origin=failure instanceof PeerAbort peer?peer.origin:self;
            Object observed=failure instanceof ClientObservationTimeout timed?timed.toJsonValue():failure==null?actual.apply(value):null;
            Map<String,Object> detail=failure==null?null:ReportV2.failure("step",code,failure.toString(),expected,observed,topologyRunId+":session:"+origin,ReportV2.id(self.toString()),ReportV2.id(origin.toString()),null,null,List.of());
            steps.add(ReportV2.map("id",id,"action",operation,"status",failure==null?"PASS":failure instanceof ClientObservationTimeout?"TIMEOUT":failure instanceof PeerAbort?"CANCELLED":"FAIL","movementMode",operation.equals("teleport")?"teleport":"none","startedAt",startedAt,"durationMs",Math.max(0,(System.nanoTime()-start)/1_000_000),"startTick",startTick,"endTick",ticks,"expected",expected,"actual",observed,"requestedPos",null,"serverReceivedPos",null,"actualPos",null,"failure",detail,"tickClock",self.role()==ParticipantRole.CLIENT?"client":"server","startServerEpoch",null,"endServerEpoch",null,"barrierId",null));
        }
    }
    private static Map<String,Object> position(BlockPos p){return ReportV2.map("x",p.x(),"y",p.y(),"z",p.z());}
    private static Object json(Object value){if(value instanceof TestValue v)return v.toJsonValue();if(value instanceof PlayerSnapshot p)return ReportV2.map("position",p.position().toJsonValue(),"eyePosition",p.eyePosition().toJsonValue(),"yaw",p.yaw(),"pitch",p.pitch());if(value instanceof PlayerRotation r)return ReportV2.map("yaw",r.yaw(),"pitch",r.pitch());return value;}
    private static final class PeerAbort extends RuntimeException {final ParticipantId origin;PeerAbort(ParticipantId origin,String reason){super(reason);this.origin=origin;}}
}
