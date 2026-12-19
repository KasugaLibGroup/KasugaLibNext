package cn.kycraft.lattice.create.mixins.drive;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.lycoris.loconautics.trainphysics.SableTrain;
import com.lycoris.loconautics.trainphysics.drive.TrainPropulsion;
import cn.kycraft.lattice.create.compat.drive.LoconauticsDriveAdapter;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(value = TrainPropulsion.class, remap = false)
public abstract class LoconauticsPropulsionMixin {
    @ModifyReturnValue(method = "tractionAccelLimit", at = @At("RETURN"))
    private static double lattice$traction(double available, SableTrain cart, double mass) {
        if (cart.isGhost() || LoconauticsDriveAdapter.nativeBrakeActive(cart)) return available;
        return LoconauticsDriveAdapter.command(cart)
                .map(command -> LoconauticsDriveAdapter.effortLimit(available, command)).orElse(available);
    }

    @ModifyReturnValue(method = "brakeLimit", at = @At("RETURN"))
    private static double lattice$braking(double available, SableTrain cart, double target, double speed) {
        if (cart.isGhost() || LoconauticsDriveAdapter.nativeBrakeActive(cart)) return available;
        if (LoconauticsDriveAdapter.scheduleRequiresBraking(cart, speed)) return available;
        return LoconauticsDriveAdapter.command(cart)
                .map(command -> LoconauticsDriveAdapter.brakingLimit(available, command)).orElse(available);
    }
}
