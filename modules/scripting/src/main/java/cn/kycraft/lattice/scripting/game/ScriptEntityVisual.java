package cn.kycraft.lattice.scripting.game;

import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

import java.util.function.Function;

record ScriptEntityVisual(ResourceLocation displayItem, float displayScale, float shadowRadius,
                          Facing facing, @Nullable ScriptContentDefinitions.ModelBinding model) {
    enum Facing { YAW, HEADING, CAMERA, FIXED }

    static ScriptEntityVisual read(ScriptContentDefinitions.Options options, Function<String, ScriptEntityVisual> renderer) {
        String id = options.string("renderer", "");
        return id.isEmpty() ? parse(options) : renderer.apply(id);
    }

    static ScriptEntityVisual parse(ScriptContentDefinitions.Options options) {
        Facing facing = switch (options.string("facing", "yaw")) {
            case "yaw" -> Facing.YAW;
            case "heading" -> Facing.HEADING;
            case "camera" -> Facing.CAMERA;
            case "fixed" -> Facing.FIXED;
            default -> throw new IllegalArgumentException("Unknown entity renderer facing");
        };
        return new ScriptEntityVisual(GameData.id(options.string("displayItem", "minecraft:armor_stand")),
                options.number("displayScale", 1, .01F, 32), options.number("shadowRadius", -1, 0, 16), facing,
                ScriptContentDefinitions.ModelBinding.parse(options.values().remove("model"), "scale"));
    }
}
