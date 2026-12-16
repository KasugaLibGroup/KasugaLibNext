package test.lattice.modelling.demo.film;

import cn.kycraft.lattice.rendering.cloud.SkyCloudSettings;
import cn.kycraft.lattice.rendering.effect.builtin.cloud.CloudEffects;
import cn.kycraft.lattice.scene.MinecraftStage;
import cn.kycraft.lattice.scene.SceneWarmup;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

/**
 * Homecoming — a sunset chase along a viaduct while the train runs under a two-layer cloud deck.
 *
 * <p>The camera is not keyframed: it follows the moving carriage, so the parallax between the
 * foreground stone, the carriage and the far hills is produced by the film clock rather than by
 * hand-authored keys.</p>
 */
public final class HomecomingFilm implements Film {
    private static final ResourceKey<Level> DIMENSION = ResourceKey.create(
            Registries.DIMENSION, ResourceLocation.fromNamespaceAndPath("lattice_demo", "homecoming_film"));
    private static final int DECK_Y = 100;

    private static final FilmShot SWEEP = new FilmShot(java.util.List.of(
            FilmShot.Key.of(0, -34, 105.5, 14, -112.4f, 5.4f, 48),
            FilmShot.Key.of(13, -2, 105, 13, -162.9f, 12.4f, 46),
            FilmShot.Key.of(26, 30, 107, 18, 121.0f, 8.1f, 42)));

    @Override public String id() { return "homecoming"; }
    @Override public String title() { return "Homecoming — sunset run over the viaduct"; }
    @Override public ResourceKey<Level> dimension() { return DIMENSION; }
    @Override public Vec3 entry() { return new Vec3(-88.5, 102, 8); }
    @Override public float entryYaw() { return -90; }
    @Override public float entryPitch() { return -4; }
    @Override public int fps() { return 30; }
    @Override public int width() { return 1920; }
    @Override public int height() { return 1080; }
    @Override public int renderDistance() { return 16; }
    @Override public double seconds() { return 26; }

    @Override
    public FilmShot shots() {
        return SWEEP;
    }

    @Override
    public void build(MinecraftStage stage) {
        // Deck, parapets and pillars.
        stage.fill(new BlockPos(-100, DECK_Y, -3), new BlockPos(100, DECK_Y, 3),
                Blocks.STONE_BRICKS.defaultBlockState());
        stage.fill(new BlockPos(-100, DECK_Y + 1, -3), new BlockPos(100, DECK_Y + 1, -3),
                Blocks.STONE_BRICK_WALL.defaultBlockState());
        stage.fill(new BlockPos(-100, DECK_Y + 1, 3), new BlockPos(100, DECK_Y + 1, 3),
                Blocks.STONE_BRICK_WALL.defaultBlockState());
        for (int x = -96; x <= 96; x += 24) {
            stage.fill(new BlockPos(x - 1, 72, -1), new BlockPos(x + 1, DECK_Y - 1, 1),
                    Blocks.STONE_BRICKS.defaultBlockState());
            stage.fill(new BlockPos(x - 2, 70, -2), new BlockPos(x + 2, 72, 2),
                    Blocks.STONE.defaultBlockState());
        }
        // Low hills so the deck reads as height and the wide shot has depth.
        hill(stage, -70, 6, 26, 18, 84);
        hill(stage, -30, -8, 30, 14, 78);
        hill(stage, 18, 10, 24, 16, 88);
        hill(stage, 66, -6, 34, 20, 82);
        // A small station at the far end.
        stage.fill(new BlockPos(74, 88, 8), new BlockPos(86, 96, 18), Blocks.SANDSTONE.defaultBlockState());
        stage.fill(new BlockPos(72, 96, 6), new BlockPos(88, 97, 20), Blocks.DEEPSLATE_TILES.defaultBlockState());
        stage.fill(new BlockPos(78, 90, 8), new BlockPos(82, 93, 8), Blocks.GLASS.defaultBlockState());
        // The carriage is stage geometry: extra camera views only draw world blocks, so a moving
        // SceneProps visual would be invisible here. The camera sweeps past a parked train instead.
        stage.fill(new BlockPos(-9, 101, -2), new BlockPos(9, 103, 2), Blocks.GRAY_CONCRETE.defaultBlockState());
        stage.fill(new BlockPos(-9, 104, -2), new BlockPos(9, 104, 2), Blocks.LIGHT_GRAY_CONCRETE.defaultBlockState());
        stage.fill(new BlockPos(-9, 101, -2), new BlockPos(9, 101, 2), Blocks.BLACK_CONCRETE.defaultBlockState());
        for (int x = -8; x <= 8; x += 4) {
            stage.fill(new BlockPos(x, 102, 2), new BlockPos(x + 1, 102, 2), Blocks.LIGHT_BLUE_STAINED_GLASS.defaultBlockState());
            stage.fill(new BlockPos(x, 102, -2), new BlockPos(x + 1, 102, -2), Blocks.LIGHT_BLUE_STAINED_GLASS.defaultBlockState());
        }
    }

    private static void hill(MinecraftStage stage, int x, int z, int halfX, int halfZ, int top) {
        for (int layer = 0; layer <= 4; layer++) {
            int inset = layer * 2;
            int minX = x - halfX + inset, maxX = x + halfX - inset;
            int minZ = z - halfZ + inset, maxZ = z + halfZ - inset;
            if (minX > maxX || minZ > maxZ) break;
            var state = layer == 0 ? Blocks.GRASS_BLOCK.defaultBlockState()
                    : layer < 3 ? Blocks.DIRT.defaultBlockState()
                    : Blocks.STONE.defaultBlockState();
            stage.fill(new BlockPos(minX, top - layer, minZ), new BlockPos(maxX, top - layer, maxZ), state);
        }
    }

    @Override
    public SceneWarmup warmup(ClientLevel level) {
        return SceneWarmup.forArea(level, new BlockPos(-100, 72, -8), new BlockPos(100, DECK_Y + 1, 8))
                .requireBlock(new BlockPos(0, DECK_Y, 0), Blocks.STONE_BRICKS.defaultBlockState())
                .requireBlock(new BlockPos(-96, DECK_Y - 1, 0), Blocks.STONE_BRICKS.defaultBlockState())
                .requireBlock(new BlockPos(-70, 84, 6), Blocks.GRASS_BLOCK.defaultBlockState());
    }

    @Override
    public Decorator decorate(ClientLevel level) {
        level.setDayTime(12300);
        level.setRainLevel(0);
        level.setThunderLevel(0);
        SkyCloudSettings previous = CloudEffects.sky().settings();
        boolean skyWasEnabled = CloudEffects.isSkyEnabled();
        boolean cloudsWereEnabled = CloudEffects.isEnabled();
        CloudEffects.sky().settings(SkyCloudSettings.DEFAULT.withCoverage(0.66f).withWind(1.4f, 0.35f));
        CloudEffects.setSkyEnabled(true);
        CloudEffects.setEnabled(true);
        return new BaseDecorator() {
            @Override public void frame(double seconds) {
            }
            @Override protected void release() {
                CloudEffects.sky().settings(previous);
                CloudEffects.setSkyEnabled(skyWasEnabled);
                CloudEffects.setEnabled(cloudsWereEnabled);
            }
        };
    }
}
