package lib.kasuga.testkit.internal.multiplayer;
import lib.kasuga.testkit.*;
import lib.kasuga.testkit.internal.GameOperations;
import java.util.Set;
/** Runtime-owned bindings without Level/Entity/ItemStack types. */
public interface ParticipantAccess {
    Set<ParticipantId> participants();
    GameOperations player(ParticipantId target);
    ObservationOperations observations();
}
