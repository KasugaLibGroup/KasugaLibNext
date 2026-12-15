package cn.kycraft.lattice.mixins.modelling;

import net.minecraft.world.entity.WalkAnimationState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(WalkAnimationState.class)
public interface CameraWalkAnimationAccessor {
    @Accessor("speedOld") float lattice$previousSpeed();
    @Accessor("speedOld") void lattice$previousSpeed(float value);
    @Accessor("speed") float lattice$speed();
    @Accessor("speed") void lattice$speed(float value);
    @Accessor("position") float lattice$position();
    @Accessor("position") void lattice$position(float value);
}
