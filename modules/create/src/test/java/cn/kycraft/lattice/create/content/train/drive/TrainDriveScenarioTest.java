package cn.kycraft.lattice.create.content.train.drive;

import static cn.kycraft.lattice.create.content.train.drive.CabCommand.Reverser.*;

import static org.junit.jupiter.api.Assertions.*;

import com.crystaelix.simurail.content.bogey.PhysicsBogeyGroup;
import com.lycoris.loconautics.trainphysics.SableTrain;
import com.simibubi.create.AllBlocks;
import com.simibubi.create.content.trains.entity.Carriage;
import com.simibubi.create.content.trains.entity.CarriageBogey;
import com.simibubi.create.content.trains.entity.Train;

import it.unimi.dsi.fastutil.booleans.BooleanArrayList;

import cn.kycraft.lattice.create.compat.createconsist.TrainAssemblies;
import cn.kycraft.lattice.create.compat.createconsist.TrainAssemblyChanged;
import cn.kycraft.lattice.create.compat.drive.LoconauticsDriveAdapter;
import cn.kycraft.lattice.create.compat.drive.SimurailDriveAdapter;
import cn.kycraft.lattice.create.content.train.device.TrainDeviceManager;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;

class TrainDriveScenarioTest {
    private static final UUID CAB_A = new UUID(0, 1);
    private static final UUID CAB_B = new UUID(0, 2);
    private static final List<UUID> CARS = List.of(new UUID(1, 1), new UUID(1, 2));
    private static final double EPS = 1e-9;

    record Phase(
            int start,
            String cab,
            CabCommand.Reverser reverser,
            int notch,
            double power,
            double brake,
            int direction) {
        CabCommand demand() {
            return new CabCommand(reverser, notch, 4, 4);
        }
    }

    private static final List<Phase> RUN =
            List.of(
                    new Phase(0, "native", NEUTRAL, 0, 0, 0, 0),
                    new Phase(10, "A", NEUTRAL, 4, 0, 0, 0),
                    new Phase(30, "A", FORWARD, 2, .5, 0, 1),
                    new Phase(70, "B", FORWARD, 4, 1, 0, 1),
                    new Phase(90, "B", FORWARD, 0, 0, 0, 0),
                    new Phase(110, "B", NEUTRAL, -2, 0, .5, 0),
                    new Phase(140, "B", NEUTRAL, -4, 0, 1, 0),
                    new Phase(160, "A", REVERSE, 4, 1, 0, -1),
                    new Phase(200, "A", REVERSE, -4, 0, 1, 0),
                    new Phase(230, "native", NEUTRAL, 0, 0, 0, 0));

    private static void reportEquipment(TrainDynamicsSystem dynamics, List<UUID> cars) {
        var powered = new TrainDynamicsSystem.Axle(40_000, 30_000);
        var trailer = new TrainDynamicsSystem.Axle(0, 30_000);
        dynamics.report(
                cars.getFirst(),
                new TrainDynamicsSystem.CarEquipment(24_000, List.of(powered, powered), 0, 200));
        dynamics.report(
                cars.getLast(),
                new TrainDynamicsSystem.CarEquipment(16_000, List.of(trailer, trailer), 0, 200));
    }

    private static void setHandles(TrainDrivingControl control, Phase phase) {
        if (phase.cab.equals("native")) {
            control.release();
            control.circuit()
                    .setTractionMode(
                            cn.kycraft.lattice.create.content.train.circuit.TrainCircuitSystem.TractionMode
                                    .NATIVE);
            return;
        }
        UUID active = phase.cab.equals("A") ? CAB_A : CAB_B;
        UUID standby = active.equals(CAB_A) ? CAB_B : CAB_A;
        control.submit(active, phase.demand());
        control.select(active);
        control.circuit()
                .setTractionMode(
                        cn.kycraft.lattice.create.content.train.circuit.TrainCircuitSystem.TractionMode
                                .LATTICE);
        control.submit(standby, new CabCommand(REVERSE, 3, 4, 4));
    }

