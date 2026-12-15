package cn.kycraft.lattice.testkit.internal.multiplayer;
import cn.kycraft.lattice.testkit.*;
import java.util.Optional;
import java.util.UUID;
/** Invoked only on the owning participant's Post tick. */
interface FacadeGameBackend {
    Object playerAction(ParticipantId target,String operation,Object[] arguments)throws Exception;
    default boolean actionComplete(ParticipantId target,String operation){return true;}
    default Optional<ClientBlockSnapshot> block(BlockPos position,long tick){throw new IllegalStateException("ROLE_API_NOT_AVAILABLE: clientWorld on server");}
    default Optional<ClientPlayerSnapshot> player(UUID uuid,long tick){throw new IllegalStateException("ROLE_API_NOT_AVAILABLE: clientWorld on server");}
    default void tick(boolean release){}
}
