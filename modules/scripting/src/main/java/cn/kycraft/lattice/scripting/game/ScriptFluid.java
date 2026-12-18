package cn.kycraft.lattice.scripting.game;

import cn.kycraft.lattice.scripting.ScriptException;
import cn.kycraft.lattice.scripting.security.Api;
import cn.kycraft.lattice.scripting.value.ReusableScriptHandle;
import cn.kycraft.lattice.scripting.value.ScriptFunction;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.LiquidBlockContainer;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.FluidState;
import net.neoforged.neoforge.fluids.FluidType;
import net.neoforged.neoforge.registries.NeoForgeRegistries;

import java.util.LinkedHashMap;
import java.util.Map;

public final class ScriptFluid implements ReusableScriptHandle {
    private final ScriptGame game;
    private final ResourceLocation id;

    ScriptFluid(ScriptGame game, ResourceLocation id) {
        this.game = game;
        this.id = id;
    }

    @Api public String id() { return id.toString(); }

    @Api
    public void get(ScriptFunction callback) throws ScriptException {
        game.call(callback, () -> {
            Fluid fluid = value();
            FluidType type = fluid.getFluidType();
            ResourceLocation typeId = NeoForgeRegistries.FLUID_TYPES.getKey(type);
            FluidState state = fluid.defaultFluidState();
            Map<String, Object> data = new LinkedHashMap<>();
            data.put("id", id());
            data.put("type", typeId == null ? null : typeId.toString());
            data.put("empty", state.isEmpty());
            data.put("source", state.isSource());
            data.put("bucket", BuiltInRegistries.ITEM.getKey(fluid.getBucket()).toString());
            data.put("density", type.getDensity());
            data.put("viscosity", type.getViscosity());
            data.put("temperature", type.getTemperature());
            data.put("light", type.getLightLevel());
            return data;
        });
    }

    @Api
    public void place(String dimension, int x, int y, int z, ScriptFunction callback) throws ScriptException {
        ResourceLocation world = GameData.id(dimension);
        BlockPos position = new BlockPos(x, y, z);
        game.call(callback, () -> {
            ServerLevel level = game.runtime.level(world);
            ScriptGameRuntime.requireLoaded(level, position);
            BlockState previous = level.getBlockState(position);
            Fluid fluid = value();
            FluidState state = fluid.defaultFluidState();
            if (state.isEmpty()) return false;
            if (previous.getBlock() instanceof LiquidBlockContainer container) {
                return container.canPlaceLiquid(null, level, position, previous, fluid)
                        && container.placeLiquid(level, position, previous, state);
            }
            BlockState block = state.createLegacyBlock();
            return !block.isAir() && previous.canBeReplaced(fluid) && level.setBlockAndUpdate(position, block);
        });
    }

    private Fluid value() {
        return BuiltInRegistries.FLUID.getOptional(id).orElseThrow(() -> new IllegalArgumentException("Unknown fluid: " + id));
    }
}
