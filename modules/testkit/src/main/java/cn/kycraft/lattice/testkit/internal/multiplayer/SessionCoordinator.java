package cn.kycraft.lattice.testkit.internal.multiplayer;

import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import cn.kycraft.lattice.testkit.ParticipantId;

/** Server-tick-owned fixed-quorum state machine, independent of Minecraft and transport. */
public final class SessionCoordinator {
    public record Transition(String kind,int epoch,String barrier,String commitId,long serverTick){}
    private final List<ParticipantId> expected;
    private final List<String> barriers;
    private final Map<ParticipantId,String> roster=new HashMap<>();
    private final Set<ParticipantId> arrivals=new HashSet<>(),acks=new HashSet<>(),done=new HashSet<>();
    private final Map<Integer,String> committed=new HashMap<>();
    private int epoch;
    private String commit;
    private long deadline;
    private boolean started,releasing,aborted,finished;
    public SessionCoordinator(List<ParticipantId> expected,List<String> barriers){this.expected=List.copyOf(expected);this.barriers=List.copyOf(barriers);}
    public Transition ready(ParticipantId id,String uuid){
        member(id);String value=uuid==null?"-":uuid;
        if(roster.containsKey(id)&&!roster.get(id).equals(value))throw new IllegalStateException("ROSTER_REBIND");
        if(!value.equals("-")&&roster.entrySet().stream().anyMatch(e->!e.getKey().equals(id)&&e.getValue().equals(value)))throw new IllegalStateException("DUPLICATE_PLAYER_UUID");
        roster.put(id,value);
        if(!started&&roster.size()==expected.size()){started=true;return new Transition("START",0,null,null,0);}
        return null;
    }
    public Transition arrive(ParticipantId id,int at,String barrier,long now,long tick){
        member(id);if(at>=0&&at<epoch&&barriers.get(at).equals(barrier))return null;active();
        if(at!=epoch||epoch>=barriers.size()||!barriers.get(epoch).equals(barrier))throw new IllegalStateException("BARRIER_EPOCH_MISMATCH");
        if(deadline==0)deadline=now+60_000_000_000L;
        arrivals.add(id);
        if(!releasing&&arrivals.size()==expected.size()){releasing=true;commit=UUID.randomUUID().toString();return new Transition("RELEASE",epoch,barrier,commit,tick);}
        return null;
    }
    public Transition acknowledge(ParticipantId id,int at,String value,long tick){
        member(id);if(at<epoch&&java.util.Objects.equals(committed.get(at),value)&&value!=null)return null;active();if(at!=epoch||!releasing||!java.util.Objects.equals(commit,value))throw new IllegalStateException("BARRIER_COMMIT_MISMATCH");
        acks.add(id);
        if(acks.size()==expected.size()){
            var result=new Transition("ADVANCE",epoch,barriers.get(epoch),commit,tick);
            committed.put(epoch,commit);epoch++;arrivals.clear();acks.clear();releasing=false;deadline=0;return result;
        }
        return null;
    }
    public Transition done(ParticipantId id,long tick){
        member(id);if(finished&&done.contains(id))return null;active();if(epoch!=barriers.size())throw new IllegalStateException("DONE_BEFORE_BARRIERS");
        done.add(id);if(!finished&&done.size()==expected.size()){finished=true;return new Transition("FINAL_COMMIT",epoch,null,UUID.randomUUID().toString(),tick);}return null;
    }
    public void checkDeadline(long now){if(deadline!=0&&now>=deadline&&!aborted){var missing=new HashSet<>(expected);missing.removeAll(releasing?acks:arrivals);throw new IllegalStateException("BARRIER_WALL_TIMEOUT: phase="+(releasing?"ack":"arrive")+" missing="+missing);}}
    public Set<ParticipantId> missingArrivals(){var missing=new HashSet<>(expected);missing.removeAll(arrivals);return Set.copyOf(missing);}
    public String rosterDigest(){return MultiplayerManifest.digest(expected.stream().map(p->p+"="+roster.get(p)).collect(java.util.stream.Collectors.joining("\n")).getBytes(StandardCharsets.UTF_8));}
    public Map<String,String> roster(){var result=new java.util.TreeMap<String,String>();roster.forEach((p,u)->result.put(p.toString(),u));return Map.copyOf(result);}
    public void abort(){aborted=true;}
    private void member(ParticipantId id){if(!expected.contains(id))throw new IllegalStateException("UNEXPECTED_PARTICIPANT: "+id);}
    private void active(){if(!started||aborted||finished)throw new IllegalStateException("SESSION_NOT_ACTIVE");}
}
