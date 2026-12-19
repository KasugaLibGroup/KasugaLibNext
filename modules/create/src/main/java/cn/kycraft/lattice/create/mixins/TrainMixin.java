package cn.kycraft.lattice.create.mixins;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.simibubi.create.content.trains.entity.Train;
import com.simibubi.create.content.trains.entity.TravellingPoint;
import com.simibubi.create.content.trains.graph.DimensionPalette;
import com.simibubi.create.content.trains.graph.TrackGraph;
import com.simibubi.create.content.trains.signal.TrackEdgePoint;

import cn.kycraft.lattice.create.content.train.device.TrainDeviceManager;
import cn.kycraft.lattice.create.content.train.device.TrainDeviceProvider;
import cn.kycraft.lattice.create.content.train.device.sync.TrainDeviceSyncManager;
import cn.kycraft.lattice.create.content.train.drive.CreateDriveAdapter;
import cn.kycraft.lattice.structure.Pair;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.Level;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Map;
import java.util.Optional;
import java.util.UUID;

@Mixin(value = Train.class, remap = false)
public abstract class TrainMixin implements TrainDeviceProvider {

    @Unique private TrainDeviceManager lattice$manager;

    @Shadow public double speed;

    @Shadow
    protected abstract void updateNavigationTarget(Level level, double distance);

    @Unique private double lattice$initialSpeed;

    @Inject(method = "tick", at = @At("HEAD"))
    private void lattice$captureInitialSpeed(Level level, CallbackInfo ci) {
        lattice$initialSpeed = speed;
        if (lattice$manager != null && !level.isClientSide)
            lattice$manager.prepareControl(level, level.getGameTime());
    }

