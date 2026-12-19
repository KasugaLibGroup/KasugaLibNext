package cn.kycraft.lattice.create.content.train.drive;

import cn.kycraft.lattice.create.compat.createconsist.TrainAssemblyChanged;
import cn.kycraft.lattice.create.content.train.device.TrainDeviceManager;
import cn.kycraft.lattice.create.content.train.device.TrainDeviceSystem;
import cn.kycraft.lattice.create.content.train.device.TrainDeviceSystemType;

import net.minecraft.resources.ResourceLocation;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.OptionalDouble;
import java.util.UUID;
import java.util.function.ToDoubleFunction;

/** Live equipment snapshots supplied by the rolling stock. Re-enumerate equipment on load. */
public final class TrainDynamicsSystem extends TrainDeviceSystem {
    // Fixed gravity for this system's own speed integration, not a mod compatibility setting.
    private static final double GRAVITY_MPS2 = 9.81;
    public static final TrainDeviceSystemType<TrainDynamicsSystem> TYPE =
            TrainDeviceSystemType.of(
                    ResourceLocation.fromNamespaceAndPath("lattice", "train_dynamics"),
                    TrainDynamicsSystem::new);

    public record Axle(double tractionNewtons, double brakeNewtons) {
        public Axle {
            if (!Double.isFinite(tractionNewtons)
                    || !Double.isFinite(brakeNewtons)
                    || tractionNewtons < 0
                    || brakeNewtons < 0) {
                throw new IllegalArgumentException("Invalid axle force rating");
            }
        }
    }

    /**
     * Snapshot for the native speed integrator. Grade is rise / horizontal run in permille,
     * positive uphill along the same positive consist axis as speed and externalForceN. It is
     * upstream motion-state input; this system does not inspect track geometry. externalForceN
     * contains other signed forces only: grade force is generated separately. Reversing motion or
     * the reverser does not reverse gravity on this declared axis.
     */
    public record CarEquipment(
            double massKg,
            List<Axle> axles,
            double externalForceN,
            double rollingResistanceN,
            double uphillGradePermille) {
        /**
         * Legacy reports retain their external force unchanged and assume zero additional grade.
         */
        public CarEquipment(
                double massKg, List<Axle> axles, double externalForceN, double rollingResistanceN) {
            this(massKg, axles, externalForceN, rollingResistanceN, 0);
        }

        public CarEquipment {
            if (!Double.isFinite(massKg)
                    || massKg <= 0
                    || !Double.isFinite(externalForceN)
                    || !Double.isFinite(rollingResistanceN)
                    || rollingResistanceN < 0
                    || !Double.isFinite(uphillGradePermille)) {
                throw new IllegalArgumentException("Invalid carriage dynamics");
            }
            axles = List.copyOf(axles);
        }

        /**
         * Fixed native gravity: -m*g*sin(theta), with tan(theta) = grade / 1000. A positive uphill
         * grade therefore contributes negative force, in newtons.
         */
        public double gradeForceN() {
            return -massKg * gradeDecelerationMps2(uphillGradePermille);
        }
    }

    /** The fixed native model, also available to display consumers; no configurable gravity. */
    public static double gradeDecelerationMps2(double uphillGradePermille) {
        if (!Double.isFinite(uphillGradePermille)) throw new IllegalArgumentException("grade");
        double ratio = uphillGradePermille / 1000;
        return GRAVITY_MPS2 * (ratio / Math.hypot(1, ratio));
    }

    /**
     * Declared starter game vehicle per carriage, not a measurement or a guess from track/world
     * data. Rolling-stock integrations should report real equipment; those reports always take
     * precedence. This starter model is used only by the explicitly selected Lattice drive mode.
     */
    public CarEquipment basicVehicle =
            new CarEquipment(40_000, List.of(new Axle(80_000, 120_000)), 0, 400, 0);

    public enum EquipmentSource {
        UNAVAILABLE,
        REPORTED,
        BASIC,
        MIXED
    }

    private EquipmentSource equipmentSource = EquipmentSource.UNAVAILABLE;

    public EquipmentSource equipmentSource() {
        return equipmentSource;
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
        return step(tick, consist, command, id -> command.brake(), speed, false);
    }

    public OptionalDouble stepWithBasicVehicle(
            long tick, List<UUID> consist, CabCommand command, double speed) {
        return step(tick, consist, command, id -> command.brake(), speed, true);
    }

    public OptionalDouble stepWithBasicVehicle(
            long tick,
            List<UUID> consist,
            CabCommand command,
            ToDoubleFunction<UUID> carriageBrake,
            double speed) {
        return step(tick, consist, command, Objects.requireNonNull(carriageBrake), speed, true);
    }

    private OptionalDouble step(
            long tick,
            List<UUID> consist,
            CabCommand command,
            ToDoubleFunction<UUID> carriageBrake,
            double speed,
            boolean allowBasic) {
        if (lastStep == tick) return result;
        lastStep = tick;
        result = OptionalDouble.empty();
        equipmentSource = EquipmentSource.UNAVAILABLE;
        boolean usedBasic = false, usedReported = false;
        if (!Double.isFinite(speed) || new HashSet<>(consist).size() != consist.size())
            return result;
        double mass = 0, drive = 0, resistance = 0;
        for (UUID id : consist) {
            CarEquipment car = cars.get(id);
            if (car == null && allowBasic) {
                car = basicVehicle;
                usedBasic = true;
            } else if (car != null) usedReported = true;
            if (car == null) return result;
            double carBrake = Math.clamp(carriageBrake.applyAsDouble(id), 0d, 1d);
            mass += car.massKg();
            // Sum each car's gravity force before dividing by total mass. Different grades
            // are thereby mass-weighted, while other external forces are added exactly once.
            drive += car.gradeForceN() + car.externalForceN();
            resistance += car.rollingResistanceN();
            for (Axle axle : car.axles()) {
                drive += command.signedTraction() * axle.tractionNewtons();
                resistance += carBrake * axle.brakeNewtons();
            }
        }
        if (mass > 0) {
            equipmentSource =
                    usedBasic
                            ? (usedReported ? EquipmentSource.MIXED : EquipmentSource.BASIC)
                            : EquipmentSource.REPORTED;
            double freeSpeed = speed + drive / (mass * 400);
            double magnitude = Math.max(0, Math.abs(freeSpeed) - resistance / (mass * 400));
            result = OptionalDouble.of(Math.copySign(magnitude, freeSpeed));
        }
        return result;
    }
}
