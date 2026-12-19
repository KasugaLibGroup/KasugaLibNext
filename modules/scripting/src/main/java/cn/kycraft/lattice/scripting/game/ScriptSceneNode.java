package cn.kycraft.lattice.scripting.game;

import com.mojang.serialization.JsonOps;
import cn.kycraft.lattice.rendering.lighting.LightColor;
import cn.kycraft.lattice.rendering.lighting.LightSource;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ModelInstance;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ModelPosing;
import cn.kycraft.lattice.rendering.models.uml.dynamic.fsm.Pose;
import cn.kycraft.lattice.rendering.models.uml.dynamic.fsm.codec.PoseDefinition;
import cn.kycraft.lattice.rendering.models.uml.dynamic.fsm.codec.TransformDefinition;
import cn.kycraft.lattice.rendering.weather.WeatherFilterVolume;
import cn.kycraft.lattice.scripting.ScriptException;
import cn.kycraft.lattice.scripting.security.Api;
import cn.kycraft.lattice.scripting.value.ReusableScriptHandle;
import cn.kycraft.lattice.scripting.value.ScriptFunction;
import cn.kycraft.lattice.scripting.value.ScriptValue;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Supplier;

public final class ScriptSceneNode implements ReusableScriptHandle, ScriptHostResources.Resource {
    public interface View {
        boolean isClosed();
        @Nullable Vec3 worldPosition(Vec3 offset);
        Map<String, Object> snapshot();
        void transform(Matrix4f matrix);
        void visible(boolean visible);
        View group();
        View model(ResourceLocation id, @Nullable String member);
        View structure(ResourceLocation id);
        View capture(BlockPos min, BlockPos max);
        View light(LightSource settings);
        void lightSettings(LightSource settings);
        View weatherFilter(WeatherFilterVolume volume);
        void weatherSettings(WeatherFilterVolume volume);
        @Nullable Map<String, Object> pick(Vec3 from, Vec3 to);
        ModelInstance modelInstance();
        void layers(String axis, int first, int last, float separation, boolean panel);
        void close();
    }

    private final ScriptGame game;
    private final View view;

    private ScriptSceneNode(ScriptGame game, View view) {
        this.game = game;
        this.view = view;
    }

    static ScriptSceneNode own(ScriptGame game, View view) {
        ScriptSceneNode node = new ScriptSceneNode(game, view);
        game.hostResources.add(node);
        return node;
    }

    @Api public void get(ScriptFunction callback) throws ScriptException { game.call(callback, view::snapshot); }

    @Api public void worldPosition(ScriptFunction callback) throws ScriptException {
        game.call(callback, () -> {
            Vec3 position = view.worldPosition(Vec3.ZERO);
            return position == null ? null : java.util.List.of(position.x, position.y, position.z);
        });
    }

    @Nullable Vec3 worldPosition(Vec3 offset) { return view.worldPosition(offset); }
    boolean belongsTo(ScriptGame owner) { return game == owner; }

    @Api
    public void transform(ScriptValue definition, ScriptFunction callback) throws ScriptException {
        ScriptContentDefinitions.Options options = new ScriptContentDefinitions.Options(GameData.object(definition));
        float x = options.number("x", 0, -30_000_000, 30_000_000);
        float y = options.number("y", 0, -30_000_000, 30_000_000);
        float z = options.number("z", 0, -30_000_000, 30_000_000);
        float rx = options.number("rotateX", 0, -360, 360);
        float ry = options.number("rotateY", 0, -360, 360);
        float rz = options.number("rotateZ", 0, -360, 360);
        float scale = options.number("scale", 1, 0.0001F, 1024);
        options.finish();
        Matrix4f matrix = new Matrix4f().translation(x, y, z)
                .rotateXYZ((float) Math.toRadians(rx), (float) Math.toRadians(ry), (float) Math.toRadians(rz)).scale(scale);
        change(callback, () -> view.transform(matrix));
    }

    @Api
    public void visible(boolean visible, ScriptFunction callback) throws ScriptException {
        change(callback, () -> view.visible(visible));
    }

    @Api
    public void group(ScriptFunction callback) throws ScriptException {
        add(callback, view::group);
    }

    @Api
    public void model(String resource, String member, ScriptFunction callback) throws ScriptException {
        ResourceLocation id = GameData.id(resource);
        if (member.length() > 256) throw new IllegalArgumentException("Model member name is too long");
        add(callback, () -> view.model(id, member.isEmpty() ? null : member));
    }

    @Api
    public void structure(String resource, ScriptFunction callback) throws ScriptException {
        ResourceLocation id = GameData.id(resource);
        add(callback, () -> view.structure(id));
    }

