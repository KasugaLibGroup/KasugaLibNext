package test.lattice.modelling.demo.film;

import cn.kycraft.lattice.rendering.effect.EffectHandle;
import cn.kycraft.lattice.rendering.effect.builtin.light.WorldLight;
import cn.kycraft.lattice.rendering.effect.builtin.light.WorldLights;
import cn.kycraft.lattice.rendering.lighting.LightColor;
import cn.kycraft.lattice.rendering.lighting.LightSource;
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

import java.util.ArrayList;
import java.util.List;

/**
 * Tidal — a low dolly along a rain-soaked harbour pier at night.
 *
 * <p>Built entirely from stage blocks over an infinite water plane. The film exists to show three
 * things at once: dynamic world lights carving the rain, the library's rain volume following the
 * camera, and a slow cinematic move that ends on a crane-up over the water.</p>
 */
public final class TidalFilm implements Film {
    private static final ResourceKey<Level> DIMENSION = ResourceKey.create(
            Registries.DIMENSION, ResourceLocation.fromNamespaceAndPath("lattice_demo", "tidal_film"));
    private static final int DECK_Y = 65;
    private static final int PIER_HALF_WIDTH = 4;
    private static final int PIER_MIN_Z = -44;
    private static final int PIER_MAX_Z = 44;
    private static final int[] LAMP_Z = {-36, -20, -4, 12, 28};

    private static final FilmShot SHOTS = new FilmShot(List.of(
            FilmShot.Key.of(0, 0, 66.5, -38, 0, -2, 56),
            FilmShot.Key.linear(9, 0, 66.5, -14, -3, -2, 56),
            FilmShot.Key.of(15, 2.5, 67.2, 2, -9, -1, 52),
            FilmShot.Key.of(20, -1.5, 69.5, 12, -15, 4, 50),
            FilmShot.Key.of(24, -6, 74.5, 22, -21, 11, 46)));

    @Override public String id() { return "tidal"; }
    @Override public String title() { return "Tidal — rain on the harbour"; }
    @Override public ResourceKey<Level> dimension() { return DIMENSION; }
    @Override public Vec3 entry() { return new Vec3(0.5, 66, -40); }
    @Override public float entryYaw() { return 0; }
    @Override public float entryPitch() { return 0; }
    @Override public int fps() { return 30; }
    @Override public int width() { return 1920; }
    @Override public int height() { return 1080; }
    @Override public int renderDistance() { return 12; }
    @Override public double seconds() { return 24; }
    @Override public FilmShot shots() { return SHOTS; }

