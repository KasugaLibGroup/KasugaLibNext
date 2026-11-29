package lib.kasuga.create.content.train.drive;

import lib.kasuga.create.compat.createconsist.TrainAssemblyChanged;
import lib.kasuga.create.content.train.device.TrainDeviceManager;
import lib.kasuga.create.content.train.device.TrainDeviceSystem;
import lib.kasuga.create.content.train.device.TrainDeviceSystemType;
import net.minecraft.resources.ResourceLocation;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.OptionalDouble;
import java.util.UUID;

/** Live equipment snapshots supplied by the rolling stock. Re-enumerate equipment on load. */
public final class TrainDynamicsSystem extends TrainDeviceSystem {
    public static final TrainDeviceSystemType<TrainDynamicsSystem> TYPE = TrainDeviceSystemType.of(
            ResourceLocation.fromNamespaceAndPath("kasuga_lib", "train_dynamics"), TrainDynamicsSystem::new);

    public record Axle(double tractionNewtons, double brakeNewtons) {
        public Axle {
            if (!Double.isFinite(tractionNewtons) || !Double.isFinite(brakeNewtons)
                    || tractionNewtons < 0 || brakeNewtons < 0) {
                throw new IllegalArgumentException("Invalid axle force rating");
            }
        }
    }

    /** External force is signed along the consist (e.g. gravity on a gradient), in newtons. */
    public record CarEquipment(double massKg, List<Axle> axles, double externalForceN, double rollingResistanceN) {
        public CarEquipment {
            if (!Double.isFinite(massKg) || massKg <= 0 || !Double.isFinite(externalForceN)
                    || !Double.isFinite(rollingResistanceN) || rollingResistanceN < 0) {
                throw new IllegalArgumentException("Invalid carriage dynamics");
            }
            axles = List.copyOf(axles);
        }
    }

    private final Map<UUID, CarEquipment> cars = new HashMap<>();
    private long lastStep = Long.MIN_VALUE;
    private OptionalDouble result = OptionalDouble.empty();

    public TrainDynamicsSystem(TrainDeviceManager manager) {
        super(manager);
    }

    public void report(UUID carriageId, CarEquipment equipment) {
        cars.put(Objects.requireNonNull(carriageId), Objects.requireNonNull(equipment));
    }

    @Override
    public void onConsistObserved(boolean reliable, TrainAssemblyChanged mapping) {
        if (!reliable) cars.clear();
        else if (mapping != null) cars.keySet().retainAll(mapping.after());
    }

    /** One block = one metre. At 20 ticks/s, acceleration in m/s² changes blocks/tick by a/400. */
    public OptionalDouble step(long tick, List<UUID> consist, CabCommand command, double speed) {
        if (lastStep == tick) return result;
        lastStep = tick;
        result = OptionalDouble.empty();
        if (!Double.isFinite(speed) || new HashSet<>(consist).size() != consist.size()) return result;
        double mass = 0, drive = 0, resistance = 0;
        for (UUID id : consist) {
            CarEquipment car = cars.get(id);
            if (car == null) return result;
            mass += car.massKg();
            drive += car.externalForceN();
            resistance += car.rollingResistanceN();
            for (Axle axle : car.axles()) {
                drive += command.signedTraction() * axle.tractionNewtons();
                resistance += command.brake() * axle.brakeNewtons();
            }
        }
        if (mass > 0) {
            double freeSpeed = speed + drive / (mass * 400);
            double magnitude = Math.max(0, Math.abs(freeSpeed) - resistance / (mass * 400));
            result = OptionalDouble.of(Math.copySign(magnitude, freeSpeed));
        }
        return result;
    }
}