    @Api
    public void capture(int x, int y, int z, int endX, int endY, int endZ, ScriptFunction callback)
            throws ScriptException {
        BlockPos min = new BlockPos(x, y, z);
        BlockPos max = new BlockPos(endX, endY, endZ);
        add(callback, () -> view.capture(min, max));
    }

    @Api
    public void light(ScriptValue definition, ScriptFunction callback) throws ScriptException {
        LightSource settings = lightSource(definition);
        add(callback, () -> view.light(settings));
    }

    @Api
    public void lightSettings(ScriptValue definition, ScriptFunction callback) throws ScriptException {
        LightSource settings = lightSource(definition);
        change(callback, () -> view.lightSettings(settings));
    }

    @Api public void weatherFilter(ScriptValue definition, ScriptFunction callback) throws ScriptException {
        WeatherFilterVolume volume = weatherVolume(definition);
        add(callback, () -> view.weatherFilter(volume));
    }

    @Api public void weatherSettings(ScriptValue definition, ScriptFunction callback) throws ScriptException {
        WeatherFilterVolume volume = weatherVolume(definition);
        change(callback, () -> view.weatherSettings(volume));
    }

    @Api public void pick(Number x, Number y, Number z, Number endX, Number endY, Number endZ, ScriptFunction callback)
            throws ScriptException {
        Vec3 from = GameData.vector(x, y, z);
        Vec3 to = GameData.vector(endX, endY, endZ);
        if (from.distanceToSqr(to) > 512 * 512) throw new IllegalArgumentException("Scene pick ray exceeds 512 blocks");
        game.call(callback, () -> {
            requireOpen();
            return view.pick(from, to);
        });
    }

    private static WeatherFilterVolume weatherVolume(ScriptValue definition) throws ScriptException {
        ScriptContentDefinitions.Options options = new ScriptContentDefinitions.Options(GameData.object(definition));
        WeatherFilterVolume volume = WeatherFilterVolume.box(options.number("sizeX", 1, 0.001f, 256),
                        options.number("sizeY", 1, 0.001f, 256), options.number("sizeZ", 1, 0.001f, 256))
                .position(options.number("x", 0, -1024, 1024), options.number("y", 0, -1024, 1024),
                        options.number("z", 0, -1024, 1024))
                .rotation(options.number("yaw", 0, -360, 360), options.number("pitch", 0, -360, 360),
                        options.number("roll", 0, -360, 360))
                .strength(options.number("strength", 1, 0, 1)).feather(options.number("feather", 0, 0, 0.49f)).build();
        options.finish();
        return volume;
    }

    @Api
    public void boneVisible(String bone, boolean visible, ScriptFunction callback) throws ScriptException {
        game.call(callback, () -> {
            requireOpen();
            return view.modelInstance().getSkeletonInstance().setBoneVisible(bone, visible);
        });
    }

    @Api public void pose(ScriptValue definition, ScriptFunction callback) throws ScriptException {
        PoseDefinition poseDefinition = PoseDefinition.CODEC.parse(JsonOps.INSTANCE, GameData.object(definition)).getOrThrow();
        for (Float morph : poseDefinition.morphs().values()) {
            if (!Float.isFinite(morph)) throw new IllegalArgumentException("Non-finite morph weight");
        }
        for (PoseDefinition.BoneDefinition bone : poseDefinition.bones()) {
            TransformDefinition transform = bone.transform();
            if (!transform.translate().isFinite() || !transform.rotate().isFinite() || !transform.scale().isFinite()) {
                throw new IllegalArgumentException("Non-finite bone transform: " + bone.name());
            }
        }
        Pose pose = poseDefinition.toPose();
        animate(callback, posing -> posing.pose(pose));
    }

    @Api public void animation(ScriptFunction callback) throws ScriptException {
        game.call(callback, () -> {
            requireOpen();
            ModelInstance instance = view.modelInstance();
            ModelPosing posing = instance.getPosing();
            Map<String, Object> state = new LinkedHashMap<>();
            state.put("clips", List.copyOf(instance.getModel().getAnimations().clips().keySet()));
            state.put("clip", posing.currentClip());
            state.put("time", posing.currentTime());
            state.put("playing", posing.isPlaying());
            return state;
        });
    }

    @Api public void playClip(String clip, boolean loop, ScriptFunction callback) throws ScriptException {
        if (clip.isEmpty() || clip.length() > 256) throw new IllegalArgumentException("Expected an animation clip name");
        game.call(callback, () -> {
            requireOpen();
            return view.modelInstance().getPosing().play(clip, loop);
        });
    }