    /** Same cab script for three production adapters. Empty output cells mean no TDS dispatch. */
    @Test
    void runAllBackendsAndExportCsv(@TempDir Path temp) throws Exception {
        var cars = new ArrayList<Carriage>();
        for (int i = 0; i < 2; i++) {
            var bogey = new CarriageBogey(AllBlocks.SMALL_BOGEY.get(), false, null);
            cars.add(new Carriage(bogey, null, 0));
        }
        var train = new Train(new UUID(3, 1), null, null, cars, List.of(4), true, 0);
        var manager = TrainDeviceManager.getManager(train);
        var create =
                manager.drivingControl()
                        .at(
                                new cn.kycraft.lattice.create.content.train.device.TrainDeviceLocation(
                                        train.id,
                                        0,
                                        TrainAssemblies.carriageIds(train).getFirst(),
                                        net.minecraft.core.BlockPos.ZERO));
        assertTrue(CreateDriveAdapter.step(manager, 0, 0).isEmpty());
        reportEquipment(
                manager.getOrCreateSystem(TrainDynamicsSystem.TYPE),
                TrainAssemblies.carriageIds(train));
        var group = new PhysicsBogeyGroup(List.of(), new BooleanArrayList(), null);
        var simurail = SimurailDriveAdapter.controls(group);
        var loco = new TrainDrivingControl();
        var cart = new SableTrain(CARS.getFirst(), null, null, true);
        cart.setPowered(true);
        cart.setSpeed(0.125); // Fixed sensor input for the native command contract.
        var rows = new ArrayList<String>();
        rows.add(
                "tick,time_s,backend,source,reverser,notch,traction,brake,create_speed_bpt,"
                    + "sim_stress_multiplier,sim_stress_sign,sim_group_brake,loco_traction_limit_mps2,"
                    + "loco_target_bpt,loco_brake_scale");
        int phaseIndex = 0;
        double speed = 0;
        for (int tick = 0; tick < 240; tick++) {
            if (phaseIndex + 1 < RUN.size() && RUN.get(phaseIndex + 1).start == tick) phaseIndex++;
            Phase phase = RUN.get(phaseIndex);
            if (tick == phase.start) {
                for (var control : List.of(create, simurail, loco)) setHandles(control, phase);
            }
            var expected =
                    phase.cab.equals("native") ? Optional.empty() : Optional.of(phase.demand());
            var simCommand = SimurailDriveAdapter.command(group, tick);
            var locoCommand = loco.command(tick);
            assertEquals(expected, create.command(tick));
            assertEquals(expected, simCommand);
            assertEquals(expected, locoCommand);
            var next = CreateDriveAdapter.step(manager, tick, speed);
            assertEquals(expected.isPresent(), next.isPresent());
            if (expected.isEmpty()) {
                for (String name : List.of("Create", "Simurail", "Loconautics")) {
                    rows.add(row(tick, name, phase, null, null, null, null, null, null, null));
                }
                continue;
            }
            double previous = speed;
            speed = next.orElseThrow();
            // 40 t, 80 kN power, 120 kN brake, 400 N rolling drag. Independent reference in m/s.
            double predicted = previous * 20 + phase.direction * 2 * phase.power / 20;
            double remaining = Math.max(0, Math.abs(predicted) - (3 * phase.brake + .01) / 20);
            assertEquals(
                    Math.copySign(remaining, predicted) / 20, speed, EPS, "Create tick " + tick);
            assertEquals(speed, CreateDriveAdapter.step(manager, tick, 999).orElseThrow(), EPS);
            if (tick == 159 || tick == 229) assertEquals(0, speed, EPS);
            rows.add(row(tick, "Create", phase, speed, null, null, null, null, null, null));

            var command = simCommand.orElseThrow();
            float multiplier = SimurailDriveAdapter.stressMultiplier(command);
            float sign = SimurailDriveAdapter.stressSign(command, -64, 1, false);
            float brake = SimurailDriveAdapter.groupBrake(command);
            assertEquals(phase.power, multiplier, EPS);
            assertEquals(-phase.direction, sign, EPS);
            assertEquals(
                    phase.direction, SimurailDriveAdapter.stressSign(command, -64, 1, true), EPS);
            assertEquals(phase.brake, brake, EPS);
            rows.add(row(tick, "Simurail", phase, null, multiplier, sign, brake, null, null, null));

            command = locoCommand.orElseThrow();
            cart.setTargetSpeed(
                    0.8); // Native propulsion publishes the available envelope each tick.
            LoconauticsDriveAdapter.apply(cart, command, false);
            double effort = LoconauticsDriveAdapter.effortLimit(3, command);
            assertEquals(3 * phase.power, effort, EPS);
            double target = phase.power > 0 ? .8 * phase.direction : phase.brake > 0 ? 0 : .125;
            assertEquals(target, cart.targetSpeed(), EPS);
            assertEquals(phase.brake, cart.brakeScale(), EPS);
            assertEquals(phase.brake > 0, cart.isBraked());
            assertEquals(.125, cart.speed(), EPS);
            rows.add(
                    row(
                            tick,
                            "Loconautics",
                            phase,
                            null,
                            null,
                            null,
                            null,
                            effort,
                            cart.targetSpeed(),
                            cart.brakeScale()));
        }
        String output = System.getenv("TDS_ADAPTER_CSV");
        Path csv =
                output == null
                        ? temp.resolve("adapter-trace.csv")
                        : Path.of(output).toAbsolutePath();
        Files.createDirectories(csv.getParent());
        Files.write(csv, rows);
        assertEquals(721, Files.readAllLines(csv).size());
    }

