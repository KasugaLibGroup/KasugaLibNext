package test.lattice.modelling.demo.film;

import cn.kycraft.lattice.rendering.effect.EffectHandle;
import cn.kycraft.lattice.rendering.effect.builtin.light.WorldLight;
import cn.kycraft.lattice.rendering.effect.builtin.light.WorldLights;
import cn.kycraft.lattice.rendering.lighting.LightColor;
import cn.kycraft.lattice.rendering.lighting.LightMask;
import cn.kycraft.lattice.rendering.lighting.LightSource;
import cn.kycraft.lattice.scene.MinecraftStage;
import cn.kycraft.lattice.scene.SceneWarmup;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

import java.util.List;

/** A rotating aperture, two tracking lights and a suspended ring of scattering medium. */
public final class SpotlightFilm implements Film {
    private static final FilmShot SHOTS = new FilmShot(List.of(
            FilmShot.Key.of(0, 5.5, 69.3, -4.5, 16, -6, 53),
            FilmShot.Key.of(4, -1, 71.3, -2.5, -5, 2, 52),
            FilmShot.Key.of(10, -4, 77, 6.5, -37, 54, 56)));

    @Override public String id() { return "spotlight"; }
    @Override public String title() { return "Aperture"; }
    @Override public ResourceKey<Level> dimension() { return DustlightFilm.DIMENSION; }
    @Override public Vec3 entry() { return new Vec3(.5, 66, -7.5); }
    @Override public float entryYaw() { return 0; }
    @Override public float entryPitch() { return 0; }
    @Override public int fps() { return 30; }
    @Override public int width() { return 1920; }
    @Override public int height() { return 1080; }
    @Override public int renderDistance() { return 6; }
    @Override public double seconds() { return 10; }
    @Override public FilmShot shots() { return SHOTS; }

    @Override public void build(MinecraftStage stage) {
        stage.fill(new BlockPos(-14, 65, -10), new BlockPos(14, 65, 28), Blocks.POLISHED_DEEPSLATE.defaultBlockState());
        stage.fill(new BlockPos(-14, 81, -10), new BlockPos(14, 81, 28), Blocks.DEEPSLATE_TILES.defaultBlockState());
        for (int z : new int[]{-10, 28}) {
            stage.fill(new BlockPos(-14, 66, z), new BlockPos(14, 80, z), Blocks.DEEPSLATE_BRICKS.defaultBlockState());
        }
        for (int side : new int[]{-1, 1}) {
            int wall = side * 14;
            stage.fill(new BlockPos(wall, 66, -9), new BlockPos(wall, 80, 27), Blocks.DEEPSLATE_BRICKS.defaultBlockState());
            for (int z = 0; z <= 25; z += 5) {
                int x = side * 11;
                stage.fill(new BlockPos(x - 1, 66, z), new BlockPos(x + 1, 67, z + 1), Blocks.CHISELED_DEEPSLATE.defaultBlockState());
                stage.fill(new BlockPos(x, 68, z), new BlockPos(x, 80, z + 1), Blocks.POLISHED_BASALT.defaultBlockState());
                stage.block(new BlockPos(x - side, 68, z), Blocks.SOUL_LANTERN.defaultBlockState());
                for (int step = 1; step <= 4; step++) {
                    int inset = x - side * step;
                    stage.fill(new BlockPos(inset, 75 + step, z), new BlockPos(inset, 80, z + 1), Blocks.DEEPSLATE_TILES.defaultBlockState());
                }
                stage.fill(new BlockPos(-6, 80, z), new BlockPos(6, 80, z + 1), Blocks.POLISHED_BLACKSTONE.defaultBlockState());
            }
            for (int i = 0; i < 5; i++) {
                int x = side * (4 + i * 2);
                stage.fill(new BlockPos(x, 66, 26), new BlockPos(x, 78 - i, 27), Blocks.POLISHED_BASALT.defaultBlockState());
                stage.block(new BlockPos(x, 79 - i, 26), Blocks.OCHRE_FROGLIGHT.defaultBlockState());
            }
        }
        for (int x = -6; x <= 6; x++) {
            for (int z = -6; z <= 6; z++) {
                double radius = Math.hypot(x, z);
                if (radius > 6.5) continue;
                stage.block(new BlockPos(x, 65, 13 + z), (radius < 5.6 ? Blocks.SMOOTH_STONE : Blocks.CUT_COPPER).defaultBlockState());
            }
        }
        for (int x : new int[]{-8, 0, 8}) {
            int z = x == 0 ? 13 : 15;
            stage.fill(new BlockPos(x, 79, z), new BlockPos(x, 80, z), Blocks.CHAIN.defaultBlockState());
            stage.fill(new BlockPos(x - 1, 78, z - 1), new BlockPos(x + 1, 78, z + 1), Blocks.POLISHED_BLACKSTONE.defaultBlockState());
            stage.block(new BlockPos(x, 77, z), (x == 0 ? Blocks.OCHRE_FROGLIGHT : Blocks.SEA_LANTERN).defaultBlockState());
        }
    }

