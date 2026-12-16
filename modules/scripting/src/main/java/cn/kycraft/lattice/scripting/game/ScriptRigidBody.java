package cn.kycraft.lattice.scripting.game;

import cn.kycraft.lattice.rendering.models.uml.dynamic.physics.core.BodyContact;
import cn.kycraft.lattice.rendering.models.uml.dynamic.physics.core.GenericRigidBody;
import cn.kycraft.lattice.scene.ScenePose;
import cn.kycraft.lattice.scripting.ScriptException;
import cn.kycraft.lattice.scripting.security.Api;
import cn.kycraft.lattice.scripting.value.ReusableScriptHandle;
import cn.kycraft.lattice.scripting.value.ScriptFunction;
import org.joml.Quaternionf;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.joml.Vector3fc;
import org.jetbrains.annotations.Nullable;
import net.minecraft.world.phys.Vec3;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;

public final class ScriptRigidBody implements ReusableScriptHandle {
    final ScriptPhysicsWorld owner;
    final GenericRigidBody body;
    private @Nullable UUID drivenEntity;

    ScriptRigidBody(ScriptPhysicsWorld owner, GenericRigidBody body) {
        this.owner = owner;
        this.body = body;
    }

    /** Game-thread pose of the existing body, also used by client scene attachments. */
    public @Nullable ScenePose scenePose() {
        if (owner.isClosed() || !owner.bodies.containsKey(body)) return null;
        Vector3fc position = body.positionRef();
        return new ScenePose(new Vec3(position.x(), position.y(), position.z()), new Matrix4f().rotation(body.rotation()));
    }

    @Api public void driveEntity(String entity, ScriptFunction done) throws ScriptException {
        UUID id = UUID.fromString(entity);
        owner.game.runtime.server();
        call(done, () -> {
            Entity target = ((ServerLevel) owner.level).getEntity(id);
            if (target == null || target instanceof Player || target.isRemoved() || target.isPassenger()) {
                throw new IllegalArgumentException("Expected a loaded, unmounted non-player entity in the simulation's dimension");
            }
            ScriptRigidBody previous = owner.game.runtime.drivenEntities.putIfAbsent(id, this);
            if (previous == this) return false;
            if (previous != null) throw new IllegalStateException("Entity already has a physics driver");
            releaseEntity();
            drivenEntity = id;
            return true;
        });
    }

    @Api public void releaseEntity(ScriptFunction done) throws ScriptException {
        call(done, this::releaseEntity);
    }

    boolean releaseEntity() {
        if (drivenEntity == null) return false;
        owner.game.runtime.drivenEntities.remove(drivenEntity, this);
        drivenEntity = null;
        return true;
    }

    void updateDrivenEntity() {
        if (drivenEntity == null) return;
        ServerLevel level = (ServerLevel) owner.level;
        Entity entity = level.getEntity(drivenEntity);
        if (entity == null || entity.isRemoved() || entity.isPassenger()) {
            releaseEntity();
            return;
        }
        Vector3fc position = body.positionRef();
        if (!position.isFinite()) return;
        BlockPos block = BlockPos.containing(position.x(), position.y(), position.z());
        if (!level.isInWorldBounds(block) || level.getChunkSource().getChunkNow(block.getX() >> 4, block.getZ() >> 4) == null) return;
        entity.teleportTo(position.x(), position.y(), position.z());
        entity.setDeltaMovement(Vec3.ZERO);
    }

    @Api public void get(ScriptFunction callback) throws ScriptException {
        call(callback, () -> {
            Quaternionf rotation = body.rotation();
            return Map.of("position", ScriptPhysicsWorld.snapshot(body.positionRef()), "rotation",
                    List.of(rotation.x, rotation.y, rotation.z, rotation.w), "velocity",
                    ScriptPhysicsWorld.snapshot(body.linearVelocityRef()));
        });
    }

    @Api public void position(Number x, Number y, Number z, ScriptFunction callback) throws ScriptException {
        Vector3f position = ScriptPhysicsWorld.vector(x, y, z);
        call(callback, () -> {
            body.teleport(position, body.rotation());
            return true;
        });
    }

    @Api public void velocity(Number x, Number y, Number z, ScriptFunction callback) throws ScriptException {
        Vector3f velocity = ScriptPhysicsWorld.vector(x, y, z);
        call(callback, () -> {
            body.setLinearVelocity(velocity);
            return true;
        });
    }

    @Api public void impulse(Number x, Number y, Number z, ScriptFunction callback) throws ScriptException {
        Vector3f impulse = ScriptPhysicsWorld.vector(x, y, z);
        call(callback, () -> owner.world.applyImpulse(body, impulse));
    }

    @Api public void force(Number x, Number y, Number z, ScriptFunction callback) throws ScriptException {
        Vector3f force = ScriptPhysicsWorld.vector(x, y, z);
        call(callback, () -> owner.world.applyForce(body, force));
    }

    @Api public void contacts(ScriptFunction callback) throws ScriptException {
        call(callback, () -> {
            List<Map<String, Object>> results = new ArrayList<>();
            for (BodyContact contact : owner.world.contacts(body)) {
                Map<String, Object> snapshot = new LinkedHashMap<>();
                snapshot.put("other", contact.other().map(owner.bodies::get).orElse(null));
                snapshot.put("point", ScriptPhysicsWorld.snapshot(contact.point()));
                snapshot.put("normal", ScriptPhysicsWorld.snapshot(contact.normal()));
                snapshot.put("separation", contact.separation());
                snapshot.put("normalImpulse", contact.normalImpulse());
                snapshot.put("touching", contact.touching());
                results.add(snapshot);
            }
            return results;
        });
    }

    @Api public void remove(ScriptFunction callback) throws ScriptException {
        owner.game.call(callback, () -> {
            if (owner.isClosed() || !owner.bodies.containsKey(body)) return false;
            if (!owner.world.remove(body)) return false;
            owner.bodies.remove(body);
            releaseEntity();
            return true;
        });
    }

    private void call(ScriptFunction callback, Supplier<?> action) throws ScriptException {
        owner.game.call(callback, () -> {
            owner.requireOpen();
            if (!owner.bodies.containsKey(body)) throw new IllegalStateException("Rigid body was removed");
            return action.get();
        });
    }
}
