package lib.kasuga.scripting.game;

import lib.kasuga.scripting.ScriptException;
import lib.kasuga.scripting.game.client.ScriptSceneClient;
import lib.kasuga.scripting.security.Api;
import lib.kasuga.scripting.value.ReusableScriptHandle;
import lib.kasuga.scripting.value.ScriptFunction;
import net.minecraft.world.phys.Vec3;

import java.util.UUID;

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
