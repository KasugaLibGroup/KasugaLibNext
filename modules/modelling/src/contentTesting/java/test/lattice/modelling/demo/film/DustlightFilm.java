package test.lattice.modelling.demo.film;

import cn.kycraft.lattice.rendering.effect.EffectHandle;
import cn.kycraft.lattice.rendering.effect.builtin.cloud.CloudEffects;
import cn.kycraft.lattice.rendering.effect.builtin.light.WorldLight;
import cn.kycraft.lattice.rendering.effect.builtin.light.WorldLights;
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

import java.util.List;

/**
 * Dustlight — three shafts of light falling through ceiling slits into a dark stone hall.
 *
 * <p>The point is the volumetric world light: the beams are integrated through a scattering medium
 * rather than drawn as billboards, and the drifting motes reuse the film particle volume so the air
 * itself is visible.</p>
 */
public final class DustlightFilm implements Film {
    static final ResourceKey<Level> DIMENSION = ResourceKey.create(
            Registries.DIMENSION, ResourceLocation.fromNamespaceAndPath("lattice_demo", "dustlight_film"));
    private static final int FLOOR_Y = 65;
    private static final int CEILING_Y = 81;
    private static final int MIN_X = -12, MAX_X = 12, MIN_Z = -4, MAX_Z = 28;
    private static final int[] SHAFT_Z = {8, 15, 22};

    private static final FilmShot SHOTS = new FilmShot(List.of(
            FilmShot.Key.of(0, -4.7, 69, -2.5, -9, -4, 58),
            FilmShot.Key.linear(7, -3.7, 69.4, 4.5, -10, -6, 60),
            FilmShot.Key.of(13, -2.5, 70.6, 11, -13, -13, 62),
            FilmShot.Key.of(20, -4.1, 72.2, 14, -19, -15, 59)));

    @Override public String id() { return "dustlight"; }
    @Override public String title() { return "Dustlight"; }
    @Override public ResourceKey<Level> dimension() { return DIMENSION; }
    @Override public Vec3 entry() { return new Vec3(0.5, 66, -2.5); }
    @Override public float entryYaw() { return 0; }
    @Override public float entryPitch() { return 0; }
    @Override public int fps() { return 30; }
    @Override public int width() { return 1920; }
    @Override public int height() { return 1080; }
    @Override public int renderDistance() { return 6; }
    @Override public double seconds() { return 20; }
    @Override public FilmShot shots() { return SHOTS; }

