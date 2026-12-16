package cn.kycraft.lattice.testkit;

import java.util.List;
import java.util.Map;

/** Carries the final local sample and exact tick budget when a condition did not stabilize. */
public final class ClientObservationTimeout extends RuntimeException implements TestValue {
    private final ParticipantId source;
    private final TestValue last;
    private final long lastTick;
    private final int waited,budget,stable,consecutive;
    private final String reason;
    public ClientObservationTimeout(ParticipantId source,TestValue last,long lastTick,int waited,int budget,int stable,int consecutive,String reason){
        super("CLIENT_OBSERVATION_TIMEOUT source="+source+" worldKind=client lastTick="+lastTick+" waitedTicks="+waited+" budgetTicks="+budget+" stableTicks="+stable+" consecutive="+consecutive+" reason="+reason+" lastObserved="+(last==null?null:last.toJsonValue()));
        this.source=source;this.last=last;this.lastTick=lastTick;this.waited=waited;this.budget=budget;this.stable=stable;this.consecutive=consecutive;this.reason=reason;
    }
    public TestValue lastObserved(){return last;}
    public long lastTick(){return lastTick;}
    public int waitedTicks(){return waited;}
    public int budgetTicks(){return budget;}
    public int stableTicks(){return stable;}
    @Override public Object toJsonValue(){var out=new java.util.LinkedHashMap<String,Object>();out.put("sourceParticipant",source.toString());out.put("worldKind","client");out.put("lastObserved",last==null?null:last.toJsonValue());out.put("lastTick",lastTick);out.put("waitedTicks",waited);out.put("budgetTicks",budget);out.put("stableTicks",stable);out.put("consecutiveTicks",consecutive);out.put("reason",reason);return out;}
}
