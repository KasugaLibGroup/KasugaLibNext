package cn.kycraft.lattice.testkit;

import java.util.Objects;
import java.util.function.Predicate;
import cn.kycraft.lattice.testkit.internal.multiplayer.ObservationOperations;

/** Conditional observations of this JVM's ClientLevel; never queries the server. */
public final class TestClientWorld {
    private final ParticipantContext context;
    private final ObservationOperations operations;
    TestClientWorld(ParticipantContext context,ObservationOperations operations){this.context=context;this.operations=operations;}
    private void guard(){context.requireClientObservation();}
    public ClientBlockSnapshot block(BlockPos position){guard();return operations.block(Objects.requireNonNull(position));}
    public ClientBlockSnapshot awaitBlock(BlockPos position,Predicate<ClientBlockSnapshot> condition,int tickBudget,int stableTicks){guard();return operations.awaitBlock(Objects.requireNonNull(position),Objects.requireNonNull(condition),tickBudget,stableTicks);}
    public ClientBlockSnapshot awaitBlock(BlockPos position,Predicate<ClientBlockSnapshot> condition,int tickBudget){return awaitBlock(position,condition,tickBudget,3);}
    public TestClientPlayerObserver player(ParticipantId participant){guard();context.requirePlayerParticipant(participant);return new TestClientPlayerObserver(context,operations,operations.playerUuid(participant));}
    public TestClientPlayerObserver player(EntityRef entity){guard();Objects.requireNonNull(entity);if(!entity.typeId().equals("minecraft:player"))throw new IllegalArgumentException("PLAYER_ENTITY_REF_REQUIRED");return new TestClientPlayerObserver(context,operations,entity.uuid());}
}