    @Override
    public void build(MinecraftStage stage) {
        stage.level().setDayTime(6000);
        stage.fill(new BlockPos(MIN_X, FLOOR_Y, MIN_Z), new BlockPos(MAX_X, FLOOR_Y, MAX_Z),
                Blocks.POLISHED_DEEPSLATE.defaultBlockState());
        stage.fill(new BlockPos(MIN_X, FLOOR_Y + 1, MIN_Z), new BlockPos(MIN_X, CEILING_Y, MAX_Z),
                Blocks.DEEPSLATE_BRICKS.defaultBlockState());
        stage.fill(new BlockPos(MAX_X, FLOOR_Y + 1, MIN_Z), new BlockPos(MAX_X, CEILING_Y, MAX_Z),
                Blocks.DEEPSLATE_BRICKS.defaultBlockState());
        stage.fill(new BlockPos(MIN_X + 1, FLOOR_Y + 1, MIN_Z), new BlockPos(MAX_X - 1, CEILING_Y, MIN_Z),
                Blocks.DEEPSLATE_BRICKS.defaultBlockState());
        stage.fill(new BlockPos(MIN_X + 1, FLOOR_Y + 1, MAX_Z), new BlockPos(MAX_X - 1, CEILING_Y, MAX_Z),
                Blocks.DEEPSLATE_BRICKS.defaultBlockState());
        // Ceiling with three slits left open, so the sky above is the only source.
        stage.fill(new BlockPos(MIN_X, CEILING_Y, MIN_Z), new BlockPos(-2, CEILING_Y, MAX_Z),
                Blocks.DEEPSLATE_TILES.defaultBlockState());
        stage.fill(new BlockPos(2, CEILING_Y, MIN_Z), new BlockPos(MAX_X, CEILING_Y, MAX_Z),
                Blocks.DEEPSLATE_TILES.defaultBlockState());
        for (int z = MIN_Z; z <= MAX_Z; z++) {
            boolean open = false;
            for (int slit : SHAFT_Z) open |= z == slit || z == slit + 1;
            if (open) continue;
            stage.fill(new BlockPos(-1, CEILING_Y, z), new BlockPos(1, CEILING_Y, z),
                    Blocks.DEEPSLATE_TILES.defaultBlockState());
        }
        for (int z : new int[]{5, 12, 19, 26}) {
            for (int x : new int[]{-8, 8}) {
                stage.fill(new BlockPos(x - 1, FLOOR_Y + 1, z), new BlockPos(x + 1, FLOOR_Y + 2, z + 1),
                        Blocks.CHISELED_DEEPSLATE.defaultBlockState());
                stage.fill(new BlockPos(x, FLOOR_Y + 3, z), new BlockPos(x, CEILING_Y - 3, z + 1),
                        Blocks.POLISHED_BLACKSTONE_BRICKS.defaultBlockState());
                for (int step = 0; step < 4; step++) {
                    int inset = (8 - step) * Integer.signum(x);
                    stage.fill(new BlockPos(inset, CEILING_Y - 4 + step, z), new BlockPos(inset, CEILING_Y - 3 + step, z + 1),
                            Blocks.POLISHED_BLACKSTONE_BRICKS.defaultBlockState());
                }
                stage.block(new BlockPos(x, FLOOR_Y + 2, z - 1), Blocks.SOUL_LANTERN.defaultBlockState());
            }
            stage.fill(new BlockPos(-5, CEILING_Y - 1, z), new BlockPos(5, CEILING_Y - 1, z + 1),
                    Blocks.POLISHED_BLACKSTONE_BRICKS.defaultBlockState());
        }
        for (int z : SHAFT_Z) {
            stage.fill(new BlockPos(MAX_X, 74, z - 1), new BlockPos(MAX_X, 78, z + 1), Blocks.AIR.defaultBlockState());
        }
        stage.fill(new BlockPos(-3, FLOOR_Y, 3), new BlockPos(3, FLOOR_Y, 24), Blocks.POLISHED_DEEPSLATE.defaultBlockState());
        stage.fill(new BlockPos(-3, FLOOR_Y + 1, 20), new BlockPos(3, FLOOR_Y + 1, 25), Blocks.DEEPSLATE_TILE_STAIRS.defaultBlockState());
        stage.fill(new BlockPos(-1, FLOOR_Y + 1, 21), new BlockPos(1, FLOOR_Y + 2, 23),
                Blocks.POLISHED_DEEPSLATE.defaultBlockState());
        stage.block(new BlockPos(0, FLOOR_Y + 3, 22), Blocks.OCHRE_FROGLIGHT.defaultBlockState());
        stage.block(new BlockPos(0, FLOOR_Y + 4, 22), Blocks.AMETHYST_BLOCK.defaultBlockState());
    }

    @Override
    public SceneWarmup warmup(ClientLevel level) {
        return SceneWarmup.forArea(level, new BlockPos(MIN_X, FLOOR_Y, MIN_Z), new BlockPos(MAX_X, CEILING_Y, MAX_Z))
                .requireBlock(new BlockPos(0, FLOOR_Y, 10), Blocks.POLISHED_DEEPSLATE.defaultBlockState())
                .requireBlock(new BlockPos(0, FLOOR_Y + 1, 22), Blocks.POLISHED_DEEPSLATE.defaultBlockState())
                .requireBlock(new BlockPos(6, CEILING_Y, 6), Blocks.DEEPSLATE_TILES.defaultBlockState())
                .requireBlock(new BlockPos(MIN_X, FLOOR_Y + 3, 10), Blocks.DEEPSLATE_BRICKS.defaultBlockState());
    }

    @Override
    public Decorator decorate(ClientLevel level) {
        level.setDayTime(6000);
        level.setRainLevel(0);
        level.setThunderLevel(0);
        boolean skyWasEnabled = CloudEffects.isSkyEnabled();
        CloudEffects.setSkyEnabled(false);
        EffectHandle<WorldLight> lamp = WorldLights.spawn(level, LightSource.point(0.5, FLOOR_Y + 2.4, 22)
                .temperature(3000).intensity(8).range(7).build());
        DustlightFog.start(level);
        return new BaseDecorator() {
            @Override public void frame(double seconds) {
                DustlightFog.time((float) seconds);
                FilmRain.seedDust(new Vec3(0.5, 72, 15), 320);
            }
            @Override protected void release() {
                FilmRain.clear();
                DustlightFog.stop();
                lamp.remove();
                CloudEffects.setSkyEnabled(skyWasEnabled);
            }
        };
    }
}
