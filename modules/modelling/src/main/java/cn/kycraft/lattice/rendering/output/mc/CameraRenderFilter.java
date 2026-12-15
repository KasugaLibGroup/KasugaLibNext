package cn.kycraft.lattice.rendering.output.mc;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;

import java.util.Objects;

/** Visibility rules for a detached camera. A rule returns true for content that may be drawn. */
public record CameraRenderFilter(BlockRule blocks, EntityRule entities, PositionRule particles, boolean hideTrees) {
    public static final CameraRenderFilter ALL = new CameraRenderFilter(BlockRule.ALL, EntityRule.ALL, PositionRule.ALL);

    /** Hide non-persistent tree foliage and its connected logs in the camera's chunk snapshots. */
    public static final CameraRenderFilter GOD_VIEW = new CameraRenderFilter(
            BlockRule.ALL, EntityRule.ALL, PositionRule.ALL, true);

    public CameraRenderFilter(BlockRule blocks, EntityRule entities, PositionRule particles) {
        this(blocks, entities, particles, false);
    }

    public CameraRenderFilter {
        Objects.requireNonNull(blocks, "blocks");
        Objects.requireNonNull(entities, "entities");
        Objects.requireNonNull(particles, "particles");
    }

    public CameraRenderFilter withBlocks(BlockRule rule) { return new CameraRenderFilter(rule, entities, particles, hideTrees); }
    public CameraRenderFilter withEntities(EntityRule rule) { return new CameraRenderFilter(blocks, rule, particles, hideTrees); }
    public CameraRenderFilter withParticles(PositionRule rule) { return new CameraRenderFilter(blocks, entities, rule, hideTrees); }

    /** Sets or replaces the block bounds, with an inclusive minimum and exclusive maximum in world coordinates. */
    public CameraRenderFilter withBlockBounds(AABB bounds) {
        return withBlocks(new BoundedBlocks(bounds, unboundedRule(blocks)));
    }

    static BlockRule unboundedRule(BlockRule rule) {
        return rule instanceof BoundedBlocks bounded ? bounded.rule() : rule;
    }

    static AABB blockBounds(BlockRule rule) {
        return rule instanceof BoundedBlocks bounded ? bounded.bounds() : null;
    }

    private record BoundedBlocks(AABB bounds, BlockRule rule) implements BlockRule {
        BoundedBlocks {
            Objects.requireNonNull(bounds, "bounds");
            if (bounds.hasNaN()) throw new IllegalArgumentException("Camera block bounds contain NaN");
        }

        @Override
        public boolean test(int x, int y, int z, BlockState state) {
            return bounds.contains(x, y, z) && rule.test(x, y, z, state);
        }
    }

    @FunctionalInterface
    public interface BlockRule {
        BlockRule ALL = (x, y, z, state) -> true;

        /** Runs on chunk build workers, including for neighboring blocks. Use an immutable, thread-safe rule. */
        boolean test(int x, int y, int z, BlockState state);
    }

    @FunctionalInterface
    public interface EntityRule {
        EntityRule ALL = (x, y, z, entity) -> true;

        /** Runs on the render thread with the entity's interpolated world position. */
        boolean test(double x, double y, double z, Entity entity);
    }

    @FunctionalInterface
    public interface PositionRule {
        PositionRule ALL = (x, y, z) -> true;

        /** Runs on the render thread with the particle's world position. */
        boolean test(double x, double y, double z);
    }
}