    @Api public void pauseClip(ScriptFunction callback) throws ScriptException { animate(callback, ModelPosing::pause); }
    @Api public void resumeClip(ScriptFunction callback) throws ScriptException { animate(callback, ModelPosing::resume); }
    @Api public void stopPose(ScriptFunction callback) throws ScriptException { animate(callback, ModelPosing::stop); }

    @Api public void seekClip(Number seconds, ScriptFunction callback) throws ScriptException {
        float time = seconds.floatValue();
        if (!Float.isFinite(time) || time < 0) throw new IllegalArgumentException("Expected nonnegative animation time");
        animate(callback, posing -> posing.seek(time));
    }

    @Api public void clipSpeed(Number factor, ScriptFunction callback) throws ScriptException {
        float speed = factor.floatValue();
        if (!Float.isFinite(speed) || speed < 0 || speed > 64) throw new IllegalArgumentException("Expected an animation speed from 0 to 64");
        animate(callback, posing -> posing.setSpeed(speed));
    }

    private void animate(ScriptFunction callback, Consumer<ModelPosing> control) throws ScriptException {
        change(callback, () -> control.accept(view.modelInstance().getPosing()));
    }

    @Api
    public void layers(String axis, int first, int last, Number spacing, boolean panel, ScriptFunction callback)
            throws ScriptException {
        float separation = spacing.floatValue();
        if (!(axis.equals("x") || axis.equals("y") || axis.equals("z")) || last < first
                || !Float.isFinite(separation) || separation < 0 || separation > 64) {
            throw new IllegalArgumentException("Invalid layer layout");
        }
        change(callback, () -> view.layers(axis, first, last, separation, panel));
    }

    @Api
    public void remove(ScriptFunction callback) throws ScriptException {
        game.call(callback, () -> {
            if (isClosed()) return false;
            close();
            return true;
        });
    }

    @Override public boolean isClosed() { return view.isClosed(); }
    @Override public void close() { view.close(); }

    private void requireOpen() {
        if (isClosed()) throw new IllegalStateException("Scene node is closed");
    }

    private void change(ScriptFunction callback, Runnable action) throws ScriptException {
        game.call(callback, () -> {
            requireOpen();
            action.run();
            return true;
        });
    }

    private void add(ScriptFunction callback, Supplier<View> action) throws ScriptException {
        game.call(callback, () -> {
            requireOpen();
            return own(game, action.get());
        });
    }

    static LightSource lightSource(ScriptValue definition) throws ScriptException {
        ScriptContentDefinitions.Options options = new ScriptContentDefinitions.Options(GameData.object(definition));
        double x = options.numberInRange("x", 0, -30_000_000, 30_000_000);
        double y = options.numberInRange("y", 0, -30_000_000, 30_000_000);
        double z = options.numberInRange("z", 0, -30_000_000, 30_000_000);
        LightSource.Builder light = switch (options.string("type", "point")) {
            case "point" -> LightSource.point(x, y, z);
            case "area" -> LightSource.area(x, y, z, options.number("width", 1, .01F, 1024),
                    options.number("height", 1, .01F, 1024))
                    .rotation(options.number("yaw", 0, -360, 360), options.number("pitch", 0, -360, 360))
                    .twoSided(options.flag("twoSided", false));
            case "volumetric" -> LightSource.volumetric(x, y, z)
                    .medium(options.number("density", .08F, 0, 4), options.number("anisotropy", 0, -.9F, .9F));
            case "spot" -> LightSource.spot(x, y, z)
                    .rotation(options.number("yaw", 0, -360, 360), options.number("pitch", 0, -360, 360))
                    .shadows(options.flag("shadows", true))
                    .cone(options.number("innerAngle", 15, 0, 90), options.number("outerAngle", 25, 0, 90))
                    .baseRadius(options.number("baseRadius", 0, 0, 1024))
                    .medium(options.number("density", .08F, 0, 4), options.number("anisotropy", 0, -.9F, .9F));
            default -> throw new IllegalArgumentException("Unknown world light type");
        };
        int rgb = options.integer("color", 0xffffff, 0, 0xffffff);
        float kelvin = options.number("temperature", 0, 1000, 40000);
        light.range(options.number("range", 16, .01F, 1024))
                .intensity(options.number("intensity", 4, 0, 1024))
                .surfaceLighting(options.flag("surfaceLighting", true));
        if (kelvin != 0) light.temperature(kelvin);
        else light.color(LightColor.srgb((rgb >> 16 & 255) / 255F, (rgb >> 8 & 255) / 255F, (rgb & 255) / 255F));
        options.finish();
        return light.build();
    }
}
