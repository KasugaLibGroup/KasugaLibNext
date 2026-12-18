package cn.kycraft.lattice.scripting.game.client;

import cn.kycraft.lattice.rendering.lighting.LightSource;
import cn.kycraft.lattice.rendering.models.mc.api.McModelAssemblies;
import cn.kycraft.lattice.rendering.models.mc.backend.UmlPreviewSource;
import cn.kycraft.lattice.rendering.models.mc.dynamic.fsm.LatticeModelPipelines;
import cn.kycraft.lattice.rendering.models.mc.scene.LayerLayout;
import cn.kycraft.lattice.rendering.models.mc.scene.MinecraftModelSource;
import cn.kycraft.lattice.rendering.models.mc.scene.MinecraftModelSources;
import cn.kycraft.lattice.rendering.models.mc.scene.display.ModelDisplayTarget;
import cn.kycraft.lattice.rendering.models.mc.scene.display.WorldDisplayScene;
import cn.kycraft.lattice.rendering.models.mc.scene.display.WorldDisplayTarget;
import cn.kycraft.lattice.rendering.models.mc.scene.display.WorldLightTarget;
import cn.kycraft.lattice.rendering.models.mc.scene.display.WorldWeatherFilterTarget;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ModelInstance;
import cn.kycraft.lattice.rendering.models.uml.structure.Model;
import cn.kycraft.lattice.rendering.weather.WeatherFilterVolume;
import cn.kycraft.lattice.scene.SceneModels;
import cn.kycraft.lattice.scene.SceneHost;
import cn.kycraft.lattice.scene.ScenePose;
import cn.kycraft.lattice.scripting.game.ScriptRigidBody;
import cn.kycraft.lattice.scripting.game.ScriptCreateProvider;
import cn.kycraft.lattice.scripting.game.ScriptSceneNode;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;

import java.io.IOException;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

public final class ScriptSceneClient {
    private ScriptSceneClient() {}

    public static ScriptSceneNode.View open(Vec3 position) {
        return open(ScriptGameClient.level(), position, null);
    }

    public static ScriptSceneNode.View followEntity(UUID id, Vec3 offset) {
        ClientLevel level = ScriptGameClient.level();
        Entity entity = ScriptGameClient.findEntity(level, id);
        SceneHost host = new SceneHost() {
            @Override public boolean isAlive() {
                return entity.level() == level && !entity.isRemoved() && ScriptGameClient.currentLevel() == level;
            }

            @Override public @Nullable ScenePose pose(float partialTick) {
                if (!isAlive()) return null;
                float yaw = Mth.rotLerp(partialTick, entity.yRotO, entity.getYRot());
                return new ScenePose(entity.getPosition(partialTick), new Matrix4f().rotationY(-yaw * Mth.DEG_TO_RAD));
            }
        };
        return open(level, offset, host);
    }

    public static ScriptSceneNode.View followBody(ScriptRigidBody body, Vec3 offset) {
        if (body.scenePose() == null) throw new IllegalStateException("Rigid body was removed");
        SceneHost host = new SceneHost() {
            @Override public boolean isAlive() { return body.scenePose() != null; }
            @Override public @Nullable ScenePose pose(float partialTick) { return body.scenePose(); }
        };
        return open(ScriptGameClient.level(), offset, host);
    }

    public static ScriptSceneNode.View followContraption(UUID id, Vec3 offset, ScriptCreateProvider provider) {
        ClientLevel level = ScriptGameClient.level();
        return open(level, offset, provider.contraptionHost(ScriptGameClient.findEntity(level, id)));
    }

    private static ScriptSceneNode.View open(ClientLevel level, Vec3 position, @Nullable SceneHost host) {
        SceneModels scene = SceneModels.open(level);
        WorldDisplayScene root = new WorldDisplayScene();
        try {
            SceneModels.Entry entry = scene.add(root, position);
            if (host != null) entry.follow(host);
            return new Node(level, root, "scene", scene::close, null, entry, null);
        } catch (RuntimeException failure) {
            scene.close();
            throw failure;
        }
    }

