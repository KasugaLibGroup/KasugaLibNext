package cn.kycraft.lattice.rendering.models.mc.backend;

import cn.kycraft.lattice.rendering.models.uml.backend.ModelLightingMode;
import net.minecraft.core.Direction;
import net.minecraft.world.level.BlockAndTintGetter;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/** Immutable host light policy, also part of the native global-batch key. */
public record ModelLighting(
        ModelLightingMode mode,
        boolean item,
        float downShade,
        float upShade,
        float zShade,
        float xShade
) {
    public static final ModelLighting PBR =
            new ModelLighting(ModelLightingMode.PBR, false, .5f, 1f, .8f, .6f);

    private static final ModelLighting BLOCK =
            new ModelLighting(ModelLightingMode.BLOCK, false, .5f, 1f, .8f, .6f);
    private static final ModelLighting ITEM =
            new ModelLighting(ModelLightingMode.BLOCK, true, .5f, 1f, .8f, .6f);

    public ModelLighting {
        Objects.requireNonNull(mode, "mode");
        if (!Float.isFinite(downShade) || !Float.isFinite(upShade)
                || !Float.isFinite(zShade) || !Float.isFinite(xShade)) {
            throw new IllegalArgumentException("block shade coefficients must be finite");
        }
    }

    public static ModelLighting world(ModelLightingMode mode, @Nullable BlockAndTintGetter level) {
        Objects.requireNonNull(mode, "mode");
        if (mode == ModelLightingMode.PBR) return PBR;
        if (level == null) return BLOCK;
        float down = level.getShade(Direction.DOWN, true);
        float up = level.getShade(Direction.UP, true);
        float z = level.getShade(Direction.NORTH, true);
        float x = level.getShade(Direction.EAST, true);
        if (down == BLOCK.downShade && up == BLOCK.upShade && z == BLOCK.zShade && x == BLOCK.xShade) {
            return BLOCK;
        }
        return new ModelLighting(mode, false, down, up, z, x);
    }

    public static ModelLighting item(ModelLightingMode mode) {
        Objects.requireNonNull(mode, "mode");
        return mode == ModelLightingMode.PBR ? PBR : ITEM;
    }

    /** Native shader ABI: PBR, world block shading, vanilla item diffuse lighting. */
    public int shaderMode() {
        return mode == ModelLightingMode.PBR ? 0 : item ? 2 : 1;
    }
}
