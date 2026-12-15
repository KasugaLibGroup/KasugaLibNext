package cn.kycraft.lattice.scripting.game;

import com.google.gson.JsonObject;
import cn.kycraft.lattice.LatticeApplication;
import cn.kycraft.lattice.registration.minecraft.fluid.FluidBlockReg;
import cn.kycraft.lattice.registration.minecraft.fluid.FluidReg;
import cn.kycraft.lattice.registration.minecraft.item.ItemReg;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.neoforged.neoforge.fluids.BaseFlowingFluid;
import org.jetbrains.annotations.Nullable;

record ScriptFluidDefinition(int levelDecrease, int slopeDistance, int tickRate, float resistance,
                             int density, int viscosity, int temperature, int light, boolean supportsBoating,
                             boolean createsSources, boolean canSwim, boolean canDrown, boolean bucket,
                             ResourceLocation still, ResourceLocation flowing, @Nullable ResourceLocation overlay, int tint) {
    static ScriptFluidDefinition parse(String namespace, JsonObject json) {
        ScriptContentDefinitions.Options fields = new ScriptContentDefinitions.Options(json);
        String overlay = fields.string("overlayTexture", "");
        double tint = fields.numberInRange("tint", 0xFFFFFFFFL, 0, 0xFFFFFFFFL);
        if (tint != Math.rint(tint)) throw new IllegalArgumentException("Fluid tint must be an ARGB integer");
        ScriptFluidDefinition definition = new ScriptFluidDefinition(
                fields.integer("levelDecrease", 1, 1, 8), fields.integer("slopeDistance", 4, 1, 16),
                fields.integer("tickRate", 5, 1, 1200), fields.number("resistance", 100, 0, Float.MAX_VALUE),
                fields.integer("density", 1000, -100_000, 100_000), fields.integer("viscosity", 1000, 0, 100_000),
                fields.integer("temperature", 300, 0, 100_000), fields.integer("light", 0, 0, 15),
                fields.flag("supportsBoating", false), fields.flag("createsSources", false),
                fields.flag("canSwim", true), fields.flag("canDrown", true), fields.flag("bucket", true),
                texture(namespace, fields.string("stillTexture", "minecraft:block/water_still")),
                texture(namespace, fields.string("flowingTexture", "minecraft:block/water_flow")),
                overlay.isEmpty() ? null : texture(namespace, overlay), (int) (long) tint);
        fields.finish();
        return definition;
    }

    private static ResourceLocation texture(String namespace, String value) {
        if (value.isEmpty()) throw new IllegalArgumentException("Expected a fluid texture ID");
        return value.indexOf(':') >= 0 ? GameData.id(value) : ResourceLocation.fromNamespaceAndPath(namespace, value);
    }

    @Nullable ItemReg<ScriptContentItem.AsBucket> register(ResourceLocation id, ScriptContentRegistration content) {
        FluidReg<BaseFlowingFluid.Source, BaseFlowingFluid.Flowing> fluid = new FluidReg<>(id.getPath());
        fluid.instances(BaseFlowingFluid.Source::new, BaseFlowingFluid.Flowing::new)
                .numericProperties(levelDecrease, slopeDistance, tickRate, resistance)
                .type(type -> {
                    type.still(still).flowing(flowing).tint(tint).density(density).viscosity(viscosity)
                            .temperature(temperature).lightLevel(light).supportsBoating(supportsBoating).defaultBucketSounds()
                            .properties(properties -> properties.canConvertToSource(createsSources).canSwim(canSwim).canDrown(canDrown));
                    if (overlay != null) type.overlay(overlay);
                    return type;
                });
        FluidBlockReg<LiquidBlock> block = FluidBlockReg.of(id.getPath(), source -> properties -> new LiquidBlock(source, properties));
        block.withProperty(BlockBehaviour.Properties.class,
                properties -> properties.noCollission().liquid().noLootTable().replaceable().strength(100).lightLevel(state -> light));
        fluid.block(block);
        ItemReg<ScriptContentItem.AsBucket> item = null;
        if (bucket) {
            ResourceLocation bucketId = id.withSuffix("_bucket");
            item = ItemReg.of(bucketId.getPath(), properties -> new ScriptContentItem.AsBucket(fluid.getSource(), properties, content, bucketId));
            item.withProperty(Item.Properties.class, properties -> properties.stacksTo(1).craftRemainder(Items.BUCKET));
            fluid.bucket(item);
        }
        fluid.withProperty(ResourceLocation.class, key -> ResourceLocation.fromNamespaceAndPath(id.getNamespace(), key.getPath()))
                .setParent(LatticeApplication.REGISTRY);
        return item;
    }
}