    private record Node(ClientLevel level, WorldDisplayTarget target, String kind, Runnable remove,
                        @Nullable UmlPreviewSource uml, SceneModels.Entry entry,
                        @Nullable Node parent) implements ScriptSceneNode.View {
        @Override public boolean isClosed() { return target.isClosed(); }
        @Override public void close() { remove.run(); }
        @Override public void transform(Matrix4f matrix) { target.transform(matrix); }
        @Override public void visible(boolean value) { target.visible(value); }

        @Override public @Nullable Vec3 worldPosition(Vec3 offset) {
            if (isClosed()) return null;
            ScenePose pose = entry.samplePose(1);
            return pose == null ? null : pose.compose(Vec3.ZERO, composedTransform()).toWorld(offset);
        }

        private Matrix4f composedTransform() {
            return parent == null ? target.transform() : parent.composedTransform().mul(target.transform());
        }
        @Override public Map<String, Object> snapshot() {
            Matrix4f transform = target.transform();
            int children = target instanceof WorldDisplayScene group ? group.children().size() : 0;
            return Map.of("type", kind, "closed", isClosed(), "visible", target.visible(),
                    "children", children, "offset", List.of(transform.m30(), transform.m31(), transform.m32()));
        }

        private WorldDisplayScene container() {
            if (target instanceof WorldDisplayScene group) return group;
            throw new IllegalStateException("Only a scene or group can contain children");
        }

        private Node child(WorldDisplayScene parent, WorldDisplayTarget child, String type, @Nullable UmlPreviewSource uml) {
            try {
                parent.add(child);
                return new Node(level, child, type, () -> parent.remove(child), uml, entry, this);
            } catch (RuntimeException failure) {
                child.close();
                throw failure;
            }
        }

        @Override public Node group() { return child(container(), new WorldDisplayScene(), "group", null); }

        @Override public Node model(ResourceLocation id, @Nullable String member) {
            WorldDisplayScene parent = container();
            McModelAssemblies.Reference reference = new McModelAssemblies.Reference(id, member);
            if (resolve(reference) == null) throw new IllegalArgumentException("Unknown model: " + id);
            UmlPreviewSource source = UmlPreviewSource.forWorld(() -> resolve(reference));
            return child(parent, new ModelDisplayTarget(source), "model", source);
        }

        @Override public Node structure(ResourceLocation id) {
            WorldDisplayScene parent = container();
            try {
                return child(parent, new ModelDisplayTarget(MinecraftModelSources.structure(level, id)), "structure", null);
            } catch (IOException failure) {
                throw new IllegalArgumentException("Cannot load structure: " + id, failure);
            }
        }

        @Override public Node capture(BlockPos min, BlockPos max) {
            return child(container(), new ModelDisplayTarget(MinecraftModelSources.capture(level, min, max)), "structure", null);
        }

        @Override public Node light(LightSource settings) {
            return child(container(), new WorldLightTarget(settings), "light", null);
        }

        @Override public void lightSettings(LightSource settings) {
            if (!(target instanceof WorldLightTarget light)) throw new IllegalStateException("Expected a light node");
            light.source(settings);
        }

        @Override public Node weatherFilter(WeatherFilterVolume volume) {
            return child(container(), new WorldWeatherFilterTarget(volume), "weather_filter", null);
        }

        @Override public void weatherSettings(WeatherFilterVolume volume) {
            if (!(target instanceof WorldWeatherFilterTarget filter)) throw new IllegalStateException("Expected a weather filter node");
            filter.volume(volume);
        }

        @Override public @Nullable Map<String, Object> pick(Vec3 from, Vec3 to) {
            ScenePose pose = entry.samplePose(1);
            if (pose == null) return null;
            for (Node node = parent; node != null; node = node.parent) if (!node.target.visible()) return null;
            if (parent != null) pose = pose.compose(Vec3.ZERO, parent.composedTransform());
            MinecraftModelSource.Snapshot frame = target.snapshot(LayerLayout.ASSEMBLED, 1);
            if (frame == null) return null;
            MinecraftModelSource.BlockHit hit = frame.pick(pose.toLocal(from), pose.toLocal(to)).orElse(null);
            if (hit == null) return null;
            Vec3 location = pose.toWorld(hit.location());
            BlockPos block = hit.position();
            return Map.of("id", BuiltInRegistries.BLOCK.getKey(hit.state().getBlock()).toString(),
                    "block", List.of(block.getX(), block.getY(), block.getZ()),
                    "point", List.of(location.x, location.y, location.z), "face", hit.face().getName());
        }

        @Override public ModelInstance modelInstance() {
            if (uml == null) throw new IllegalStateException("Expected a UML model node");
            ModelInstance instance = uml.prepareInstance();
            if (instance == null) throw new IllegalStateException("Model resource is unavailable");
            return instance;
        }

        @Override public void layers(String axis, int first, int last, float separation, boolean panel) {
            if (!(target instanceof ModelDisplayTarget model)) throw new IllegalStateException("Expected a model or structure node");
            model.layers(new LayerLayout(LayerLayout.Axis.valueOf(axis.toUpperCase(Locale.ROOT)), first, last, separation));
            if (panel) model.autoPanel();
        }
    }

    private static @Nullable Model resolve(McModelAssemblies.Reference reference) {
        McModelAssemblies.PublishedSource source = LatticeModelPipelines.publishedSource(reference);
        return source == null ? null : source.pipeline().getModel(source.key());
    }
}
