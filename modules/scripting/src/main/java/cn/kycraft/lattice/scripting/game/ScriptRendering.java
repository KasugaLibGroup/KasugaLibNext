package cn.kycraft.lattice.scripting.game;

import com.google.gson.JsonObject;
import com.mojang.serialization.JsonOps;
import cn.kycraft.lattice.scripting.ScriptException;
import cn.kycraft.lattice.rendering.effect.builtin.BillboardBlendMode;
import cn.kycraft.lattice.rendering.effect.builtin.BillboardEffect;
import cn.kycraft.lattice.scripting.game.client.ScriptRenderClient;
import cn.kycraft.lattice.scripting.game.client.ScriptPostProcess;
import cn.kycraft.lattice.scripting.game.client.ScriptWorldMeshClient;
import cn.kycraft.lattice.scripting.security.Api;
import cn.kycraft.lattice.scripting.value.ReusableScriptHandle;
import cn.kycraft.lattice.scripting.value.ScriptFunction;
import cn.kycraft.lattice.scripting.value.ScriptValue;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;

import java.util.LinkedHashMap;
import java.util.Map;

/** Provides client-side render pipelines, effects, and GPU resource controls. */
public final class ScriptRendering implements ReusableScriptHandle {
    private final ScriptGame game;
    private final Map<ResourceLocation, ScriptGpuBuffer> buffers = new LinkedHashMap<>();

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

    @Api public void billboard(ScriptValue definition, ScriptFunction done) throws ScriptException {
        ScriptContentDefinitions.Options options = new ScriptContentDefinitions.Options(GameData.object(definition));
        ResourceLocation texture = GameData.id(options.string("texture", ""));
        Vec3 position = new Vec3(options.numberInRange("x", 0, -30_000_000, 30_000_000),
                options.numberInRange("y", 0, -30_000_000, 30_000_000),
                options.numberInRange("z", 0, -30_000_000, 30_000_000));
        Vec3 velocity = new Vec3(options.number("vx", 0, -16, 16), options.number("vy", 0, -16, 16),
                options.number("vz", 0, -16, 16));
        float startSize = options.number("size", 1, .001f, 128);
        float endSize = options.number("endSize", startSize, 0, 128);
        int rgb = options.integer("color", 0xffffff, 0, 0xffffff);
        int endRgb = options.integer("endColor", rgb, 0, 0xffffff);
        float alpha = options.number("alpha", 1, 0, 1), endAlpha = options.number("endAlpha", 0, 0, 1);
        BillboardBlendMode blend = switch (options.string("blend", "translucent")) {
            case "translucent" -> BillboardBlendMode.TRANSLUCENT;
            case "additive" -> BillboardBlendMode.ADDITIVE;
            default -> throw new IllegalArgumentException("Unknown billboard blend mode");
        };
        int lifetime = options.integer("lifetime", 20, 1, 72000);
        float gravity = options.number("gravity", 0, -16, 16), drag = options.number("drag", 1, 0, 1);
        float rotation = options.number("rotation", 0, -3600, 3600), spin = options.number("spin", 0, -32, 32);
        options.finish();
        game.call(done, () -> {
            game.runtime.requireClient();
            BillboardEffect effect = BillboardEffect.builder(texture, position).velocity(velocity).lifetime(lifetime)
                    .size(startSize, endSize).color(color(rgb, alpha), color(endRgb, endAlpha))
                    .motion(gravity, drag).rotation(rotation, spin).build();
            ScriptRenderEffect handle = new ScriptRenderEffect(game, ScriptRenderClient.billboard(blend, effect));
            game.hostResources.add(handle);
            return handle;
        });
    }

    private static BillboardEffect.Color color(int rgb, float alpha) {
        return new BillboardEffect.Color((rgb >> 16 & 255) / 255f, (rgb >> 8 & 255) / 255f,
                (rgb & 255) / 255f, alpha);
    }

    @Api public void postProcess(String name, ScriptValue definition, ScriptFunction callback) throws ScriptException {
        postProcess(name, ScriptRenderPipeline.Definition.parse(GameData.object(definition)), callback);
    }

    @Api public void postProcessGraph(String name, ScriptValue definition, ScriptFunction callback) throws ScriptException {
        postProcess(name, ScriptRenderPipeline.Definition.graph(GameData.object(definition)), callback);
    }

    @Api public void worldMesh(String name, ScriptValue definition, ScriptFunction callback) throws ScriptException {
        ScriptWorldMesh.Definition mesh = ScriptWorldMesh.Definition.parse(
                GameData.parse(GameData.encode(definition, ScriptWorldMesh.MAX_DEFINITION_LENGTH)));
        ResourceLocation id = ScriptContentKind.BLOCK.id(game.packageName, name).withPrefix("script/world_mesh/");
        game.call(callback, () -> {
            game.runtime.requireClient();
            ScriptWorldMesh handle = new ScriptWorldMesh(game, mesh, new ScriptWorldMeshClient(id, mesh));
            game.hostResources.add(handle);
            return handle;
        });
    }

    @Api public void buffer(String name, ScriptValue values, ScriptFunction callback) throws ScriptException {
        float[] initial = ScriptGpuBuffer.values(values);
        ResourceLocation id = GameData.id(game.packageName + ":" + GameData.name(name)).withPrefix("script/gpu_buffer/");
        game.call(callback, () -> {
            game.runtime.requireClient();
            buffers.values().removeIf(ScriptGpuBuffer::isClosed);
            if (buffers.containsKey(id)) throw new IllegalArgumentException("Duplicate script GPU buffer: " + id);
            ScriptGpuBuffer buffer = new ScriptGpuBuffer(game, id.toString(), initial);
            game.hostResources.add(buffer);
            buffers.put(id, buffer);
            return buffer;
        });
    }

    private void postProcess(String name, ScriptRenderPipeline.Definition pipeline, ScriptFunction callback) throws ScriptException {
        ResourceLocation key = ScriptContentKind.BLOCK.id(game.packageName, name);
        ResourceLocation id = key.withPrefix("script/post_process/");
        game.call(callback, () -> {
            game.runtime.requireClient();
            ScriptPostProcessPipeline handle = new ScriptPostProcessPipeline(game,
                    new ScriptPostProcess(id, pipeline, this::gpuBuffer));
            game.hostResources.add(handle);
            return handle;
        });
    }

    private cn.kycraft.lattice.rendering.models.uml.backend.gpu.buf.tbo.TBOBuffer gpuBuffer(ResourceLocation id) {
        ScriptGpuBuffer buffer = buffers.get(id);
        if (buffer == null) throw new IllegalArgumentException("Unknown script GPU buffer: " + id);
        return buffer.textureBuffer();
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
