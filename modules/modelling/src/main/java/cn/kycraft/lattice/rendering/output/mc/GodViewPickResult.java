package cn.kycraft.lattice.rendering.output.mc;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.Optional;

/**
 * The result of a usable detached-view ray, including a miss. Positions are in world space. A miss
 * uses the ray endpoint as its location. Entity results refer to live client-side entities; this
 * object does not freeze their state.
 */
public final class GodViewPickResult {
    private final HitResult hit;
    private final BlockPos pos;
    private final Vec3 start, end, playerOffset;
    private final Holder<Block> block;
    private final Holder<Entity> entity;

    GodViewPickResult(HitResult hit, Vec3 start, Vec3 end, Vec3 playerCamera, BlockGetter world) {
        this.hit = hit;
        this.start = start;
        this.end = end;
        playerOffset = hit.getLocation().subtract(playerCamera);
        // A native clip can hand us the mutable DDA cursor. Snapshot the cell once for all listeners.
        pos = hit instanceof BlockHitResult b ? b.getBlockPos().immutable() : BlockPos.containing(hit.getLocation());
        block = hit.getType() == HitResult.Type.BLOCK
                ? world.getBlockState(pos).getBlockHolder() : null;
        entity = hit instanceof EntityHitResult e ? Holder.direct(e.getEntity()) : null;
    }

    /**
     * @return whether the ray hit a block or an entity
     */
    public boolean isHit() { return hit.getType() != HitResult.Type.MISS; }
    /**
     * @return the native Minecraft hit result, including a possible MISS
     */
    public HitResult hitResult() { return hit; }
    /** A miss points at the end of the ray, like a native BlockHitResult.miss. */
    public Vec3 location() { return hit.getLocation(); }
    /** The selected block, not the adjacent cell on its face. For entities/misses, the cell containing location(). */
    public BlockPos blockPos() { return pos; }
    /**
     * @return the world-space ray start on the near plane, not the camera eye
     */
    public Vec3 rayStart() { return start; }
    /**
     * @return the world-space segment endpoint, not the hit point
     */
    public Vec3 rayEnd() { return end; }
    /** Hit point minus the true player camera, not the detached camera or the player's feet. */
    public Vec3 playerCameraOffset() { return playerOffset; }
    /**
     * @return the block registry holder or direct live entity holder, or empty for a miss
     */
    public Optional<Holder<?>> holder() { return Optional.ofNullable(block != null ? block : entity); }
    /**
     * @return the registry holder of the selected block type, or empty for other outcomes
     */
    public Optional<Holder<Block>> blockHolder() { return Optional.ofNullable(block); }
    /** Live instances have no registry entry; the direct holder preserves the exact entity. */
    public Optional<Holder<Entity>> entityHolder() { return Optional.ofNullable(entity); }
    /**
     * @return the registry holder of the selected entity type, or empty for other outcomes
     */
    public Optional<Holder<EntityType<?>>> entityTypeHolder() {
        return entityHolder().map(h -> BuiltInRegistries.ENTITY_TYPE.wrapAsHolder(h.value().getType()));
    }
}
