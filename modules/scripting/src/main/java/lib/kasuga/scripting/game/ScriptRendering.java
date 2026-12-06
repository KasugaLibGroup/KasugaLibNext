package lib.kasuga.scripting.game;

import com.google.gson.JsonObject;
import com.mojang.serialization.JsonOps;
import lib.kasuga.scripting.ScriptException;
import lib.kasuga.scripting.game.client.ScriptRenderClient;
import lib.kasuga.scripting.game.client.ScriptPostProcess;
import lib.kasuga.scripting.security.Api;
import lib.kasuga.scripting.value.ReusableScriptHandle;
import lib.kasuga.scripting.value.ScriptFunction;
import lib.kasuga.scripting.value.ScriptValue;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;

public final class ScriptRendering implements ReusableScriptHandle {
    private final ScriptGame game;

    ScriptRendering(ScriptGame game) { this.game = game; }

    @Api public void blackHole(ScriptValue definition, ScriptFunction callback) throws ScriptException {
        ScriptContentDefinitions.Options options = new ScriptContentDefinitions.Options(GameData.object(definition));
        Vec3 position = new Vec3(options.numberInRange("x", 0, -30_000_000, 30_000_000),
                options.numberInRange("y", 0, -30_000_000, 30_000_000),
                options.numberInRange("z", 0, -30_000_000, 30_000_000));
        float radius = options.number("radius", 1, .01F, 128);
        float influence = options.number("influence", 4, 1, 16);
        float distortion = options.number("distortion", .7F, 0, 4);
        float glow = options.number("glow", 1.3F, 0, 16);
        boolean depthTest = options.flag("depthTest", true);
        options.finish();
        game.call(callback, () -> {
            game.runtime.requireClient();
            ScriptRenderEffect handle = new ScriptRenderEffect(game,
                    ScriptRenderClient.blackHole(position, radius, influence, distortion, glow, depthTest));
            game.hostResources.add(handle);
            return handle;
        });
    }

    @Api public void postProcess(String name, ScriptValue definition, ScriptFunction callback) throws ScriptException {
        ResourceLocation key = ScriptContentKind.BLOCK.id(game.packageName, name);
        ResourceLocation id = key.withPrefix("script/post_process/");
        ScriptRenderPipeline.Definition pipeline = ScriptRenderPipeline.Definition.parse(GameData.object(definition));
        game.call(callback, () -> {
            game.runtime.requireClient();
            ScriptRenderPipeline handle = new ScriptRenderPipeline(game, new ScriptPostProcess(id, pipeline));
            game.hostResources.add(handle);
            return handle;
        });
    }

    @Api public void particles(String dimension, Number x, Number y, Number z, ScriptValue definition, int count,
                               Number spread, Number speed, ScriptFunction callback) throws ScriptException {
        ResourceLocation id = GameData.id(dimension);
        Vec3 pos = GameData.vector(x, y, z);
        JsonObject particle = GameData.object(definition);
        double radius = GameData.coordinate(spread), velocity = GameData.coordinate(speed);
        if (count < 1 || count > 256 || radius < 0 || radius > 32 || velocity < 0 || velocity > 16) {
            throw new IllegalArgumentException("Invalid particle count, spread or speed");
        }
        game.call(callback, () -> {
            if (!game.runtime.isServer()) return ScriptRenderClient.particles(id, pos, particle, count, radius, velocity);
            ServerLevel level = game.runtime.level(id);
            ParticleOptions options = ParticleTypes.CODEC.parse(level.registryAccess().createSerializationContext(JsonOps.INSTANCE),
                    particle).getOrThrow();
            return level.sendParticles(options, pos.x, pos.y, pos.z, count, radius, radius, radius, velocity);
        });
    }
}
