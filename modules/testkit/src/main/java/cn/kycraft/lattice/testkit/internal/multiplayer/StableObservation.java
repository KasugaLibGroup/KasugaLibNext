package cn.kycraft.lattice.testkit.internal.multiplayer;
import cn.kycraft.lattice.testkit.*;
import java.util.*;
import java.util.function.*;
/** Distinct consecutive client ticks and equal state, not equal timestamps. */
public final class StableObservation<T extends TestValue> {
    private final ParticipantId source;
    private final int budget,required;
    private final Predicate<T> predicate;
    private final Function<T,Object> state;
    private final List<T> samples=new ArrayList<>();
    private long start=-1,lastTick=-1;
    private T last;
    private Object previous;
    private int consecutive;
    public StableObservation(ParticipantId source,int budget,int required,Predicate<T> predicate,Function<T,Object> state){
        if(required<2||budget<required)throw new IllegalArgumentException("OBSERVATION_BUDGET: budget must cover at least two stable ticks");
        this.source=source;this.budget=budget;this.required=required;this.predicate=Objects.requireNonNull(predicate);this.state=Objects.requireNonNull(state);
    }
    public synchronized Optional<T> sample(long tick,Optional<T> sample){
        if(tick<=lastTick)return Optional.empty();
        if(start<0)start=tick-1;
        boolean consecutiveTick=lastTick<0||tick==lastTick+1;
        lastTick=tick;last=sample.orElse(null);
        if(last!=null&&predicate.test(last)){
            Object current=state.apply(last);
            if(consecutiveTick&&Objects.equals(current,previous))consecutive++;else{consecutive=1;samples.clear();}
            previous=current;samples.add(last);
            if(consecutive>=required)return Optional.of(last);
        }else{consecutive=0;previous=null;samples.clear();}
        if(tick-start>=budget)throw timeout("tick_budget_exhausted");
        return Optional.empty();
    }
    public synchronized ClientObservationTimeout timeout(String reason){return new ClientObservationTimeout(source,last,lastTick,start<0?0:(int)(lastTick-start),budget,required,consecutive,reason);}
    public synchronized List<T> stableSamples(){return List.copyOf(samples);}
    public synchronized int waitedTicks(){return start<0?0:(int)(lastTick-start);}
}
