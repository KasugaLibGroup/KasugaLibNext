package cn.kycraft.lattice.scripting.game;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.StringRepresentable;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.FlatLevelSource;
import net.minecraft.world.level.levelgen.LegacyRandomSource;
import net.minecraft.world.level.levelgen.WorldgenRandom;
import net.minecraft.world.level.levelgen.flat.FlatLevelGeneratorSettings;
import net.minecraft.world.level.levelgen.placement.PlacedFeature;

import java.util.List;

/** A native flat generator with immutable feature stages selected by the content package. */
final class ScriptTerrainGenerator extends FlatLevelSource {
    static final ResourceLocation ID = ResourceLocation.fromNamespaceAndPath("lattice", "script_terrain");
    static final MapCodec<ScriptTerrainGenerator> SCRIPT_CODEC = RecordCodecBuilder.mapCodec(instance -> instance.group(
            FlatLevelGeneratorSettings.CODEC.fieldOf("settings").forGetter(ScriptTerrainGenerator::settings),
            Stage.CODEC.listOf(0, 32).optionalFieldOf("stages", List.of()).forGetter(generator -> generator.stages)
    ).apply(instance, ScriptTerrainGenerator::new));
    private final List<Stage> stages;

    private ScriptTerrainGenerator(FlatLevelGeneratorSettings settings, List<Stage> stages) {
        super(settings);
        this.stages = List.copyOf(stages);
    }

    @Override protected MapCodec<? extends ChunkGenerator> codec() { return SCRIPT_CODEC; }

    @Override
    public void applyBiomeDecoration(WorldGenLevel level, ChunkAccess chunk, StructureManager structures) {
        ChunkPos pos = chunk.getPos();
        if (!SharedConstants.debugVoidTerrain(pos)) applyStages(Phase.BEFORE_FEATURES, level, pos);
        super.applyBiomeDecoration(level, chunk, structures);
        if (!SharedConstants.debugVoidTerrain(pos)) applyStages(Phase.AFTER_FEATURES, level, pos);
    }

    private void applyStages(Phase phase, WorldGenLevel level, ChunkPos chunk) {
        WorldgenRandom random = new WorldgenRandom(new LegacyRandomSource(0L));
        long seed = random.setDecorationSeed(level.getSeed(), chunk.getMinBlockX(), chunk.getMinBlockZ());
        for (int index = 0; index < stages.size(); index++) {
            Stage stage = stages.get(index);
            if (stage.phase() != phase) continue;
            random.setFeatureSeed(seed, index, 101 + phase.ordinal());
            if (random.nextInt(stage.chance()) != 0) continue;
            BlockPos origin = new BlockPos(chunk.getMinBlockX() + stage.x(), level.getMinBuildHeight() + stage.y(),
                    chunk.getMinBlockZ() + stage.z());
            if (level.isOutsideBuildHeight(origin)) continue;
            level.setCurrentlyGenerating(() -> stage.feature().getRegisteredName());
            try {
                stage.feature().value().place(level, this, random, origin);
            } finally {
                level.setCurrentlyGenerating(null);
            }
        }
    }

    private enum Phase implements StringRepresentable {
        BEFORE_FEATURES("before_features"), AFTER_FEATURES("after_features");

        static final Codec<Phase> CODEC = StringRepresentable.fromEnum(Phase::values);
        private final String name;

        Phase(String name) { this.name = name; }

        @Override public String getSerializedName() { return name; }
    }

    private record Stage(Phase phase, Holder<PlacedFeature> feature, int x, int y, int z, int chance) {
        static final Codec<Stage> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                Phase.CODEC.fieldOf("phase").forGetter(Stage::phase),
                PlacedFeature.CODEC.fieldOf("feature").forGetter(Stage::feature),
                Codec.intRange(0, 15).optionalFieldOf("x", 8).forGetter(Stage::x),
                Codec.intRange(0, 4095).optionalFieldOf("y", 0).forGetter(Stage::y),
                Codec.intRange(0, 15).optionalFieldOf("z", 8).forGetter(Stage::z),
                Codec.intRange(1, 4096).optionalFieldOf("chance", 1).forGetter(Stage::chance)
        ).apply(instance, Stage::new));
    }
}
