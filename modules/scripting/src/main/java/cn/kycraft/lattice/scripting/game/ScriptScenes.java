package cn.kycraft.lattice.scripting.game;

import cn.kycraft.lattice.scripting.ScriptException;
import cn.kycraft.lattice.scripting.game.client.ScriptSceneClient;
import cn.kycraft.lattice.scripting.security.Api;
import cn.kycraft.lattice.scripting.value.ReusableScriptHandle;
import cn.kycraft.lattice.scripting.value.ScriptFunction;
import net.minecraft.world.phys.Vec3;

import java.util.UUID;

/** Creates script-owned scenes and manages their scene-node access. */
public final class ScriptScenes implements ReusableScriptHandle {
    private final ScriptGame game;

    ScriptScenes(ScriptGame game) { this.game = game; }

    @Api
    public void open(Number x, Number y, Number z, ScriptFunction callback) throws ScriptException {
        Vec3 position = GameData.vector(x, y, z);
        game.call(callback, () -> {
            game.runtime.requireClient();
            return ScriptSceneNode.own(game, ScriptSceneClient.open(position));
        });
    }

    @Api
    public void followEntity(String entity, Number x, Number y, Number z, ScriptFunction callback) throws ScriptException {
        UUID id = UUID.fromString(entity);
        Vec3 offset = GameData.vector(x, y, z);
        game.call(callback, () -> {
            game.runtime.requireClient();
            return ScriptSceneNode.own(game, ScriptSceneClient.followEntity(id, offset));
        });
    }

    @Api
    public void followContraption(String entity, Number x, Number y, Number z, ScriptFunction done) throws ScriptException {
        UUID id = UUID.fromString(entity);
        Vec3 offset = GameData.vector(x, y, z);
        game.call(done, () -> {
            game.runtime.requireClient();
            return ScriptSceneNode.own(game, ScriptSceneClient.followContraption(id, offset, game.create().provider()));
        });
    }

    @Api
    public void followBody(ScriptRigidBody body, Number x, Number y, Number z, ScriptFunction callback) throws ScriptException {
        Vec3 offset = GameData.vector(x, y, z);
        if (body.owner.game != game) throw new IllegalArgumentException("Rigid body belongs to another package");
        game.call(callback, () -> {
            game.runtime.requireClient();
            return ScriptSceneNode.own(game, ScriptSceneClient.followBody(body, offset));
        });
    }
}
