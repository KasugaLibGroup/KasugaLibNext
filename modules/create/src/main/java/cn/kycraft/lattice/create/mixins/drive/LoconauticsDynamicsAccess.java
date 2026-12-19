package cn.kycraft.lattice.create.mixins.drive;

import com.lycoris.loconautics.trainphysics.SableTrain;
import com.lycoris.loconautics.trainphysics.drive.TrainPropulsion;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(value = TrainPropulsion.class, remap = false)
public interface LoconauticsDynamicsAccess {
    @Invoker("applyDynamics")
    static void lattice$applyDynamics(SableTrain cart) {
        throw new AssertionError();
    }
}
