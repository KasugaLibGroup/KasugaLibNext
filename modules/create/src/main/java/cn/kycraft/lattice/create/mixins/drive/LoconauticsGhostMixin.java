package cn.kycraft.lattice.create.mixins.drive;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalRef;
import com.lycoris.loconautics.content.boiler.BoilerStopAlert;
import com.lycoris.loconautics.content.boiler.BoilerSummary;
import com.lycoris.loconautics.trainphysics.SableTrain;
import com.lycoris.loconautics.trainphysics.signal.TrainSignals;
import com.lycoris.loconautics.trainphysics.state.GhostCreateStep;
import com.simibubi.create.content.trains.entity.Train;

import cn.kycraft.lattice.create.compat.drive.LoconauticsDriveAdapter;
import cn.kycraft.lattice.create.content.train.device.TrainDeviceManager;

import net.minecraft.world.level.Level;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Slice;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;

@Mixin(value = GhostCreateStep.class, remap = false)
public abstract class LoconauticsGhostMixin {
    @WrapOperation(
            method = "move",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lcom/simibubi/create/content/trains/entity/Train;tick(Lnet/minecraft/world/level/Level;)V"))
    private static void lattice$collectAxles(
            Train shadow,
            Level level,
            Operation<Void> tick,
            @Share("passes") LocalRef<List<Runnable>> passes) {
        passes.set(
                TrainDeviceManager.getManager(shadow)
                        .collectAxlePassages(() -> tick.call(shadow, level)));
    }

    // The earlier copyBack seats the bogeys before motion. Only the later one commits the step.
    @Inject(
            method = "move",
            slice =
                    @Slice(
                            from =
                                    @At(
                                            value = "INVOKE",
                                            target =
                                                    "Lcom/simibubi/create/content/trains/entity/Train;tick(Lnet/minecraft/world/level/Level;)V")),
            at =
                    @At(
                            value = "INVOKE",
                            shift = At.Shift.AFTER,
                            target =
                                    "Lcom/lycoris/loconautics/trainphysics/state/CreateTrainShadow;copyBack(Lcom/simibubi/create/content/trains/entity/Train;Ljava/util/List;)V"))
    private static void lattice$commitAxles(
            CallbackInfoReturnable<Boolean> ci, @Share("passes") LocalRef<List<Runnable>> passes) {
        passes.get().forEach(Runnable::run);
    }

    @Inject(method = "noteFromLive", at = @At("HEAD"))
    private static void lattice$restoreNativeDynamics(SableTrain cart, CallbackInfo ci) {
        if (LoconauticsDriveAdapter.restoreNativeInput(cart)) {
            LoconauticsDynamicsAccess.lattice$applyDynamics(cart);
        }
    }

    // Loconautics integrates the leader once, then copies its motion into the other rail cursors.
    @WrapOperation(
            method = "step",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lcom/lycoris/loconautics/trainphysics/SableTrain;tickMotion()V"))
    private static void lattice$driveGhost(
            SableTrain leader, Operation<Void> motion, @Local(ordinal = 0) List<SableTrain> cars) {
        var selected = LoconauticsDriveAdapter.selected(leader);
        if (selected.isEmpty()) {
            motion.call(leader);
            return;
        }

        double nativeTarget = leader.targetSpeed();
        double nativeAccel = leader.accel();
        var cab = selected.get();
        double cruise = 0;
        boolean held = TrainSignals.consistHeldAtRed(leader);
        BoilerSummary boiler = null;
        for (var car : cars) {
            cruise = Math.max(cruise, car.ghostCruise());
            held |= car.brakeHard() || car.brakeHold() || car.scheduleHold();
            if (boiler == null) boiler = car.boilerSummary();
        }
        // BoilerGhost uses the first boiler of a working scheduled consist.
        held |=
                boiler != null
                        && boiler.problem() != null
                        && BoilerStopAlert.hasWorkingSchedule(cars);
        double demand =
                cruise == 0 && cab.command().traction() > 0
                        ? leader.speed()
                        : LoconauticsDriveAdapter.target(
                                cab.command(), leader.speed(), cruise, cab.reversed());
        double effort = Math.max(cab.command().traction(), cab.command().brake());
        if (cab.mode()
                == cn.kycraft.lattice.create.content.train.circuit.TrainCircuitSystem.TractionMode.NATIVE) {
            demand =
                    cab.command().brake() > 0
                            ? 0
                            : cab.command().traction() == 0
                                    ? (leader.speed() >= 0
                                            ? Math.clamp(nativeTarget, 0, leader.speed())
                                            : Math.clamp(nativeTarget, leader.speed(), 0))
                                    : nativeTarget;
            effort = cab.command().brake() > 0 ? cab.command().brake() : 1;
        }
        if (held) {
            demand = 0;
            effort = 1;
        } else if (leader.isScheduleDriven()) {
            // Keep the schedule's station approach and signal speed restrictions, including a stop.
            demand = LoconauticsDriveAdapter.withinScheduleTarget(demand, nativeTarget);
            if (nativeTarget * Math.signum(leader.speed()) < Math.abs(leader.speed())) effort = 1;
        }
        try {
            leader.setTargetSpeed(demand);
            // Re-evaluate Loconautics' logical rate for this handle. The last live tick
            // may have been coasting, with no available acceleration recorded in accel().
            LoconauticsDynamicsAccess.lattice$applyDynamics(leader);
            leader.setAccel(leader.accel() * effort);
            motion.call(leader);
        } finally {
            // The native target is also propagated to followers. Keep cab input out of that state.
            leader.setTargetSpeed(nativeTarget);
            leader.setAccel(nativeAccel);
        }
    }
}
