package cn.kycraft.lattice.scripting;

import com.mojang.math.Transformation;
import cn.kycraft.lattice.rendering.models.mc.dynamic.physics.MinecraftBlockRagdollEnvironment;
import cn.kycraft.lattice.rendering.models.uml.dynamic.physics.core.GenericRigidBody;
import cn.kycraft.lattice.rendering.models.uml.dynamic.physics.core.RigidBodyWorld;
import cn.kycraft.lattice.rendering.models.uml.dynamic.physics.core.RayHit;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.List;
import java.util.UUID;

/** Server-owned rigid block using the same terrain and drag adapters as client props. */
final class ScriptRigidBlock implements AutoCloseable {
    private static final float STEP = 1f / 20;
    private final RigidBodyWorld world = new RigidBodyWorld(List.of(), List.of(), RigidBodyWorld.DEFAULT_SUBSTEP_COUNT);
    private final MinecraftBlockRagdollEnvironment terrain;
    private final GenericRigidBody body;
    private final View display;
    private final float size;
    private UUID holder;
    private float holdDistance;

    ScriptRigidBlock(ServerLevel level, Vec3 center, BlockState block, float size, float mass) {
        this.size = size;
        terrain = new MinecraftBlockRagdollEnvironment(() -> level, 1);
        world.setCollisionEnvironment(terrain);
        body = GenericRigidBody.box(new Vector3f(size / 2), mass).at(center.toVector3f()).friction(.72f).damping(.4f, 1.5f);
        world.add(body);
        display = new View(level, block);
        publishPose();
        level.addFreshEntity(display);
    }

    UUID holder() { return holder; }
    ServerLevel level() { return (ServerLevel) display.level(); }
    Vec3 center() {
        Vector3f center = body.positionRef();
        return new Vec3(center.x, center.y, center.z);
    }

    boolean aimedBy(ServerPlayer player, Vec3 eye, Vec3 look) { return hit(player, eye, look) != null; }

    private RayHit hit(ServerPlayer player, Vec3 eye, Vec3 look) {
        if (holder != null || player.serverLevel() != level()) return null;
        BlockHitResult obstacle = trace(player, eye, look, 5);
        float limit = obstacle.getType() == HitResult.Type.BLOCK ? (float) eye.distanceTo(obstacle.getLocation()) : 5;
        if (limit <= 0f) return null;
        RayHit hit = world.raycast(eye.toVector3f(), look.toVector3f(), limit).orElse(null);
        return hit != null && hit.body() == body ? hit : null;
    }

    void toggle(ServerPlayer player, Vec3 eye, Vec3 look) {
        if (player.getUUID().equals(holder)) {
            release();
            return;
        }
        RayHit hit = hit(player, eye, look);
        if (hit == null || !world.beginDrag(hit)) return;
        holdDistance = Math.clamp(hit.distance(), 1.4f, 2.8f);
        holder = player.getUUID();
        world.setGravityScale(body, 0);
    }

    void step(ServerPlayer player) {
        if (holder != null) {
            if (player == null || !player.isAlive() || player.serverLevel() != level()
                    || player.distanceToSqr(center()) > 8 * 8) release();
            else {
                Vec3 eye = player.getEyePosition();
                Vec3 look = player.getLookAngle();
                BlockHitResult obstacle = trace(player, eye, look, holdDistance);
                double distance = obstacle.getType() == HitResult.Type.MISS ? holdDistance :
                        Math.max(.45, eye.distanceTo(obstacle.getLocation()) - size * .25);
                world.updateDragTarget(eye.add(look.scale(distance)).toVector3f(), STEP);
            }
        }
        world.step(STEP, RigidBodyWorld.KinematicDriver.none());
        publishPose();
    }

    private BlockHitResult trace(ServerPlayer player, Vec3 eye, Vec3 look, float distance) {
        return level().clip(new ClipContext(eye, eye.add(look.scale(distance)), ClipContext.Block.COLLIDER,
                ClipContext.Fluid.NONE, player));
    }

    private void release() {
        world.endDrag();
        world.setGravityScale(body, 1);
        holder = null;
    }

    private void publishPose() {
        display.setPos(center());
        display.pose(body.rotationRef(), size);
    }

    @Override public void close() {
        display.discard();
        terrain.close();
        world.close();
    }

    private static final class View extends Display.BlockDisplay {
        private final CompoundTag settings = new CompoundTag();
        private final Quaternionf lastRotation = new Quaternionf(0, 0, 0, 0);

        View(ServerLevel level, BlockState block) {
            super(EntityType.BLOCK_DISPLAY, level);
            settings.put(TAG_BLOCK_STATE, NbtUtils.writeBlockState(block));
            settings.putInt("teleport_duration", 2);
            settings.putInt("interpolation_duration", 2);
            settings.putInt("start_interpolation", 0);
            settings.putFloat("width", 2);
            settings.putFloat("height", 2);
        }

        void pose(Quaternionf rotation, float size) {
            if (lastRotation.equals(rotation, 0.0001f)) return;
            lastRotation.set(rotation);
            Vector3f translation = rotation.transform(new Vector3f(-size * .5f));
            Transformation transform = new Transformation(translation, rotation, new Vector3f(size), null);
            settings.put("transformation", Transformation.CODEC.encodeStart(NbtOps.INSTANCE, transform).getOrThrow());
            readAdditionalSaveData(settings);
        }

        @Override public boolean shouldBeSaved() { return false; }
    }
}
