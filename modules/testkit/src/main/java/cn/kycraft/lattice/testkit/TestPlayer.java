package cn.kycraft.lattice.testkit;

import cn.kycraft.lattice.testkit.internal.GameOperations;
import java.util.Objects;

/** Provides managed actions and immutable state reads for the current player. */
public final class TestPlayer {
    private final TestContext context;
    private final ParticipantContext participantContext;
    private final GameOperations operations;
    TestPlayer(TestContext context, GameOperations operations) { this.context = Objects.requireNonNull(context);this.participantContext=null; this.operations = Objects.requireNonNull(operations); }
    TestPlayer(ParticipantContext context,GameOperations operations){this.context=null;this.participantContext=Objects.requireNonNull(context);this.operations=Objects.requireNonNull(operations);}
    private int budget(TestCapability... capabilities) {
        if(participantContext!=null){
            if(participantContext.participant().role()==ParticipantRole.SERVER)participantContext.require(ParticipantCapability.SERVER_FIXTURE_CONTROL,ParticipantCapability.WORLD_TICK);
            else participantContext.require(ParticipantCapability.PLAYER_STATE,ParticipantCapability.CLIENT_INPUT,ParticipantCapability.WORLD_TICK);
            return 80;
        }
        context.capabilityGuard().require(capabilities); context.ensureOpen();
        if (context.currentStepId() == null) throw new TestFailure(context.testId(), null, null, null, null, "ACTION_REQUIRES_STEP");
        return context.currentStepTimeoutTicks(); }
    @RequiresCapability({TestCapability.PLAYER_MOVEMENT, TestCapability.WORLD_TICK}) public void teleportTo(Vec3 pos) { operations.teleport(Objects.requireNonNull(pos), budget(TestCapability.PLAYER_MOVEMENT, TestCapability.WORLD_TICK)); }
    @RequiresCapability({TestCapability.WORLD_TICK, TestCapability.PLAYER_STATE, TestCapability.CLIENT_INPUT}) public void moveToward(Vec3 direction) { operations.moveToward(Objects.requireNonNull(direction), budget(TestCapability.WORLD_TICK, TestCapability.PLAYER_STATE, TestCapability.CLIENT_INPUT)); }
    @RequiresCapability({TestCapability.PLAYER_STATE, TestCapability.CLIENT_INPUT}) public void stopMoving() { operations.stopMoving(budget(TestCapability.PLAYER_STATE, TestCapability.CLIENT_INPUT)); }
    @RequiresCapability(TestCapability.PLAYER_STATE) public void lookAt(BlockPos pos) { operations.lookAt(Objects.requireNonNull(pos), budget(TestCapability.PLAYER_STATE)); }
    @RequiresCapability(TestCapability.SERVER_INTERACTION) public void useItemOn(BlockPos pos) { operations.useItemOn(Objects.requireNonNull(pos), budget(TestCapability.SERVER_INTERACTION)); }
    @RequiresCapability(TestCapability.SERVER_INTERACTION) public void useItem() { operations.useItem(budget(TestCapability.SERVER_INTERACTION)); }
    @RequiresCapability(TestCapability.SERVER_INTERACTION) public void attack(EntityRef entity) { operations.attack(Objects.requireNonNull(entity), budget(TestCapability.SERVER_INTERACTION)); }
    @RequiresCapability(TestCapability.SERVER_INTERACTION) public void breakBlock(BlockPos pos) { operations.breakBlock(Objects.requireNonNull(pos), budget(TestCapability.SERVER_INTERACTION)); }
    @RequiresCapability(TestCapability.SERVER_INTERACTION) public void interactEntity(EntityRef entity) { operations.interactEntity(Objects.requireNonNull(entity), budget(TestCapability.SERVER_INTERACTION)); }
    @RequiresCapability({TestCapability.WORLD_TICK, TestCapability.PLAYER_STATE, TestCapability.CLIENT_INPUT}) public void jump() { operations.jump(budget(TestCapability.WORLD_TICK, TestCapability.PLAYER_STATE, TestCapability.CLIENT_INPUT)); }
    @RequiresCapability({TestCapability.PLAYER_STATE, TestCapability.CLIENT_INPUT}) public void sneak(boolean enabled) { operations.sneak(enabled, budget(TestCapability.PLAYER_STATE, TestCapability.CLIENT_INPUT)); }
    @RequiresCapability({TestCapability.PLAYER_STATE, TestCapability.CLIENT_INPUT}) public void sprint(boolean enabled) { operations.sprint(enabled, budget(TestCapability.PLAYER_STATE, TestCapability.CLIENT_INPUT)); }
    @RequiresCapability({TestCapability.WORLD_TICK, TestCapability.PLAYER_STATE, TestCapability.CLIENT_INPUT}) public void jumpRepeatedly(boolean enabled) { operations.jumpRepeatedly(enabled, budget(TestCapability.WORLD_TICK, TestCapability.PLAYER_STATE, TestCapability.CLIENT_INPUT)); }
    @RequiresCapability(TestCapability.PLAYER_STATE) public int getItem(ItemId item, int count) { return operations.getItem(Objects.requireNonNull(item), count, budget(TestCapability.PLAYER_STATE)); }
    @RequiresCapability(TestCapability.PLAYER_STATE) public void selectSlot(int index) { operations.selectSlot(index, budget(TestCapability.PLAYER_STATE)); }
    @RequiresCapability(TestCapability.SERVER_INTERACTION) public void drop(boolean wholeStack) { operations.drop(wholeStack, budget(TestCapability.SERVER_INTERACTION)); }
    @RequiresCapability(TestCapability.PLAYER_STATE) public Vec3 selfPos() { return operations.selfPos(budget(TestCapability.PLAYER_STATE)); }
    @RequiresCapability(TestCapability.PLAYER_STATE) public Vec3 selfEyePos() { return operations.selfEyePos(budget(TestCapability.PLAYER_STATE)); }
    @RequiresCapability(TestCapability.PLAYER_STATE) public PlayerRotation selfRotation() { return operations.selfRotation(budget(TestCapability.PLAYER_STATE)); }
    @RequiresCapability(TestCapability.PLAYER_STATE) public PlayerSnapshot selfSnapshot() { return operations.selfSnapshot(budget(TestCapability.PLAYER_STATE)); }
}