    @Override
    public void build(MinecraftStage stage) {
        // Pier deck and its pilings.
        stage.fill(new BlockPos(-PIER_HALF_WIDTH, DECK_Y, PIER_MIN_Z),
                new BlockPos(PIER_HALF_WIDTH, DECK_Y, PIER_MAX_Z), Blocks.OAK_PLANKS.defaultBlockState());
        for (int z = PIER_MIN_Z + 4; z <= PIER_MAX_Z; z += 8) {
            for (int x : new int[]{-PIER_HALF_WIDTH, PIER_HALF_WIDTH}) {
                stage.fill(new BlockPos(x, 61, z), new BlockPos(x, DECK_Y - 1, z),
                        Blocks.DARK_OAK_LOG.defaultBlockState());
            }
        }
        // Lamp posts along both edges.
        for (int z : LAMP_Z) {
            for (int x : new int[]{-PIER_HALF_WIDTH - 1, PIER_HALF_WIDTH + 1}) {
                stage.fill(new BlockPos(x, DECK_Y + 1, z), new BlockPos(x, DECK_Y + 4, z),
                        Blocks.DARK_OAK_FENCE.defaultBlockState());
                stage.block(new BlockPos(x, DECK_Y + 5, z), Blocks.SEA_LANTERN.defaultBlockState());
            }
        }
        // West warehouse: grey, cold windows, a flat roof.
        stage.fill(new BlockPos(-24, DECK_Y, -34), new BlockPos(-8, DECK_Y, -10),
                Blocks.STONE_BRICKS.defaultBlockState());
        stage.fill(new BlockPos(-24, DECK_Y + 1, -34), new BlockPos(-8, DECK_Y + 10, -34),
                Blocks.GRAY_CONCRETE.defaultBlockState());
        stage.fill(new BlockPos(-24, DECK_Y + 1, -10), new BlockPos(-8, DECK_Y + 10, -10),
                Blocks.GRAY_CONCRETE.defaultBlockState());
        stage.fill(new BlockPos(-24, DECK_Y + 1, -33), new BlockPos(-24, DECK_Y + 10, -11),
                Blocks.GRAY_CONCRETE.defaultBlockState());
        stage.fill(new BlockPos(-8, DECK_Y + 1, -33), new BlockPos(-8, DECK_Y + 10, -11),
                Blocks.GRAY_CONCRETE.defaultBlockState());
        stage.fill(new BlockPos(-24, DECK_Y + 11, -34), new BlockPos(-8, DECK_Y + 11, -10),
                Blocks.DEEPSLATE_TILES.defaultBlockState());
        for (int z = -30; z <= -14; z += 5) {
            stage.fill(new BlockPos(-8, DECK_Y + 4, z), new BlockPos(-8, DECK_Y + 6, z + 1),
                    Blocks.SEA_LANTERN.defaultBlockState());
        }
        // East warehouse: black shell with two neon bands.
        stage.fill(new BlockPos(14, DECK_Y, 4), new BlockPos(30, DECK_Y, 28), Blocks.STONE_BRICKS.defaultBlockState());
        stage.fill(new BlockPos(14, DECK_Y + 1, 4), new BlockPos(30, DECK_Y + 13, 4), Blocks.BLACK_CONCRETE.defaultBlockState());
        stage.fill(new BlockPos(14, DECK_Y + 1, 28), new BlockPos(30, DECK_Y + 13, 28), Blocks.BLACK_CONCRETE.defaultBlockState());
        stage.fill(new BlockPos(30, DECK_Y + 1, 5), new BlockPos(30, DECK_Y + 13, 27), Blocks.BLACK_CONCRETE.defaultBlockState());
        stage.fill(new BlockPos(14, DECK_Y + 1, 5), new BlockPos(14, DECK_Y + 13, 27), Blocks.BLACK_CONCRETE.defaultBlockState());
        stage.fill(new BlockPos(14, DECK_Y + 14, 4), new BlockPos(30, DECK_Y + 14, 28), Blocks.DEEPSLATE_TILES.defaultBlockState());
        stage.fill(new BlockPos(14, DECK_Y + 9, 5), new BlockPos(14, DECK_Y + 10, 27), Blocks.LIGHT_BLUE_CONCRETE.defaultBlockState());
        stage.fill(new BlockPos(14, DECK_Y + 2, 5), new BlockPos(14, DECK_Y + 3, 27), Blocks.MAGENTA_CONCRETE.defaultBlockState());
        // A few crates on the deck give the dolly a foreground.
        stage.fill(new BlockPos(2, DECK_Y + 1, -22), new BlockPos(3, DECK_Y + 2, -21), Blocks.BARREL.defaultBlockState());
        stage.fill(new BlockPos(-3, DECK_Y + 1, 6), new BlockPos(-2, DECK_Y + 3, 7), Blocks.BARREL.defaultBlockState());
    }

    @Override
    public SceneWarmup warmup(ClientLevel level) {
        return SceneWarmup.forArea(level, new BlockPos(-24, DECK_Y, -34), new BlockPos(24, DECK_Y + 14, 28))
                .requireBlock(new BlockPos(0, DECK_Y, 0), Blocks.OAK_PLANKS.defaultBlockState())
                .requireBlock(new BlockPos(-8, DECK_Y + 5, -30), Blocks.SEA_LANTERN.defaultBlockState())
                .requireBlock(new BlockPos(14, DECK_Y + 9, 12), Blocks.LIGHT_BLUE_CONCRETE.defaultBlockState());
    }

    @Override
    public Decorator decorate(ClientLevel level) {
        level.setDayTime(18000);
        level.setRainLevel(1.0f);
        level.setThunderLevel(0.15f);
        List<EffectHandle<WorldLight>> lights = new ArrayList<>();
        for (int z : LAMP_Z) {
            for (int x : new int[]{-PIER_HALF_WIDTH - 1, PIER_HALF_WIDTH + 1}) {
                lights.add(WorldLights.spawn(level, LightSource.point(x + 0.5, DECK_Y + 5.5, z + 0.5)
                        .temperature(2300).intensity(42).range(14).build()));
            }
        }
        // Neon washing the wet deck from the east warehouse face.
        lights.add(WorldLights.spawn(level, LightSource.area(14.2, DECK_Y + 9.5, 16, 22f, 1.4f)
                .rotation(90, 0).color(new LightColor(0.32f, 0.74f, 1.0f)).intensity(2.4f).range(16).build()));
        lights.add(WorldLights.spawn(level, LightSource.area(14.2, DECK_Y + 2.6, 16, 22f, 1.2f)
                .rotation(90, 0).color(new LightColor(1.0f, 0.22f, 0.55f)).intensity(1.8f).range(14).build()));
        // One volume so the rain reads as lit air rather than falling lines.
        lights.add(WorldLights.spawn(level, LightSource.volumetric(0.5, DECK_Y + 4.5, -6)
                .temperature(8200).intensity(16).range(9).medium(0.09f, 0.30f).build()));
        return new BaseDecorator() {
            @Override public void frame(double seconds) {
                var pose = SHOTS.sample(seconds, width(), height());
                FilmRain.seed(new Vec3(pose.x(), pose.y(), pose.z()), 640);
            }
            @Override protected void release() {
                FilmRain.clear();
                lights.forEach(EffectHandle::remove);
            }
        };
    }
}
