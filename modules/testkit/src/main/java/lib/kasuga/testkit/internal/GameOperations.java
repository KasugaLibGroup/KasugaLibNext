package lib.kasuga.testkit.internal;

import lib.kasuga.testkit.BlockDataSnapshot;
import lib.kasuga.testkit.BlockPos;
import lib.kasuga.testkit.EntityQuery;
import lib.kasuga.testkit.EntityRef;
import lib.kasuga.testkit.EvidenceRef;
import lib.kasuga.testkit.ExecutionEnvironment;
import lib.kasuga.testkit.ItemId;
import lib.kasuga.testkit.LogicalBinding;
import lib.kasuga.testkit.LogicalKey;
import lib.kasuga.testkit.MouseButton;
import lib.kasuga.testkit.PlayerRotation;
import lib.kasuga.testkit.PlayerSnapshot;
import lib.kasuga.testkit.SaveRef;
import lib.kasuga.testkit.ServerReadQuery;
import lib.kasuga.testkit.TestValue;
import lib.kasuga.testkit.Vec3;

import java.util.List;
import java.util.Optional;

/** Narrow game operations used by immutable public facades. */
public interface GameOperations {
    ExecutionEnvironment environment();
    SaveRef loadFromSave(SaveRef save);
    BlockDataSnapshot blockData(BlockPos pos, int timeoutTicks);
    <T extends TestValue> T serverRead(ServerReadQuery<T> query, int timeoutTicks);
    void serverTick(int timeoutTicks);
    List<EntityRef> entities(EntityQuery query, int timeoutTicks);
    Optional<EntityRef> nearest(String typeId, double radius, int timeoutTicks);
    void teleport(Vec3 pos, int timeoutTicks);
    void moveToward(Vec3 direction, int timeoutTicks);
    void stopMoving(int timeoutTicks);
    void lookAt(BlockPos pos, int timeoutTicks);
    void useItemOn(BlockPos pos, int timeoutTicks);
    void useItem(int timeoutTicks);
    void attack(EntityRef entity, int timeoutTicks);
    void breakBlock(BlockPos pos, int timeoutTicks);
    void interactEntity(EntityRef entity, int timeoutTicks);
    void jump(int timeoutTicks);
    void sneak(boolean enabled, int timeoutTicks);
    void sprint(boolean enabled, int timeoutTicks);
    void jumpRepeatedly(boolean enabled, int timeoutTicks);
    int getItem(ItemId item, int count, int timeoutTicks);
    void selectSlot(int index, int timeoutTicks);
    void drop(boolean wholeStack, int timeoutTicks);
    Vec3 selfPos(int timeoutTicks);
    Vec3 selfEyePos(int timeoutTicks);
    PlayerRotation selfRotation(int timeoutTicks);
    PlayerSnapshot selfSnapshot(int timeoutTicks);
    void tap(LogicalKey key, int timeoutTicks);
    void hold(LogicalKey key, int ticks, int timeoutTicks);
    void release(LogicalKey key, int timeoutTicks);
    void tap(LogicalBinding binding, int timeoutTicks);
    void hold(LogicalBinding binding, int ticks, int timeoutTicks);
    void release(LogicalBinding binding, int timeoutTicks);
    void click(MouseButton button, int timeoutTicks);
    void hold(MouseButton button, int ticks, int timeoutTicks);
    void release(MouseButton button, int timeoutTicks);
    void moveMouse(int dx, int dy, int timeoutTicks);
    EvidenceRef capture(String stepName);
}
