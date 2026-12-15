package lib.kasuga.testkit.internal.multiplayer;
import lib.kasuga.testkit.*;
import java.util.UUID;
import java.util.function.Predicate;
/** Neutral observation seam; client-side adapters alone sample Minecraft objects. */
public interface ObservationOperations {
    UUID playerUuid(ParticipantId participant);
    ClientBlockSnapshot block(BlockPos position);
    ClientPlayerSnapshot player(UUID uuid);
    ClientBlockSnapshot awaitBlock(BlockPos position,Predicate<ClientBlockSnapshot> condition,int budget,int stable);
    ClientPlayerSnapshot awaitPlayer(UUID uuid,Predicate<ClientPlayerSnapshot> condition,int budget,int stable);
}
