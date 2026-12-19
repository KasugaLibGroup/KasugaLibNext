package cn.kycraft.lattice.create.mixins.drive;

import com.llamalad7.mixinextras.sugar.Local;
import com.lycoris.loconautics.compat.computercraft.CcControl;
import com.lycoris.loconautics.trainphysics.SableTrain;
import com.lycoris.loconautics.trainphysics.door.TrainDoorsAccessor;
import com.lycoris.loconautics.trainphysics.drive.TrainSteeringAccessor;

import cn.kycraft.lattice.create.compat.drive.LoconauticsCcOwnership;
import cn.kycraft.lattice.create.compat.drive.LoconauticsDriveAdapter;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = CcControl.class, remap = false)
public abstract class LoconauticsCcMixin implements LoconauticsCcOwnership {
    @Shadow private Boolean doors;

    @Shadow
    private void clearTransmission() {
        throw new AssertionError();
    }

    @Unique private boolean lattice$tdsControl;

    @Override
    public void lattice$setTdsControl(boolean selected) {
        if (selected && !lattice$tdsControl) clearTransmission();
        lattice$tdsControl = selected;
    }

    // This point is after native released-steering cleanup and before any CC driving action.
    @Inject(
            method = "apply",
            at =
                    @At(
                            value = "FIELD",
                            target =
                                    "Lcom/lycoris/loconautics/compat/computercraft/CcControl;stopping:Z"),
            cancellable = true)
    private static void lattice$gateDrive(SableTrain cart, CallbackInfo ci, @Local CcControl cc) {
        if (!LoconauticsDriveAdapter.overridesDriver(cart)) return;
        Boolean doors = ((LoconauticsCcMixin) (Object) cc).doors;
        if (doors != null) TrainDoorsAccessor.setDoors(cart, doors);
        if (cc.steer() != null) TrainSteeringAccessor.steer(cart, cc.steer());
        ci.cancel();
    }
}
