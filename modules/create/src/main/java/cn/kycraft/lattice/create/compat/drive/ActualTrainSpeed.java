package cn.kycraft.lattice.create.compat.drive;

import com.simibubi.create.content.trains.entity.Train;

import cn.kycraft.lattice.create.content.train.device.TrainDeviceLocation;

import net.neoforged.fml.ModList;

import java.util.OptionalDouble;
import java.util.Optional;
import java.util.UUID;

import cn.kycraft.lattice.create.content.train.circuit.TrainCircuitSystem;
import cn.kycraft.lattice.create.content.train.security.TrainInputEvents;
import cn.kycraft.lattice.create.compat.createconsist.CarriageIdentity;
import net.minecraft.world.phys.Vec3;

/** Acquisition boundary for actual longitudinal motion and the selected physical cab reference. */
public final class ActualTrainSpeed {
    private ActualTrainSpeed() {}

    public static double createMetersPerSecond(double blocksPerTick) {
        return blocksPerTick * 20;
    }

    /** Direction comparison in the vehicle's own placement frame; zero is an invalid side cab. */
    public static int placementDirection(Vec3 facing, Vec3 longitudinal) {
        if (!Double.isFinite(facing.lengthSqr()) || !Double.isFinite(longitudinal.lengthSqr())
                || facing.lengthSqr() < 1e-12 || longitudinal.lengthSqr() < 1e-12) return 0;
        double alignment = facing.normalize().dot(longitudinal.normalize());
        return Math.abs(alignment) < .9 ? 0 : alignment > 0 ? 1 : -1;
    }

    public static Optional<TrainInputEvents.Speed> input(
            Train train, TrainDeviceLocation location, String backend,
            Optional<TrainCircuitSystem.CabPlacement> selected,
            java.util.List<TrainCircuitSystem.CabPlacement> placements) {
        var measured = sample(train, location, backend);
        if (measured.isEmpty() || train.carriages.isEmpty()) return Optional.empty();
        String axisKey = backend.equals("SIMURAIL")
                ? ExternalTrainCarriers.axisKey(location)
                : longitudinal(train, location, backend).map(v -> v.normalize().toString()).orElse(null);
        if (axisKey == null) return Optional.empty();
        var identities = train.carriages.stream()
                .map(c -> ((CarriageIdentity) c).lattice$carriageId()).toList();
        if (identities.stream().anyMatch(java.util.Objects::isNull)) return Optional.empty();
        var ends = backend.equals("SIMURAIL") ? ExternalTrainCarriers.referenceCarriages(location)
                : Optional.of(java.util.List.of(identities.getFirst(), identities.getLast()));
        TrainInputEvents.MotionFrame frame = null;
        if (ends.isPresent()) {
            UUID frameId = UUID.nameUUIDFromBytes(
                    (backend + "/" + train.id + "/" + identities + "/" + axisKey + "/" + ends.get())
                            .getBytes(java.nio.charset.StandardCharsets.UTF_8));
            frame = new TrainInputEvents.MotionFrame(frameId, ends.get().getFirst(), ends.get().getLast());
        }
        TrainInputEvents.CabReference reference = null;
        var errors = new java.util.LinkedHashMap<UUID, String>();
        for (var placement : placements) {
            if (!placement.location().carriageId().equals(location.carriageId())) continue;
            var axis = longitudinal(train, placement.location(), backend);
            if (axis.isEmpty()) continue;
            int direction = placementDirection(Vec3.atLowerCornerOf(placement.facing().getNormal()), axis.get());
            if (direction == 0) errors.put(placement.id(), "控制台方向错误");
            else if (frame != null && selected.isPresent() && selected.get().id().equals(placement.id()))
                reference = new TrainInputEvents.CabReference(placement.id(), frame, direction);
        }
        return Optional.of(new TrainInputEvents.Speed(measured.getAsDouble(), frame, reference, errors));
    }

    private static Optional<Vec3> longitudinal(Train train, TrainDeviceLocation location, String backend) {
        if (location.carriageIndex() >= train.carriages.size()) return Optional.empty();
        if (backend.equals("SIMURAIL")) return ExternalTrainCarriers.localLongitudinal(location);
        if (backend.equals("LOCONAUTICS")) return LoconauticsSpeed.longitudinal(train, location);
        var directions = new java.util.HashSet<net.minecraft.core.Direction>();
        train.carriages.get(location.carriageIndex()).forEachPresentEntity(entity -> {
            if (!entity.isRemoved() && entity.getContraption() != null)
                // The opposite local axis points from the leading bogey toward the trailing one.
                directions.add(entity.getInitialOrientation().getClockWise());
        });
        return directions.size() == 1
                ? Optional.of(Vec3.atLowerCornerOf(directions.iterator().next().getNormal()))
                : Optional.empty();
    }

