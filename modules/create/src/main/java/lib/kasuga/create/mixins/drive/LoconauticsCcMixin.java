package lib.kasuga.create.mixins.drive;

import com.llamalad7.mixinextras.sugar.Local;
import com.lycoris.loconautics.compat.computercraft.CcControl;
import com.lycoris.loconautics.trainphysics.SableTrain;
import com.lycoris.loconautics.trainphysics.door.TrainDoorsAccessor;
import com.lycoris.loconautics.trainphysics.drive.TrainSteeringAccessor;

import lib.kasuga.create.compat.drive.LoconauticsCcOwnership;
import lib.kasuga.create.compat.drive.LoconauticsDriveAdapter;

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

    @Unique private boolean kasuga$tdsControl;

    @Override
    public void kasuga$setTdsControl(boolean selected) {
        if (selected && !kasuga$tdsControl) clearTransmission();
        kasuga$tdsControl = selected;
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
    private static void kasuga$gateDrive(SableTrain cart, CallbackInfo ci, @Local CcControl cc) {
        if (!LoconauticsDriveAdapter.overridesDriver(cart)) return;
        Boolean doors = ((LoconauticsCcMixin) (Object) cc).doors;
        if (doors != null) TrainDoorsAccessor.setDoors(cart, doors);
        if (cc.steer() != null) TrainSteeringAccessor.steer(cart, cc.steer());
        ci.cancel();
    }
}
