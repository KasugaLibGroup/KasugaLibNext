package cn.kycraft.lattice.rendering.output.mc;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.EntityGetter;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;

import java.util.Optional;

/** Camera-local state. Capture copies two matrices but performs no raycast or entity bounds work. */
final class CameraPicking implements BlockGetter {
    private final Matrix4f projection = new Matrix4f();
    private final Matrix4f modelView = new Matrix4f();
    private Vec3 eye;
    private BlockGetter world;
    private CameraRenderFilter filter;
    private float partialTick;
    CameraEntityPickRule rule = CameraEntityPickRule.EXACT;

    void clear() { world = null; filter = null; }
    boolean ready() { return world != null; }

    void capture(BlockGetter world, CameraRenderFilter filter, float partialTick, Vec3 eye,
                 Matrix4fc projection, Matrix4fc modelView) {
        this.projection.set(projection);
        this.modelView.set(modelView);
        this.eye = eye;
        this.world = world;
        this.filter = filter;
        this.partialTick = partialTick;
    }

    static BlockHitResult miss() {
        return BlockHitResult.miss(Vec3.ZERO, Direction.UP, BlockPos.ZERO);
    }

    private ClipContext ray(double x, double y, double width, double height) {
        if (!ready()) return null;
        var ray = CameraPickRay.unproject(projection, modelView, x, y, width, height);
        if (ray == null) return null;
        var start = ray.start();
        var end = ray.end();
        return new ClipContext(eye.add(start.x, start.y, start.z), eye.add(end.x, end.y, end.z),
                ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, CollisionContext.empty());
    }

    BlockHitResult pickBlock(double x, double y, double width, double height) {
        var ray = ray(x, y, width, height);
        return ray == null ? miss() : clip(ray);
    }

    Optional<GodViewPickResult> pick(double x, double y, double width, double height, Vec3 playerCamera) {
        var ray = ray(x, y, width, height);
        if (ray == null) return Optional.empty();
        var block = clip(ray);
        var start = ray.getFrom();
        var end = ray.getTo();
        var entity = world instanceof EntityGetter level
                ? CameraEntityPicking.pick(level, filter.entities(), rule, partialTick, start, end, block) : null;
        return Optional.of(new GodViewPickResult(entity == null ? block : entity, start, end, playerCamera, this));
    }

    VoxelShape outline(BlockPos pos) {
        return getBlockState(pos).getShape(this, pos, CollisionContext.empty());
    }

    // The native BlockGetter.clip keeps shape and face overrides. A shape querying its neighbours
    // must also see filtered air, not the original roof or hidden logs.
    @Override public BlockState getBlockState(BlockPos pos) {
        var state = world.getBlockState(pos);
        return state.isAir() || filter.blocks().test(pos.getX(), pos.getY(), pos.getZ(), state)
                ? state : Blocks.AIR.defaultBlockState();
    }

    @Override public BlockEntity getBlockEntity(BlockPos pos) {
        return getBlockState(pos).isAir() ? null : world.getBlockEntity(pos);
    }

    @Override public FluidState getFluidState(BlockPos pos) { return getBlockState(pos).getFluidState(); }
    @Override public int getHeight() { return world.getHeight(); }
    @Override public int getMinBuildHeight() { return world.getMinBuildHeight(); }
}