    public static OptionalDouble sample(Train train, TrainDeviceLocation location, String backend) {
        if (train == null || !train.id.equals(location.trainId())) return OptionalDouble.empty();
        if ((backend.equals("CREATE") || backend.equals("LATTICE"))
                && (NativeTdsCarrier.owns(train)
                        || cn.kycraft.lattice.create.content.train.drive.CreateDriveAdapter
                                .isLoconauticsShadow(train))) return OptionalDouble.empty();
        return switch (backend) {
            case "CREATE", "LATTICE" ->
                    Double.isFinite(train.speed)
                            ? OptionalDouble.of(createMetersPerSecond(train.speed))
                            : OptionalDouble.empty();
            case "LOCONAUTICS" ->
                    ModList.get().isLoaded("loconautics")
                            ? LoconauticsSpeed.sample(train, location)
                            : OptionalDouble.empty();
            case "SIMURAIL" ->
                    ModList.get().isLoaded("simurail")
                            ? ExternalTrainCarriers.speed(location)
                            : OptionalDouble.empty();
            default -> OptionalDouble.empty();
        };
    }

    private static final class LoconauticsSpeed {
        static Optional<Vec3> longitudinal(Train train, TrainDeviceLocation location) {
            var members = com.lycoris.loconautics.trainphysics.state.CreateTrainShadow.membersOf(train);
            if (location.carriageIndex() >= members.size()) return Optional.empty();
            var member = members.get(location.carriageIndex());
            var cart = com.lycoris.loconautics.trainphysics.state.SableTrainRegistry.all().stream()
                    .filter(c -> c.id().equals(member.cart())).findFirst().orElse(null);
            if (cart == null || cart.car() == null) return Optional.empty();
            var axis = new org.joml.Vector3d(cart.car().localLead()).sub(cart.car().localTrail());
            double sense = com.lycoris.loconautics.trainphysics.state.CreateTrainShadow.senseOf(cart, member.reversed());
            return Optional.of(new Vec3(axis.x, axis.y, axis.z).scale(sense));
        }

        static OptionalDouble sample(Train train, TrainDeviceLocation location) {
            var members =
                    com.lycoris.loconautics.trainphysics.state.CreateTrainShadow.membersOf(train);
            if (location.carriageIndex() >= members.size()) return OptionalDouble.empty();
            var member = members.get(location.carriageIndex());
            var cart =
                    com.lycoris.loconautics.trainphysics.state.SableTrainRegistry.all().stream()
                            .filter(c -> c.id().equals(member.cart()))
                            .findFirst()
                            .orElse(null);
            if (cart == null || cart.car() == null) return OptionalDouble.empty();
            double sense =
                    com.lycoris.loconautics.trainphysics.state.CreateTrainShadow.senseOf(
                            cart, member.reversed());
            if (!cart.isPhysics() || cart.isGhost()) {
                // Rail/ghost logical motion is stored in blocks per game tick.
                double speed = cart.speed() * 20 * sense;
                return Double.isFinite(speed) ? OptionalDouble.of(speed) : OptionalDouble.empty();
            }
            var body =
                    dev.ryanhcode.sable.api.sublevel.SubLevelContainer.getContainer(cart.level())
                            .getSubLevel(cart.car().subLevelId());
            if (!(body instanceof dev.ryanhcode.sable.sublevel.ServerSubLevel server))
                return OptionalDouble.empty();
            var local = new org.joml.Vector3d(cart.car().localLead()).sub(cart.car().localTrail());
            if (local.lengthSquared() < 1e-12) return OptionalDouble.empty();
            local.normalize();
            var normal =
                    body.logicalPose()
                            .transformNormal(
                                    new net.minecraft.world.phys.Vec3(local.x, local.y, local.z));
            double speed = server.latestLinearVelocity.dot(normal.x, normal.y, normal.z) * sense;
            return Double.isFinite(speed) ? OptionalDouble.of(speed) : OptionalDouble.empty();
        }
    }
}
