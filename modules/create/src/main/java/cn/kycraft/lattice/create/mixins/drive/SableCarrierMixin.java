package cn.kycraft.lattice.create.mixins.drive;

import dev.ryanhcode.sable.sublevel.ServerSubLevel;

import cn.kycraft.lattice.create.compat.drive.ExternalTrainCarriers;

import net.minecraft.nbt.CompoundTag;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = ServerSubLevel.class, remap = false)
public abstract class SableCarrierMixin {
    @Inject(method = "getUserDataTag", at = @At("RETURN"), cancellable = true)
    private void lattice$writeDeviceState(CallbackInfoReturnable<CompoundTag> result) {
        var body = (ServerSubLevel) (Object) this;
        var data = result.getReturnValue();
        if (data == null) {
            data = new CompoundTag();
            body.setUserDataTag(data);
            result.setReturnValue(data);
        }
        ExternalTrainCarriers.writeState(body, data);
    }
}
