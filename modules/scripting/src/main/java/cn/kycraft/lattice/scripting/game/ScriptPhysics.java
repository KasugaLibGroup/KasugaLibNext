package cn.kycraft.lattice.scripting.game;

import cn.kycraft.lattice.rendering.models.uml.dynamic.physics.box3d.NativeBox3D;
import cn.kycraft.lattice.scripting.ScriptException;
import cn.kycraft.lattice.scripting.game.client.ScriptGameClient;
import cn.kycraft.lattice.scripting.security.Api;
import cn.kycraft.lattice.scripting.value.ReusableScriptHandle;
import cn.kycraft.lattice.scripting.value.ScriptFunction;
import cn.kycraft.lattice.scripting.value.ScriptValue;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;

/** Provides script access to physics worlds, rigid bodies, and constraints. */
public final class ScriptPhysics implements ReusableScriptHandle {
    private final ScriptGame game;

    ScriptPhysics(ScriptGame game) { this.game = game; }

    @Api public void available(ScriptFunction callback) throws ScriptException {
        game.call(callback, NativeBox3D::available);
    }

    @Api public void open(String dimension, ScriptValue definition, ScriptFunction callback) throws ScriptException {
        ResourceLocation id = GameData.id(dimension);
        ScriptContentDefinitions.Options options = new ScriptContentDefinitions.Options(GameData.object(definition));
        float hertz = options.number("hertz", 120, 20, 240);
        int substeps = options.integer("substeps", 4, 1, 12);
        boolean terrain = options.flag("terrain", false);
        options.finish();
        game.call(callback, () -> {
            Level level = level(id);
            if (!NativeBox3D.available()) throw new IllegalStateException("Box3D is unavailable on this host");
            ScriptPhysicsWorld world = new ScriptPhysicsWorld(game, level, () -> level(id), hertz, substeps, terrain);
            game.hostResources.add(world);
            return world;
        });
    }

    private Level level(ResourceLocation id) {
        if (game.runtime.isServer()) return game.runtime.level(id);
        Level level = ScriptGameClient.currentLevel();
        if (level == null || !level.dimension().location().equals(id)) throw new IllegalStateException("Client dimension is not loaded: " + id);
        return level;
    }
}
