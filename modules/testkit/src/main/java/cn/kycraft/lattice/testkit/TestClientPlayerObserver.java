package cn.kycraft.lattice.testkit;

import java.util.Objects;
import java.util.UUID;
import java.util.function.Predicate;
import cn.kycraft.lattice.testkit.internal.multiplayer.ObservationOperations;

/** Observes a roster player by UUID in this client's own world. */
public final class TestClientPlayerObserver {
    private final ParticipantContext context;
    private final ObservationOperations operations;
    private final UUID uuid;
    TestClientPlayerObserver(ParticipantContext context,ObservationOperations operations,UUID uuid){this.context=context;this.operations=operations;this.uuid=uuid;}
    public UUID uuid(){return uuid;}
    public ClientPlayerSnapshot snapshot(){context.requireClientObservation();return operations.player(uuid);}
    public EntityRef entityRef(){return snapshot().entityRef();}
    public ClientPlayerSnapshot await(Predicate<ClientPlayerSnapshot> condition,int tickBudget,int stableTicks){context.requireClientObservation();return operations.awaitPlayer(uuid,Objects.requireNonNull(condition),tickBudget,stableTicks);}
    public ClientPlayerSnapshot await(Predicate<ClientPlayerSnapshot> condition,int tickBudget){return await(condition,tickBudget,3);}
}