    private static String row(int tick, String backend, Phase p, Number... outputs) {
        boolean nativeMode = p.cab.equals("native");
        return String.join(
                ",",
                Integer.toString(tick),
                Double.toString(tick / 20d),
                backend,
                p.cab,
                nativeMode ? "" : p.reverser.name(),
                nativeMode ? "" : Integer.toString(p.notch),
                nativeMode ? "" : Double.toString(p.demand().traction()),
                nativeMode ? "" : Double.toString(p.demand().brake()),
                Arrays.stream(outputs)
                        .map(n -> n == null ? "" : n.toString())
                        .collect(Collectors.joining(",")));
    }

    @Test
    void handoverIsAtomicAndRemovingMasterCoastsUntilExplicitNativeSelection() {
        var control = new TrainDrivingControl();
        var forward = new CabCommand(FORWARD, 4, 4, 4);
        var reverse = new CabCommand(REVERSE, 4, 4, 4);
        control.submit(CAB_A, forward);
        control.submit(CAB_B, reverse);
        assertTrue(control.command(0).isEmpty());
        control.select(CAB_A);
        assertEquals(forward, control.command(1).orElseThrow());
        control.select(CAB_B);
        assertEquals(forward, control.command(1).orElseThrow());
        assertEquals(reverse, control.command(2).orElseThrow());
        control.remove(CAB_B);
        assertEquals(0, control.command(3).orElseThrow().traction());
        control.circuit()
                .setTractionMode(
                        cn.kycraft.lattice.create.content.train.circuit.TrainCircuitSystem.TractionMode
                                .NATIVE);
        assertTrue(control.command(4).isEmpty());
        assertThrows(IllegalArgumentException.class, () -> control.select(CAB_B));
    }

    @Test
    void incompleteOrAmbiguousConsistFallsBackUntilEquipmentIsReported() {
        var dynamics = new TrainDynamicsSystem(null);
        reportEquipment(dynamics, CARS);
        var command = new CabCommand(FORWARD, 4, 4, 4);
        assertTrue(
                dynamics.step(0, List.of(CARS.getFirst(), CARS.getFirst()), command, 0).isEmpty());
        assertTrue(dynamics.step(1, Arrays.asList(CARS.getFirst(), null), command, 0).isEmpty());
        dynamics.onConsistObserved(false, null);
        assertTrue(dynamics.step(2, CARS, command, 0).isEmpty());
        reportEquipment(dynamics, CARS);
        assertTrue(dynamics.step(3, CARS.reversed(), command, 0).isPresent());
        var remaining = List.of(CARS.getLast());
        dynamics.onConsistObserved(true, TrainAssemblyChanged.of(CAB_A, CARS, remaining));
        assertEquals(0, dynamics.step(4, remaining, command, 0).orElseThrow(), EPS);
        assertTrue(dynamics.step(5, CARS, command, 0).isEmpty());
    }

