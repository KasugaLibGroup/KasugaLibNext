package cn.kycraft.lattice.create.mixins.drive;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.lycoris.loconautics.compat.computercraft.CcControl;
import com.lycoris.loconautics.trainphysics.SableTrain;
import com.lycoris.loconautics.trainphysics.drive.SableTrainDriver;

import cn.kycraft.lattice.create.compat.drive.LoconauticsCcOwnership;
import cn.kycraft.lattice.create.compat.drive.LoconauticsDriveAdapter;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(value = SableTrainDriver.class, remap = false)
public abstract class LoconauticsDriverMixin {
    @WrapOperation(
            method = "onServerTick",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lcom/lycoris/loconautics/trainphysics/drive/TrainPropulsion;applyPropulsion(Lcom/lycoris/loconautics/trainphysics/SableTrain;)V"))
    private static void lattice$handover(SableTrain cart, Operation<Void> propulsion) {
        var cc = CcControl.get(cart.id());
        if (cc != null)
            ((LoconauticsCcOwnership) (Object) cc)
                    .lattice$setTdsControl(LoconauticsDriveAdapter.overridesDriver(cart));
        propulsion.call(cart);
    }

    @WrapOperation(
            method = "onServerTick",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lcom/lycoris/loconautics/trainphysics/drive/TrainPropulsion;applyDynamics(Lcom/lycoris/loconautics/trainphysics/SableTrain;)V"))
    private static void lattice$dispatch(SableTrain cart, Operation<Void> nativeDynamics) {
        LoconauticsDriveAdapter.applyLiveInput(cart);
        nativeDynamics.call(cart);
    }
}
