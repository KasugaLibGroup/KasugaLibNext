package test.lattice.modelling.demo.film;

import cn.kycraft.lattice.rendering.effect.EffectHandle;
import cn.kycraft.lattice.rendering.effect.builtin.light.WorldLight;
import cn.kycraft.lattice.rendering.effect.builtin.light.WorldLights;
import cn.kycraft.lattice.rendering.lighting.LightSource;
import cn.kycraft.lattice.rendering.models.mc.api.McModelHandle;
import cn.kycraft.lattice.scene.MinecraftStage;
import cn.kycraft.lattice.scene.SceneWarmup;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

import java.util.List;

/** A single downward-facing quad. The unmasked lamp is above its back face. */
public final class RoseWindowFilm implements Film {
    private final SpotlightFilm hall = new SpotlightFilm();
    private static final FilmShot SHOTS = new FilmShot(List.of(
            FilmShot.Key.of(0, 4, 69, 1, 15, -2, 54),
            FilmShot.Key.of(3, .5, 70, 2, 0, 10, 51),
            FilmShot.Key.of(6, -3, 75, 6.5, -27, 48, 54),
            FilmShot.Key.of(8, .5, 78, 12.2, 0, 84, 54)));

    @Override public String id() { return "rose"; }
    @Override public String title() { return "Rose Window"; }
    @Override public ResourceKey<Level> dimension() { return hall.dimension(); }
    @Override public Vec3 entry() { return hall.entry(); }
    @Override public float entryYaw() { return 0; }
    @Override public float entryPitch() { return 0; }
    @Override public int fps() { return 30; }
    @Override public int width() { return 1920; }
    @Override public int height() { return 1080; }
    @Override public int renderDistance() { return 6; }
    @Override public double seconds() { return 8; }
    @Override public FilmShot shots() { return SHOTS; }
    @Override public void build(MinecraftStage stage) { hall.build(stage); }
    @Override public SceneWarmup warmup(ClientLevel level) { return hall.warmup(level); }

    @Override public Decorator decorate(ClientLevel level) {
        McModelHandle panel = McModelHandle.of(ResourceLocation.parse("lattice:models/components/rose_window.bbmodel"),
                null, ResourceLocation.parse("lattice:film/rose"), new Vec3(.5, 72, 13.5));
        panel.scheduleAlways();
        if (!panel.mount()) throw new IllegalStateException("Rose window model unavailable");
        EffectHandle<WorldLight> lamp = WorldLights.spawn(level, LightSource.spot(.5, 76.95, 13.5)
                .temperature(3200).rotation(0, 90).cone(24, 27).range(23).intensity(3000).medium(.035f, .1f).build());
        WorldLights.VolumeQuality previous = WorldLights.volumeQuality();
        WorldLights.setVolumeQuality(new WorldLights.VolumeQuality(112, false));
        return new BaseDecorator() {
            @Override public void frame(double seconds) {
                panel.setRotationDegrees(0, (float) (seconds * 10), 0);
                // Fade the haze as the camera moves into the source to expose the projected pattern.
                float fade = (float) Math.clamp((seconds - 4.5) / 2, 0, 1);
                lamp.effect().source(lamp.effect().source().toBuilder().medium(.035f * (1 - fade), .1f).build());
            }

            @Override protected void release() {
                WorldLights.setVolumeQuality(previous);
                panel.destroy();
                lamp.remove();
            }
        };
    }
}