    @Test
    void optionalHostClassesLoadWithTheirDriveHooks() {
        // Loading the transformed classes also verifies required injection points against these
        // jars.
        assertHook(
                com.crystaelix.simurail.content.bogey.PhysicsBogeyBlockEntity.class,
                "lattice$direction");
        assertHook(
                com.lycoris.loconautics.trainphysics.drive.SableTrainDriver.class,
                "lattice$dispatch");
        assertHook(
                com.lycoris.loconautics.trainphysics.drive.TrainPropulsion.class,
                "lattice$traction");
        assertHook(
                com.lycoris.loconautics.compat.computercraft.CcControl.class, "lattice$gateDrive");
    }

    private static void assertHook(Class<?> host, String hook) {
        assertTrue(
                Arrays.stream(host.getDeclaredMethods())
                        .anyMatch(method -> method.getName().contains(hook)),
                () -> host.getName() + " is missing " + hook);
    }

    @Test
    void nativeModesRetainStrongerMonitorBrakesAndKeepNativeDirection() {
        var cart = new SableTrain(CARS.getFirst(), null, null, false);
        cart.setSpeed(.2);
        cart.setTargetSpeed(-.8);
        cart.setBrakeScale(.1);
        LoconauticsDriveAdapter.applyNativeConstraints(cart, new CabCommand(FORWARD, 1d, 0d, 0d));
        assertEquals(-.8, cart.targetSpeed());
        cart.setBrakeHold(true);
        LoconauticsDriveAdapter.apply(cart, new CabCommand(FORWARD, 0d, 0d, .8), false);
        assertEquals(0, cart.targetSpeed());
        assertEquals(.8, cart.brakeScale());
        assertTrue(cart.isBraked());
        var group = new PhysicsBogeyGroup(List.of(), new BooleanArrayList(), null);
        var circuit = SimurailDriveAdapter.circuit(group);
        circuit.setTractionMode(
                cn.kycraft.lattice.create.content.train.circuit.TrainCircuitSystem.TractionMode.NATIVE);
        circuit.registerMonitor(CAB_A, "monitor")
                .drive(
                        new cn.kycraft.lattice.create.content.train.circuit.TrainCircuitSystem
                                .MonitorOutput(true, .7, false));
        var command = SimurailDriveAdapter.command(group, 1).orElseThrow();
        assertTrue(SimurailDriveAdapter.nativeMode(group));
        assertEquals(0, command.traction());
        assertEquals(.7, command.brake());
    }

    @Test
    void nativeLimitsAndGroupIsolation() {
        var power = new CabCommand(FORWARD, 2, 4, 4);
        var brake = new CabCommand(NEUTRAL, -1, 4, 4);
        var cart = new SableTrain(CARS.getFirst(), null, null, false);
        cart.setTargetSpeed(.8);
        LoconauticsDriveAdapter.apply(cart, power, false);
        assertEquals(0, cart.targetSpeed(), EPS);
        cart.setPowered(true);
        cart.setTargetSpeed(.8);
        LoconauticsDriveAdapter.apply(cart, power, true);
        assertEquals(-.8, cart.targetSpeed(), EPS);
        cart.setBrakeHold(true);
        cart.setTargetSpeed(0);
        cart.setBrakeScale(1);
        LoconauticsDriveAdapter.apply(cart, power, false);
        assertEquals(0, cart.targetSpeed(), EPS);
        assertEquals(1, cart.brakeScale(), EPS);
        assertEquals(1, LoconauticsDriveAdapter.brakingLimit(4, brake), EPS);
        assertEquals(0, SimurailDriveAdapter.stressSign(power, 0, -1, false), EPS);
        assertEquals(-1, SimurailDriveAdapter.stressSign(power, 64, -1, false), EPS);
        var g1 = new PhysicsBogeyGroup(List.of(), new BooleanArrayList(), null);
        var g2 = new PhysicsBogeyGroup(List.of(), new BooleanArrayList(), null);
        var control = SimurailDriveAdapter.controls(g1);
        control.submit(CAB_A, power);
        control.select(CAB_A);
        assertTrue(SimurailDriveAdapter.command(g2, 0).isEmpty());
    }
}
