package cn.kycraft.lattice.create.mixins.drive;

import com.crystaelix.simurail.content.bogey.PhysicsBogeyBlockEntity;
import com.crystaelix.simurail.content.bogey.PhysicsBogeyGroup;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;

import cn.kycraft.lattice.create.compat.drive.SimurailDriveAdapter;
import cn.kycraft.lattice.create.content.train.drive.CabCommand;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

import java.util.Optional;

@Mixin(value = PhysicsBogeyBlockEntity.class, remap = false)
public abstract class SimurailBogeyMixin {
    @Shadow protected PhysicsBogeyGroup group;

    @Unique
    private Optional<CabCommand> lattice$command() {
        var bogey = (PhysicsBogeyBlockEntity) (Object) this;
        var level = bogey.getLevel();
        if (group == null || level == null || level.isClientSide) return Optional.empty();
        return SimurailDriveAdapter.command(group, level.getGameTime());
    }

    @ModifyReturnValue(method = "getStressMultiplier", at = @At("RETURN"))
    private float lattice$traction(float original) {
        return lattice$command()
                .map(
                        c ->
                                SimurailDriveAdapter.nativeMode(group)
                                        ? original * SimurailDriveAdapter.stressMultiplier(c)
                                        : SimurailDriveAdapter.stressMultiplier(c))
                .orElse(original);
    }

    @ModifyReturnValue(method = "getStressSign", at = @At("RETURN"))
    private float lattice$direction(float original) {
        var command = lattice$command();
        if (command.isEmpty() || SimurailDriveAdapter.nativeMode(group)) return original;
        var bogey = (PhysicsBogeyBlockEntity) (Object) this;
        int index = group.bogeys.indexOf(bogey);
        if (index < 0) return original;
        return SimurailDriveAdapter.stressSign(
                command.get(),
                bogey.getSpeed(),
                bogey.getFacing().getAxisDirection().getStep(),
                group.reverseStates.getBoolean(index));
    }

    @ModifyReturnValue(method = "getGroupBrakeStrength", at = @At("RETURN"))
    private float lattice$brake(float original) {
        return lattice$command()
                .map(
                        c ->
                                SimurailDriveAdapter.nativeMode(group)
                                        ? Math.max(original, SimurailDriveAdapter.groupBrake(c))
                                        : SimurailDriveAdapter.groupBrake(c))
                .orElse(original);
    }
}
