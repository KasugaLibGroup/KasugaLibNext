package cn.kycraft.lattice.rendering.output.mc;

import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Interaction;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

@Tag("minecraft-resource-integration")
class CameraBlockPickingTest {
    @BeforeAll static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    private static final class Grid implements BlockGetter {
        final Map<BlockPos, BlockState> blocks = new HashMap<>();
        int reads;
        @Override public BlockState getBlockState(BlockPos pos) {
            reads++;
            return blocks.getOrDefault(pos, Blocks.AIR.defaultBlockState());
        }
        @Override public BlockEntity getBlockEntity(BlockPos pos) { return null; }
        @Override public FluidState getFluidState(BlockPos pos) { return getBlockState(pos).getFluidState(); }
        @Override public int getMinBuildHeight() { return -64; }
        @Override public int getHeight() { return 384; }
    }

    private static CameraPicking down(Grid world, BlockPos floor, CameraRenderFilter filter) {
        var picking = new CameraPicking();
        var projection = new Matrix4f().perspective((float) Math.toRadians(40), 16f / 9, .05f, 128);
        var view = new Matrix4f().rotationX((float) Math.PI / 2);
        picking.capture(world, filter, 1f, Vec3.atCenterOf(floor).add(0, 27, 0), projection, view);
        projection.zero();
        view.zero(); // event matrices must be copied, never borrowed
        return picking;
    }

    @Test void filteredRoofDoesNotEatMineFloorClick() {
        var world = new Grid();
        var floor = new BlockPos(-2, 55, 14);
        var roof = floor.above(9);
        world.blocks.put(floor, Blocks.POLISHED_ANDESITE.defaultBlockState());
        world.blocks.put(roof, Blocks.GRASS_BLOCK.defaultBlockState());
        var raw = down(world, floor, CameraRenderFilter.ALL);
        var cut = down(world, floor, CameraRenderFilter.GOD_VIEW.withBlocks((x, y, z, state) -> y < 64));
        var hit = cut.pickBlock(480, 270, 960, 540);
        assertEquals(HitResult.Type.BLOCK, hit.getType());
        assertEquals(floor, hit.getBlockPos());
        assertEquals(Direction.UP, hit.getDirection());
        assertEquals(56, hit.getLocation().y, 1e-6);
        assertEquals(roof, raw.pickBlock(240, 135, 480, 270).getBlockPos());
    }

    @Test void shapeAndFluidSelectionMatchVanillaOutline() {
        var world = new Grid();
        var floor = new BlockPos(8, 55, -3);
        world.blocks.put(floor, Blocks.OAK_SLAB.defaultBlockState());
        world.blocks.put(floor.above(5), Blocks.WATER.defaultBlockState());
        var hit = down(world, floor, CameraRenderFilter.ALL).pickBlock(1, 1, 2, 2);
        assertEquals(floor, hit.getBlockPos());
        assertEquals(55.5, hit.getLocation().y, 1e-6);
    }

    @Test void unavailableAndHiddenViewsReturnRealMiss() {
        var world = new Grid();
        var floor = new BlockPos(-2, 55, 14);
        world.blocks.put(floor, Blocks.STONE.defaultBlockState());
        var hidden = down(world, floor, CameraRenderFilter.ALL.withBlocks((x, y, z, state) -> false));
        assertEquals(HitResult.Type.MISS, hidden.pickBlock(1, 1, 2, 2).getType());
        var pick = down(world, floor, CameraRenderFilter.ALL);
        assertEquals(HitResult.Type.MISS, pick.pickBlock(-1, 1, 2, 2).getType());
        pick.clear();
        assertEquals(HitResult.Type.MISS, pick.pickBlock(1, 1, 2, 2).getType());
        assertEquals(HitResult.Type.MISS, new CameraPicking().pickBlock(1, 1, 2, 2).getType());
    }

    @Test void worldBorderCoordinatesRetainSubBlockPrecision() {
        var world = new Grid();
        var floor = new BlockPos(29_999_981, 56, -29_999_981);
        world.blocks.put(floor, Blocks.STONE.defaultBlockState());
        var hit = down(world, floor, CameraRenderFilter.ALL).pickBlock(1, 1, 2, 2);
        assertEquals(floor, hit.getBlockPos());
        assertEquals(floor.getX() + .5, hit.getLocation().x, 1e-6);
        assertEquals(floor.getZ() + .5, hit.getLocation().z, 1e-6);
    }

    @Test void captureIsIdleAndOnlyIntentionalQueriesYieldPayloads() {
        var grid = new Grid();
        var floor = new BlockPos(-2, 55, 14);
        grid.blocks.put(floor, Blocks.STONE.defaultBlockState());
        var picker = down(grid, floor, CameraRenderFilter.ALL);
        var player = new Vec3(-25, 63, 9);
        assertTrue(picker.pick(-1, 1, 2, 2, player).isEmpty());
        assertEquals(0, grid.reads);
        var result = picker.pick(1, 1, 2, 2, player).orElseThrow();
        assertTrue(grid.reads > 0);
        assertTrue(result.isHit());
        assertEquals(HitResult.Type.BLOCK, result.hitResult().getType());
        assertEquals(floor, result.blockPos());
        assertEquals(Blocks.STONE, result.blockHolder().orElseThrow().value());
        assertEquals(result.blockHolder().get(), result.holder().orElseThrow());
        assertTrue(result.entityHolder().isEmpty());
        assertEquals(82.45, result.rayStart().y, 1e-5);
        assertEquals(-45.5, result.rayEnd().y, .02);
        assertEquals(result.location().subtract(player), result.playerCameraOffset());

        grid.blocks.clear();
        var miss = picker.pick(1, 1, 2, 2, player).orElseThrow();
        assertFalse(miss.isHit());
        assertTrue(miss.holder().isEmpty());
        assertEquals(miss.rayEnd(), miss.location());
        assertEquals(BlockPos.containing(miss.location()), miss.blockPos());
    }

    @Test void eventPositionDoesNotAliasMutableVoxelTraversal() {
        var cell = new BlockPos.MutableBlockPos(2, 6, 4);
        var grid = new Grid();
        grid.blocks.put(cell.immutable(), Blocks.STONE.defaultBlockState());
        var raw = new BlockHitResult(new Vec3(2.5, 7, 4.5), Direction.UP, cell, false);
        var result = new GodViewPickResult(raw, new Vec3(2.5, 10, 4.5), Vec3.ZERO, Vec3.ZERO, grid);
        cell.set(0, 0, 0);
        assertSame(raw, result.hitResult());
        assertEquals(new BlockPos(2, 6, 4), result.blockPos());
        assertFalse(result.blockPos() instanceof BlockPos.MutableBlockPos);
    }

    @Test void entityHolderKeepsTheSelectedInstanceAndRegistryType() {
        var entity = new Interaction(EntityType.INTERACTION, null);
        var point = new Vec3(-1.1, 7.2, 4.3);
        var raw = new EntityHitResult(entity, point);
        var result = new GodViewPickResult(raw, new Vec3(-1.1, 12, 4.3), Vec3.ZERO, Vec3.ZERO, new Grid());
        assertTrue(result.isHit());
        assertEquals(new BlockPos(-2, 7, 4), result.blockPos());
        assertTrue(result.blockHolder().isEmpty());
        assertSame(entity, result.holder().orElseThrow().value());
        assertSame(entity, result.entityHolder().orElseThrow().value());
        assertSame(EntityType.INTERACTION, result.entityTypeHolder().orElseThrow().value());
        assertTrue(result.entityTypeHolder().orElseThrow().unwrapKey().isPresent());
    }
}
