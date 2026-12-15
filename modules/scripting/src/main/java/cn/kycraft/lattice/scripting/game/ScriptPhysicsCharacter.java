package cn.kycraft.lattice.scripting.game;

import cn.kycraft.lattice.rendering.models.uml.dynamic.physics.core.RigidBodyWorld;
import cn.kycraft.lattice.scripting.ScriptException;
import cn.kycraft.lattice.scripting.security.Api;
import cn.kycraft.lattice.scripting.value.ReusableScriptHandle;
import cn.kycraft.lattice.scripting.value.ScriptFunction;
import org.joml.Vector3f;

import java.util.Map;

/** A kinematic capsule with script-controlled displacement. */
public final class ScriptPhysicsCharacter implements ReusableScriptHandle {
    private final ScriptPhysicsWorld owner;
    private final Vector3f feet;
    private final float radius;
    private final float height;
    private final float floorNormalY;
    private boolean grounded;

    ScriptPhysicsCharacter(ScriptPhysicsWorld owner, Vector3f feet, float radius, float height, float floorNormalY) {
        this.owner = owner;
        this.feet = feet;
        this.radius = radius;
        this.height = height;
        this.floorNormalY = floorNormalY;
    }

    @Api public void get(ScriptFunction callback) throws ScriptException {
        owner.game.call(callback, () -> {
            requireOpen();
            return Map.of("position", ScriptPhysicsWorld.snapshot(feet), "grounded", grounded);
        });
    }

    @Api public void move(Number x, Number y, Number z, ScriptFunction callback) throws ScriptException {
        Vector3f displacement = ScriptPhysicsWorld.vector(x, y, z);
        if (displacement.lengthSquared() > 64) throw new IllegalArgumentException("Character displacement exceeds eight blocks");
        owner.game.call(callback, () -> {
            requireOpen();
            ScriptPhysicsWorld.checkCoordinates((double) feet.x + displacement.x, (double) feet.y + displacement.y,
                    (double) feet.z + displacement.z);
            RigidBodyWorld.CharacterMotion motion = owner.world.moveCharacter(feet, radius, height, floorNormalY, displacement);
            ScriptPhysicsWorld.checkCoordinates(motion.feet().x, motion.feet().y, motion.feet().z);
            Vector3f moved = new Vector3f(motion.feet()).sub(feet);
            feet.set(motion.feet());
            grounded = motion.grounded();
            return Map.of("position", ScriptPhysicsWorld.snapshot(feet), "moved", ScriptPhysicsWorld.snapshot(moved),
                    "grounded", grounded);
        });
    }

    @Api public void teleport(Number x, Number y, Number z, ScriptFunction callback) throws ScriptException {
        Vector3f next = ScriptPhysicsWorld.vector(x, y, z);
        owner.game.call(callback, () -> {
            requireOpen();
            feet.set(next);
            grounded = false;
            return true;
        });
    }

    @Api public void remove(ScriptFunction callback) throws ScriptException {
        owner.game.call(callback, () -> owner.remove(this));
    }

    private void requireOpen() {
        if (!owner.has(this)) throw new IllegalStateException("Physics character is closed");
    }
}
