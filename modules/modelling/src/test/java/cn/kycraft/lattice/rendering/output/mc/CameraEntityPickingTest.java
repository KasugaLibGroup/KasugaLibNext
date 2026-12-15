package cn.kycraft.lattice.rendering.output.mc;

import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Interaction;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.EntityGetter;
import net.minecraft.world.level.entity.EntityTypeTest;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.function.Predicate;

import static org.junit.jupiter.api.Assertions.*;

@Tag("minecraft-resource-integration")
class CameraEntityPickingTest {
    private static final Vec3 START = new Vec3(0, 10, 0);
    private static final Vec3 END = new Vec3(0, -10, 0);
    private static final CameraRenderFilter.EntityRule ALL = CameraRenderFilter.EntityRule.ALL;

    @BeforeAll static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    private record Scene(List<Entity> entities) implements EntityGetter {
        @Override public List<Entity> getEntities(Entity except, AABB bounds, Predicate<? super Entity> predicate) {
            return entities.stream().filter(e -> e != except && e.getBoundingBox().intersects(bounds))
                    .filter(predicate).toList();
        }
        @Override public <T extends Entity> List<T> getEntities(EntityTypeTest<Entity, T> type, AABB bounds,
                                                               Predicate<? super T> predicate) {
            throw new AssertionError();
        }
        @Override public List<Player> players() { throw new AssertionError(); }
    }

    private static Interaction target(double x, double y) {
        var entity = new Interaction(EntityType.INTERACTION, null);
        entity.setPos(x, y, 0);
        entity.setOldPosAndRot();
        return entity;
    }

    private static EntityHitResult pick(CameraEntityPickRule rule, Entity... entities) {
        return CameraEntityPicking.pick(new Scene(List.of(entities)), ALL, rule, 1, START, END,
                BlockHitResult.miss(END, Direction.UP, BlockPos.containing(END)));
    }

    @Test void assistChangesOnlyThisQueryAndReportsThePointOnTheRay() {
        var target = target(.7, 4);
        var original = target.getBoundingBox();
        assertNull(pick(CameraEntityPickRule.EXACT, target));
        var hit = pick((entity, distance) -> {
            assertSame(target, entity);
            assertEquals(START.distanceTo(target.position()), distance);
            return .25;
        }, target);
        assertSame(target, hit.getEntity());
        assertEquals(new Vec3(0, 5.25, 0), hit.getLocation());
        assertSame(original, target.getBoundingBox());
        assertNull(pick(CameraEntityPickRule.EXACT, target));
    }

    @Test void nearestDirectHitWinsBeforeLargerTolerancesAndTiesAreStable() {
        var nearMiss = target(.65, 8);
        var direct = target(0, 4);
        var tied = target(.2, 4);
        var far = target(0, 1);
        var rule = CameraEntityPickRule.fixed(.5);
        assertSame(direct, pick(rule, nearMiss, far, tied, direct).getEntity());
        assertSame(direct, pick(rule, direct, far, tied, nearMiss).getEntity());
        assertEquals(5, pick(rule, direct).getLocation().y, 1e-6);
        assertEquals(START, pick(rule, target(0, 9.5)).getLocation());
    }

    @Test void paddingCannotReachThroughAFloorOrStealATieFromABlock() {
        var floor = new BlockHitResult(new Vec3(0, 5, 0), Direction.UP, new BlockPos(0, 4, 0), false);
        var scene = new Scene(List.of(target(0, 4), target(0, 3), target(.8, 3.8)));
        assertNull(CameraEntityPicking.pick(scene, ALL, CameraEntityPickRule.fixed(3), 1, START, END, floor));
        assertNull(pick(CameraEntityPickRule.fixed(2), target(.75, 10.5)));
    }

    @Test void obliqueToleranceDoesNotReachPastTheFirstFace() {
        // The real box projects into the visible depth interval but is entirely below the floor.
        var floor = new BlockHitResult(new Vec3(5, 5, 0), Direction.UP, new BlockPos(5, 4, 0), false);
        var end = new Vec3(10, 0, 0);
        var scene = new Scene(List.of(target(4, 3.8)));
        var assist = CameraEntityPickRule.fixed(1);
        assertNull(CameraEntityPicking.pick(scene, ALL, assist, 1, START, end, floor));
        var air = BlockHitResult.miss(end, Direction.UP, BlockPos.containing(end));
        assertNotNull(CameraEntityPicking.pick(scene, ALL, assist, 1, START, end, air));
    }

    @Test void visibilityAndPickingUseTheSameInterpolatedPosition() {
        var moving = target(-1, 4);
        moving.setPos(1, 4, 0);
        var scene = new Scene(List.of(moving));
        var miss = BlockHitResult.miss(END, Direction.UP, BlockPos.containing(END));
        var hit = CameraEntityPicking.pick(scene, (x, y, z, e) -> x == 0 && y == 4 && z == 0,
                CameraEntityPickRule.EXACT, .5f, START, END, miss);
        assertSame(moving, hit.getEntity());
        assertNull(CameraEntityPicking.pick(scene, ALL, CameraEntityPickRule.EXACT, 1, START, END, miss));
    }

    @Test void hiddenAndOutOfBoundsEntitiesNeverRunTheRule() {
        var hidden = target(.8, 5);
        var scene = new Scene(List.of(hidden, target(100, 5), target(0, -8)));
        var floor = new BlockHitResult(new Vec3(0, 4, 0), Direction.UP, new BlockPos(0, 3, 0), false);
        assertNull(CameraEntityPicking.pick(scene, (x, y, z, e) -> {
            assertSame(hidden, e);
            return false;
        }, (e, d) -> fail("Hidden entity"), 1, START, END, floor));
    }

    @Test void invalidRulesCannotSelectDistantEntities() {
        assertSame(CameraEntityPickRule.EXACT, CameraEntityPickRule.fixed(0));
        for (double value : new double[]{-1, Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY}) {
            assertThrows(IllegalArgumentException.class, () -> CameraEntityPickRule.fixed(value));
            assertNull(pick((e, d) -> value, target(.8, 5)));
        }
        assertThrows(IllegalArgumentException.class, () -> CameraEntityPickRule.fixed(5));
        assertNull(pick((e, d) -> 100, target(5, 5)));
        assertNotNull(pick((e, d) -> 100, target(4.25, 5)));
    }
}
