package lib.kasuga.create.mixins.drive;

import com.crystaelix.simurail.content.bogey.PhysicsBogeyAxle;
import com.crystaelix.simurail.content.bogey.PhysicsBogeyBlockEntity;
import com.simibubi.create.content.trains.entity.TravellingPoint;
import com.simibubi.create.content.trains.graph.TrackGraph;

import lib.kasuga.create.compat.drive.ActualTrainSpeed;
import lib.kasuga.create.compat.drive.CommittedAxleCrossing;
import lib.kasuga.create.compat.drive.ExternalTrainCarriers;
import lib.kasuga.create.content.train.device.AxleReference;

import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = PhysicsBogeyAxle.class, remap = false)
public abstract class SimurailAxleMixin implements lib.kasuga.create.compat.drive.NativeAxleIdentity {
    @Shadow @Final protected PhysicsBogeyBlockEntity bogey;
    @Shadow protected TrackGraph trackGraph;
    @Shadow protected TravellingPoint trackPoint;
    @Unique private final CommittedAxleCrossing kasuga$committed = new CommittedAxleCrossing();

    @Override
    public java.util.UUID kasuga$carriageId() {
        var ownership = ExternalTrainCarriers.ownership(bogey);
        return ownership == null ? null : ownership.getSecond().carriageId();
    }

    @Inject(method = "updateGraph", at = @At("RETURN"))
    private void kasuga$committedPassage(boolean project, CallbackInfo ci) {
        // updateTrack may call updateGraph(false) to prepare a probe before its final true
        // projection. A probe neither publishes nor resets the last committed baseline.
        if (!project) return;
        if (!(bogey.getLevel() instanceof net.minecraft.server.level.ServerLevel level)) return;
        // updateGraph can run on the physics worker. Only immutable committed snapshots cross
        // this boundary; ownership lookup, edge sensors and bus publication run on the server.
        var snapshot = CommittedAxleCrossing.Snapshot.of(trackGraph, trackPoint);
        long tick = level.getGameTime();
        level.getServer().execute(() -> kasuga$deliver(project, snapshot, tick));
    }

    @Unique
    private void kasuga$deliver(
            boolean project, CommittedAxleCrossing.Snapshot snapshot, long tick) {
        var ownership = ExternalTrainCarriers.ownership(bogey);
        var group = bogey.getGroup();
        if (ownership == null || group == null || bogey.isRemoved()) {
            kasuga$committed.reset();
            return;
        }
        var manager = ownership.getFirst();
        var location = ownership.getSecond();
        if (!ExternalTrainCarriers.referenceGroupUnique(location, group)) {
            kasuga$committed.reset();
            return;
        }
        var measured = ActualTrainSpeed.sample(manager.getTrain(), location, "SIMURAIL");
        if (measured.isEmpty() || measured.getAsDouble() == 0) {
            kasuga$committed.reset();
            return;
        }
        int sense = ExternalTrainCarriers.referenceSense(location, group);
        if (sense == 0) {
            kasuga$committed.reset();
            return;
        }
        var reference =
                new AxleReference(
                        location.carriageId(),
                        (sense == 1 ? group.getLeadingAxle() : group.getTrailingAxle()) == (Object) this,
                        (sense == 1 ? group.getTrailingAxle() : group.getLeadingAxle()) == (Object) this,
                        measured.getAsDouble() > 0 ? 1 : -1,
                        tick);
        kasuga$committed.accept(
                snapshot, manager, reference, Math.abs(measured.getAsDouble()) / 20 + .1);
    }
}
