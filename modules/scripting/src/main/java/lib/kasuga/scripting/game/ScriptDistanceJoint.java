package lib.kasuga.scripting.game;

import lib.kasuga.rendering.models.uml.dynamic.physics.core.DistanceJoint;
import lib.kasuga.scripting.ScriptException;
import lib.kasuga.scripting.security.Api;
import lib.kasuga.scripting.value.ReusableScriptHandle;
import lib.kasuga.scripting.value.ScriptFunction;

public final class ScriptDistanceJoint implements ReusableScriptHandle {
    private final ScriptPhysicsWorld owner;
    private final DistanceJoint joint;

    ScriptDistanceJoint(ScriptPhysicsWorld owner, DistanceJoint joint) {
        this.owner = owner;
        this.joint = joint;
    }

    @Api public void length(Number length, ScriptFunction callback) throws ScriptException {
        float rest = ScriptPhysicsWorld.positive(length, 1024, "Joint length");
        owner.game.call(callback, () -> {
            owner.requireOpen();
            joint.setLength(rest);
            return true;
        });
    }

    @Api public void remove(ScriptFunction callback) throws ScriptException {
        owner.game.call(callback, () -> {
            if (owner.isClosed() || !joint.isBound()) return false;
            owner.world.remove(joint);
            return true;
        });
    }
}
