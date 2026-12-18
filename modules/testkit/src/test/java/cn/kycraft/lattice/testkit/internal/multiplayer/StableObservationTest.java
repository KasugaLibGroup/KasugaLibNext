package cn.kycraft.lattice.testkit.internal.multiplayer;

import cn.kycraft.lattice.testkit.*;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class StableObservationTest {
    private ClientBlockSnapshot block(String id,long tick){return new ClientBlockSnapshot(new BlockPos(0,1,0),id,Map.of(),ParticipantId.client(1),"minecraft:overworld",tick);}
    private StableObservation<ClientBlockSnapshot> condition(int budget){return new StableObservation<>(ParticipantId.client(1),budget,3,s->s.blockId().equals("minecraft:stone"),ClientBlockSnapshot::stableValue);}
    @Test void aSingleMatchDoesNotPassAndAnInterveningMissResetsStability(){
        var c=condition(10);
        assertTrue(c.sample(1,Optional.of(block("minecraft:stone",1))).isEmpty());
        assertTrue(c.sample(2,Optional.of(block("minecraft:air",2))).isEmpty());
        assertTrue(c.sample(3,Optional.of(block("minecraft:stone",3))).isEmpty());
        assertTrue(c.sample(4,Optional.of(block("minecraft:stone",4))).isEmpty());
        assertEquals("minecraft:stone",c.sample(5,Optional.of(block("minecraft:stone",5))).orElseThrow().blockId());
        assertEquals(List.of(3L,4L,5L),c.stableSamples().stream().map(ClientBlockSnapshot::sampleTick).toList());
    }
    @Test void exhaustedBudgetCarriesTheLastClientSampleAndTick(){
        var c=condition(4);
        for(int i=100;i<103;i++)assertTrue(c.sample(i,Optional.of(block("minecraft:air",i))).isEmpty());
        var failure=assertThrows(ClientObservationTimeout.class,()->c.sample(103,Optional.of(block("minecraft:air",103))));
        assertEquals(4,failure.budgetTicks());assertEquals(4,failure.waitedTicks());assertEquals(103,failure.lastTick());
        assertEquals("minecraft:air",((ClientBlockSnapshot)failure.lastObserved()).blockId());
        assertTrue(failure.getMessage().contains("source=client:1 worldKind=client"));
        assertTrue(failure.getMessage().contains("budgetTicks=4"));
    }
    @Test void matchingButChangingStateIsNotStable(){
        var c=condition(4);
        for(int i=1;i<4;i++)assertTrue(c.sample(i,Optional.of(new ClientBlockSnapshot(new BlockPos(0,1,0),"minecraft:stone",Map.of("value",""+i),ParticipantId.client(1),"minecraft:overworld",i))).isEmpty());
        assertThrows(ClientObservationTimeout.class,()->c.sample(4,Optional.of(new ClientBlockSnapshot(new BlockPos(0,1,0),"minecraft:stone",Map.of("value","4"),ParticipantId.client(1),"minecraft:overworld",4))));
    }
    @Test void duplicateTicksAndSkippedTicksCannotFabricateConsecutiveSamples(){
        var c=condition(8);
        c.sample(1,Optional.of(block("minecraft:stone",1)));
        assertTrue(c.sample(1,Optional.of(block("minecraft:stone",1))).isEmpty());
        assertTrue(c.sample(1,Optional.of(block("minecraft:stone",1))).isEmpty());
        assertTrue(c.sample(3,Optional.of(block("minecraft:stone",3))).isEmpty());
        assertTrue(c.sample(4,Optional.of(block("minecraft:stone",4))).isEmpty());
        assertTrue(c.sample(5,Optional.of(block("minecraft:stone",5))).isPresent());
    }
    @Test void callersCannotOptOutOfStabilityOrRequestAnInsufficientBudget(){
        assertThrows(IllegalArgumentException.class,()->new StableObservation<>(ParticipantId.client(1),10,1,s->true,ClientBlockSnapshot::stableValue));
        assertThrows(IllegalArgumentException.class,()->condition(2));
    }
}
