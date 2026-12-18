package cn.kycraft.lattice.create.mixins.drive;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.lycoris.loconautics.trainphysics.SableTrain;
import com.lycoris.loconautics.trainphysics.drive.SableTrainDriver;
import com.lycoris.loconautics.trainphysics.drive.TrainRailAdvance;
import com.lycoris.loconautics.trainphysics.rail.RailCarriage;
import com.lycoris.loconautics.trainphysics.state.CreateTrainShadow;
import com.lycoris.loconautics.trainphysics.state.SableTrainRegistry;

import cn.kycraft.lattice.create.content.train.device.AxleTravel;
import cn.kycraft.lattice.create.content.train.device.TrainDeviceManager;

import net.minecraft.world.phys.Vec3;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(
        value = {TrainRailAdvance.class, SableTrainDriver.class},
        remap = false)
public abstract class LoconauticsAxleMixin {
    // Both paths advance the on-track bogey cursors, including the pivot of a partially derailed
    // car.
    @WrapOperation(
            method = {
                "advanceRail(Lcom/lycoris/loconautics/trainphysics/SableTrain$Car;DLnet/minecraft/world/phys/Vec3;)V",
                "driveConstraintPivot"
            },
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lcom/lycoris/loconautics/trainphysics/rail/RailCarriage;tick()Lnet/minecraft/world/phys/Vec3;"))
    private static Vec3 lattice$moveBogey(
            RailCarriage rail, Operation<Vec3> move, @Local(argsOnly = true) SableTrain.Car car) {
        var cart = SableTrainRegistry.bySubLevel(car.subLevelId());
        if (cart == null || cart.isGhost() || cart.isDerailed()) return move.call(rail);
        var shadow = CreateTrainShadow.of(cart.id());
        if (shadow == null) return move.call(rail);
        if (!car.bogeys().isEmpty()
                && car.bogeys().stream()
                        .noneMatch(b -> b.rail() == rail && !cart.isBogeyOffTrack(b.localPos())))
            return move.call(rail);
        var owner = TrainDeviceManager.getManager(shadow);
        var front = (AxleTravel) rail.leading();
        var back = (AxleTravel) rail.trailing();
        var previousFront = front.lattice$setAxleOwner(owner);
        var previousBack = back.lattice$setAxleOwner(owner);
        var members = CreateTrainShadow.membersOf(shadow);
        int index = -1;
        for (int i = 0; i < members.size(); i++)
            if (members.get(i).cart().equals(cart.id())) {
                index = i;
                break;
            }
        java.util.UUID carriageId =
                index >= 0 && index < shadow.carriages.size()
                        ? ((cn.kycraft.lattice.create.compat.createconsist.CarriageIdentity)
                                        shadow.carriages.get(index))
                                .lattice$carriageId()
                        : null;
        boolean reversed =
                index >= 0 && CreateTrainShadow.senseOf(cart, members.get(index).reversed()) < 0;
        boolean first =
                car.bogeys().isEmpty()
                        ? rail == car.carriage()
                        : rail == car.bogeys().getFirst().rail();
        boolean last =
                car.bogeys().isEmpty()
                        ? rail == car.carriage()
                        : rail == car.bogeys().getLast().rail();
        var measured = carriageId == null ? java.util.OptionalDouble.empty()
                : cn.kycraft.lattice.create.compat.drive.ActualTrainSpeed.sample(shadow,
                        new cn.kycraft.lattice.create.content.train.device.TrainDeviceLocation(
                                shadow.id, index, carriageId, net.minecraft.core.BlockPos.ZERO), "LOCONAUTICS");
        // The pulse and speed use the same actual-motion coordinate, including rigid-body mode.
        int direction = measured.isPresent() && measured.getAsDouble() < 0 ? -1 : 1;
        var oldFront =
                front.lattice$setReference(
                        carriageId == null || measured.isEmpty() || measured.getAsDouble() == 0
                                ? null
                                : new cn.kycraft.lattice.create.content.train.device.AxleReference(
                                        carriageId,
                                        !reversed && first && index == 0,
                                        reversed && first && index == shadow.carriages.size()-1,
                                        direction,
                                        cart.level().getGameTime()));
        var oldBack =
                back.lattice$setReference(
                        carriageId == null || measured.isEmpty() || measured.getAsDouble() == 0
                                ? null
                                : new cn.kycraft.lattice.create.content.train.device.AxleReference(
                                        carriageId,
                                        reversed && last && index == 0,
                                        !reversed && last && index == shadow.carriages.size()-1,
                                        direction,
                                        cart.level().getGameTime()));
        try {
            return move.call(rail);
        } finally {
            back.lattice$setReference(oldBack);
            front.lattice$setReference(oldFront);
            back.lattice$setAxleOwner(previousBack);
            front.lattice$setAxleOwner(previousFront);
        }
    }
}
