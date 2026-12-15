package cn.kycraft.lattice.mixins.modelling;

import net.minecraft.client.renderer.FogRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(FogRenderer.class)
public interface WorldViewFogAccessor {
    @Accessor("fogRed") static float lattice$red() { throw new AssertionError(); }
    @Accessor("fogRed") static void lattice$red(float value) { throw new AssertionError(); }
    @Accessor("fogGreen") static float lattice$green() { throw new AssertionError(); }
    @Accessor("fogGreen") static void lattice$green(float value) { throw new AssertionError(); }
    @Accessor("fogBlue") static float lattice$blue() { throw new AssertionError(); }
    @Accessor("fogBlue") static void lattice$blue(float value) { throw new AssertionError(); }
    @Accessor("targetBiomeFog") static int lattice$target() { throw new AssertionError(); }
    @Accessor("targetBiomeFog") static void lattice$target(int value) { throw new AssertionError(); }
    @Accessor("previousBiomeFog") static int lattice$previous() { throw new AssertionError(); }
    @Accessor("previousBiomeFog") static void lattice$previous(int value) { throw new AssertionError(); }
    @Accessor("biomeChangedTime") static long lattice$changedAt() { throw new AssertionError(); }
    @Accessor("biomeChangedTime") static void lattice$changedAt(long value) { throw new AssertionError(); }
}
