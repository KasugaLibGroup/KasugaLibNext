package cn.kycraft.lattice.rendering.output.mc;

import net.minecraft.core.Direction;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.EntityGetter;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/** On-demand targeting against a detached world's existing entity index. */
final class CameraEntityPicking {
    // The index stores current boxes, whereas the renderer interpolates from the last tick.
    private static final double MOTION_MARGIN = 2;

    static EntityHitResult pick(EntityGetter level, CameraRenderFilter.EntityRule visible, CameraEntityPickRule rule,
                                float partialTick, Vec3 start, Vec3 end, BlockHitResult block) {
        Vec3 limit = block.getType() == HitResult.Type.BLOCK ? block.getLocation() : end;
        double limitSq = start.distanceToSqr(limit);
        double padding = rule == CameraEntityPickRule.EXACT ? 0 : CameraEntityPickRule.MAX_INFLATION;
        var bounds = new AABB(start, limit).inflate(MOTION_MARGIN + padding);
        var candidates = level.getEntities((Entity) null, bounds,
                e -> !e.isRemoved() && !e.isSpectator() && e.isPickable());

        EntityHitResult best = null;
        boolean bestExact = false;
        double bestSq = limitSq;
        for (var entity : candidates) {
            var pos = entity.getPosition(partialTick);
            if (!visible.test(pos.x, pos.y, pos.z, entity)) continue;
            var box = entity.getBoundingBox();
            if (!pos.equals(entity.position())) box = box.move(pos.subtract(entity.position()));

            // An actual hit behind a wall must not be rescued by padding extending through it.
            var point = intersect(box, start, end);
            boolean exact = point != null;
            if (!exact) {
                if (bestExact || padding == 0 || behindBlockFace(box, block)
                        || !overlapsDepth(box, start, limit)) continue;
                double margin = rule.inflation(entity, start.distanceTo(pos));
                if (!(margin > 0) || !Double.isFinite(margin)) continue;
                point = intersect(box.inflate(Math.min(margin, padding)), start, limit);
                if (point == null) continue;
            }

            double distanceSq = start.distanceToSqr(point);
            if (distanceSq >= limitSq) continue;
            // A direct hit always beats a near miss. Resolve identical depths independently of index order.
            if (best != null && exact == bestExact && (distanceSq > bestSq
                    || (distanceSq == bestSq && entity.getId() >= best.getEntity().getId()))) continue;
            best = new EntityHitResult(entity, point);
            bestExact = exact;
            bestSq = distanceSq;
        }
        return best;
    }

    private static Vec3 intersect(AABB box, Vec3 start, Vec3 end) {
        return box.distanceToSqr(start) == 0 ? start : box.clip(start, end).orElse(null);
    }

    // On oblique rays a box can overlap the ray's depth span yet lie entirely behind the hit face.
    private static boolean behindBlockFace(AABB box, BlockHitResult block) {
        if (block.getType() != HitResult.Type.BLOCK) return false;
        var face = block.getDirection();
        var axis = face.getAxis();
        double plane = block.getLocation().get(axis);
        return face.getAxisDirection() == Direction.AxisDirection.POSITIVE
                ? box.max(axis) <= plane : box.min(axis) >= plane;
    }

    // Padding may widen the target, but may not pull a box entirely behind the near plane
    // or beyond the first visible block into the selectable depth interval.
    private static boolean overlapsDepth(AABB box, Vec3 start, Vec3 limit) {
        var ray = limit.subtract(start);
        double center = box.getCenter().subtract(start).dot(ray);
        double half = (Math.abs(ray.x) * box.getXsize() + Math.abs(ray.y) * box.getYsize()
                + Math.abs(ray.z) * box.getZsize()) * .5;
        return center + half > 0 && center - half < ray.lengthSqr();
    }
}
