package lib.kasuga.scripting.game;

import lib.kasuga.rendering.lighting.LightColor;
import lib.kasuga.rendering.lighting.LightSource;
import lib.kasuga.scripting.ScriptException;
import lib.kasuga.scripting.security.Api;
import lib.kasuga.scripting.value.ReusableScriptHandle;
import lib.kasuga.scripting.value.ScriptFunction;
import lib.kasuga.scripting.value.ScriptValue;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;

import java.util.Map;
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
        boolean boneVisible(String bone, boolean visible);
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

    @Api
    public void boneVisible(String bone, boolean visible, ScriptFunction callback) throws ScriptException {
        game.call(callback, () -> {
            requireOpen();
            return view.boneVisible(bone, visible);
        });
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
            default -> throw new IllegalArgumentException("Unknown world light type");
        };
        int rgb = options.integer("color", 0xffffff, 0, 0xffffff);
        float kelvin = options.number("temperature", 0, 1000, 40000);
        light.range(options.number("range", 16, .01F, 1024))
                .intensity(options.number("intensity", 4, 0, 1024));
        if (kelvin != 0) light.temperature(kelvin);
        else light.color(LightColor.srgb((rgb >> 16 & 255) / 255F, (rgb >> 8 & 255) / 255F, (rgb & 255) / 255F));
        options.finish();
        return light.build();
    }
}
