package cn.kycraft.lattice.scripting.game;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.blockpredicates.BlockPredicate;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.minecraft.world.level.levelgen.feature.FeaturePlaceContext;
import net.minecraft.world.level.levelgen.feature.configurations.FeatureConfiguration;

import java.util.List;

/** Native, bounded block edits safe to run in Minecraft's feature generation workers. */
final class ScriptBlockFeature extends Feature<ScriptBlockFeature.Configuration> {
    static final ResourceLocation ID = ResourceLocation.fromNamespaceAndPath("lattice", "script_blocks");
    private static final BlockPredicate ALWAYS = BlockPredicate.alwaysTrue();

    record Placement(BlockPos offset, BlockState state, BlockPredicate when) {
        private static final Codec<BlockPos> OFFSET = BlockPos.CODEC.validate(pos ->
                Math.abs((long) pos.getX()) <= 16 && Math.abs((long) pos.getY()) <= 16 && Math.abs((long) pos.getZ()) <= 16
                        ? DataResult.success(pos) : DataResult.error(() -> "Feature offsets must be in [-16, 16]"));
        static final Codec<Placement> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                OFFSET.fieldOf("offset").forGetter(Placement::offset),
                BlockState.CODEC.fieldOf("state").forGetter(Placement::state),
                BlockPredicate.CODEC.optionalFieldOf("when", ALWAYS).forGetter(Placement::when)
        ).apply(instance, Placement::new));
    }

    record Configuration(List<Placement> placements) implements FeatureConfiguration {
        static final Codec<Configuration> CODEC = Placement.CODEC.listOf(1, 96).fieldOf("placements")
                .xmap(Configuration::new, Configuration::placements).codec();
    }

    ScriptBlockFeature() { super(Configuration.CODEC); }

    @Override public boolean place(FeaturePlaceContext<Configuration> context) {
        WorldGenLevel level = context.level();
        boolean changed = false;
        for (Placement placement : context.config().placements()) {
            BlockPos position = context.origin().offset(placement.offset());
            if (level.isOutsideBuildHeight(position) || !level.ensureCanWrite(position)) continue;
            if (placement.when().test(level, position)) {
                changed |= level.setBlock(position, placement.state(), Block.UPDATE_CLIENTS);
            }
        }
        return changed;
    }
}