    @Override public SceneWarmup warmup(ClientLevel level) {
        return SceneWarmup.forArea(level, new BlockPos(-14, 65, -10), new BlockPos(14, 81, 28))
                .requireBlock(new BlockPos(0, 65, 13), Blocks.SMOOTH_STONE.defaultBlockState())
                .requireBlock(new BlockPos(0, 77, 13), Blocks.OCHRE_FROGLIGHT.defaultBlockState())
                .requireBlock(new BlockPos(0, 74, 28), Blocks.DEEPSLATE_BRICKS.defaultBlockState());
    }

    @Override public Decorator decorate(ClientLevel level) {
        LightMask aperture = LightMask.projected(256, (u, v) -> {
            double radius = Math.hypot(u, v);
            double petal = .48 + .27 * Math.cos(8 * Math.atan2(v, u));
            double rim = .03 - Math.abs(radius - .85);
            double flower = Math.max(.12 - radius, Math.min(radius - .2, petal - radius));
            return Math.clamp(.5 + 45 * Math.max(rim, flower), 0, 1);
        });
        LightMask ring = LightMask.volume(40, (x, y, z) -> {
            double distance = Math.hypot(Math.hypot(x, y) - .55, z);
            return Math.max(0, 1 - distance / .105);
        });
        EffectHandle<WorldLight> gold = WorldLights.spawn(level, LightSource.spot(.5, 76.95, 13.5)
                .temperature(3000).rotation(0, 90).cone(25, 27).mask(aperture)
                .range(24).intensity(2400).medium(.020f, .1f).build());
        EffectHandle<WorldLight> halo = WorldLights.spawn(level, LightSource.volumetric(.5, 71.5, 24)
                .temperature(2400).range(5.5f).intensity(1450).medium(.28f, 0).mask(ring).build());
        EffectHandle<WorldLight> left = trackingLight(level, -8);
        EffectHandle<WorldLight> right = trackingLight(level, 8);
        WorldLights.VolumeQuality previous = WorldLights.volumeQuality();
        WorldLights.setVolumeQuality(new WorldLights.VolumeQuality(112, false));
        return new BaseDecorator() {
            @Override public void frame(double seconds) {
                float pitch = (float) (62 + 17 * Math.cos(seconds * Math.PI / 4));
                aim(left.effect(), 108, pitch);
                aim(right.effect(), -108, pitch);
                aim(gold.effect(), (float) (seconds * 12), 90);
                aim(halo.effect(), (float) (30 * Math.sin(seconds)), 0);
            }

            @Override protected void release() {
                WorldLights.setVolumeQuality(previous);
                gold.remove();
                halo.remove();
                left.remove();
                right.remove();
            }
        };
    }

    private static EffectHandle<WorldLight> trackingLight(ClientLevel level, int x) {
        return WorldLights.spawn(level, LightSource.spot(x + .5, 76.95, 15.5)
                .color(new LightColor(.085f, .52f, 1)).cone(6, 12)
                .range(23).intensity(950).medium(.065f, .1f).build());
    }

    private static void aim(WorldLight light, float yaw, float pitch) {
        light.source(light.source().toBuilder().rotation(yaw, pitch).build());
    }
}
