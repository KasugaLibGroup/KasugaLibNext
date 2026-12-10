package lib.kasuga.create.compat.drive;

import com.simibubi.create.content.trains.entity.Train;

import lib.kasuga.create.content.train.device.TrainDeviceLocation;

import net.neoforged.fml.ModList;

import java.util.OptionalDouble;

/** Acquisition-only adapter. Only signed longitudinal speed leaves this boundary. */
public final class ActualTrainSpeed {
    private ActualTrainSpeed() {}

    public static double createMetersPerSecond(double blocksPerTick) {
        return blocksPerTick * 20;
    }

    public static OptionalDouble sample(Train train, TrainDeviceLocation location, String backend) {
        if (train == null || !train.id.equals(location.trainId())) return OptionalDouble.empty();
        if ((backend.equals("CREATE") || backend.equals("KASUGA"))
                && (NativeTdsCarrier.owns(train)
                        || lib.kasuga.create.content.train.drive.CreateDriveAdapter
                                .isLoconauticsShadow(train))) return OptionalDouble.empty();
        return switch (backend) {
            case "CREATE", "KASUGA" ->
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
