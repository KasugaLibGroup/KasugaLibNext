package cn.kycraft.lattice.testkit.internal.multiplayer;
import cn.kycraft.lattice.testkit.*;
import cn.kycraft.lattice.testkit.internal.GameOperations;
import java.util.Set;
/** Runtime-owned bindings without Level/Entity/ItemStack types. */
public interface ParticipantAccess {
    Set<ParticipantId> participants();
    GameOperations player(ParticipantId target);
    ObservationOperations observations();
}