    @WrapOperation(
            method = "tick",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lcom/simibubi/create/content/trains/entity/Train;tickPassiveSlowdown()V"))
    public void doTickPassiveSlowdown(
            Train train, Operation<Void> original, @Local(argsOnly = true) Level level) {
        // GhostCreateStep also ticks its Create shadow to move the rail cursors.
        // Its speed already includes the Loconautics drive command.
        if (lattice$manager == null || CreateDriveAdapter.isLoconauticsShadow(train)) {
            original.call(train);
            return;
        }
        if (!level.isClientSide) {
            var next =
                    CreateDriveAdapter.step(
                            lattice$manager, level.getGameTime(), lattice$initialSpeed);
            if (next.isPresent()) {
                double demand = next.getAsDouble();
                // Navigation has just computed this tick's permitted direction and movement.
                if (train.navigation.destination != null) {
                    demand =
                            speed >= 0
                                    ? Math.clamp(demand, 0, speed)
                                    : Math.clamp(demand, speed, 0);
                } else if (train.getCurrentStation() != null
                        && train.runtime.schedule != null
                        && !train.runtime.paused
                        && !train.runtime.completed) {
                    demand = 0;
                }
                original.call(train); // also resets Create's manualTick bookkeeping
                speed = demand;
                return;
            }
        }
        if (!level.isClientSide && lattice$manager.circuit().resolution().controlled()) {
            original.call(train);
            var resolved = lattice$manager.circuit().resolution();
            // An unavailable Lattice integrator must not silently hand traction back to Create.
            double candidate =
                    resolved.mode()
                                    == cn.kycraft.lattice.create.content.train.circuit.TrainCircuitSystem
                                            .TractionMode.LATTICE
                            ? lattice$initialSpeed
                            : speed;
            speed =
                    CreateDriveAdapter.constrainNative(
                            candidate, lattice$initialSpeed, train.acceleration(), resolved);
            return;
        }
        if (!lattice$manager.cancelSlowdown()) {
            original.call(train);
        }

        Optional<Double> speed = lattice$manager.beforeSpeed();

        speed.ifPresent(aDouble -> this.speed = aDouble);
    }

    // @TODO: using mixinexrtas to avoid ....
    @Redirect(
            method = "tick",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lcom/simibubi/create/content/trains/entity/Train;updateNavigationTarget(Lnet/minecraft/world/level/Level;D)V"))
    public void doUpdateNavigationTarget(Train train, Level level, double distance) {
        if (train.graph == null) return;
        this.updateNavigationTarget(level, distance);
        //        Lattice.STACKS.RAILWAY.getIntegrator(train).addDistance(distance);
        if (lattice$manager != null) {
            lattice$manager.tick(level);
            lattice$manager.notifySpeed(speed);
            lattice$manager.notifyDistance(distance);
        }
    }

    @Inject(method = "frontSignalListener", at = @At("RETURN"), cancellable = true)
    public void doFrontSignalListener(
            CallbackInfoReturnable<TravellingPoint.IEdgePointListener> ci) {
        TravellingPoint.IEdgePointListener oldListener = ci.getReturnValue();
        ci.setReturnValue(
                (distance, pair) -> {
                    TrackEdgePoint edgePoint = pair.getFirst();
                    //            if(edgePoint instanceof BogeyObserverEdgePoint observerEdgePoint){
                    //                observerEdgePoint.notifyBogey((Train)(Object)this);
                    //                return false;
                    //            }
                    if (lattice$manager != null
                            && lattice$manager.notifySignalFront(
                                    distance, Pair.of(pair.getFirst(), pair.getSecond())))
                        return true;
                    return oldListener.test(distance, pair);
                });
    }

    @Inject(method = "backSignalListener", at = @At("RETURN"), cancellable = true)
    public void doBackSignalListener(
            CallbackInfoReturnable<TravellingPoint.IEdgePointListener> ci) {
        TravellingPoint.IEdgePointListener oldListener = ci.getReturnValue();

        ci.setReturnValue(
                (distance, pair) -> {
                    TrackEdgePoint edgePoint = pair.getFirst();
                    //            if(edgePoint instanceof BogeyObserverEdgePoint observerEdgePoint){
                    //                observerEdgePoint.notifyBogey((Train)(Object)this);
                    //                return false;
                    //            }
                    if (lattice$manager != null
                            && lattice$manager.notifySignalBack(
                                    distance, Pair.of(pair.getFirst(), pair.getSecond())))
                        return false;
                    return oldListener.test(distance, pair);
                });
    }

    @Inject(method = "<init>*", at = @At("RETURN"))
    public void onConstruct(CallbackInfo ci) {
        this.lattice$manager = new TrainDeviceManager((Train) (Object) this);
    }

    @Inject(method = "read", at = @At("RETURN"))
    private static void onRead(
            CompoundTag tag,
            HolderLookup.Provider registries,
            Map<UUID, TrackGraph> trackNetworks,
            DimensionPalette dimensions,
            CallbackInfoReturnable<Train> cir) {
        ((TrainDeviceProvider) cir.getReturnValue()).lattice$getDeviceManager().read(tag);
    }

    @Inject(method = "write", at = @At("RETURN"))
    private void onWrite(
            DimensionPalette dimensions,
            HolderLookup.Provider registries,
            CallbackInfoReturnable<CompoundTag> cir) {
        CompoundTag tag = cir.getReturnValue();
        this.lattice$manager.write(tag);
    }

    @Override
    public TrainDeviceManager lattice$getDeviceManager() {
        return this.lattice$manager;
    }

    @Inject(method = "disassemble", at = @At("RETURN"))
    public void onDisassemble(
            Direction assemblyDirection, BlockPos pos, CallbackInfoReturnable<Boolean> cir) {
        if (!cir.getReturnValue()) return;
        if (this.lattice$manager != null) {
            this.lattice$manager.notifyDisassemble(assemblyDirection, pos);
        }
        TrainDeviceSyncManager.get().clearTrain(((Train) (Object) this).id);
    }

    @Inject(method = "collectInitiallyOccupiedSignalBlocks", at = @At("RETURN"))
    public void onCollectInitiallyOccupiedSignalBlocks(CallbackInfo ci) {
        if (this.lattice$manager != null) {
            this.lattice$manager.notifySignalCollection();
        }
    }

    @Inject(method = "earlyTick", at = @At("RETURN"))
    public void onEarlyTick(Level level, CallbackInfo ci) {
        if (this.lattice$manager != null) {
            this.lattice$manager.earlyTick(level);
        }
    }
}
