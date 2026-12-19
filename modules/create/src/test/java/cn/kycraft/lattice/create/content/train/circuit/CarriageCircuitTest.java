package cn.kycraft.lattice.create.content.train.circuit;

import static org.junit.jupiter.api.Assertions.*;

import com.crystaelix.simurail.content.bogey.PhysicsBogeyGroup;
import com.simibubi.create.AllBlocks;
import com.simibubi.create.content.trains.entity.Carriage;
import com.simibubi.create.content.trains.entity.CarriageBogey;
import com.simibubi.create.content.trains.entity.Train;

import it.unimi.dsi.fastutil.booleans.BooleanArrayList;

import cn.kycraft.lattice.create.compat.createconsist.CarriageIdentity;
import cn.kycraft.lattice.create.compat.drive.SimurailDriveAdapter;
import cn.kycraft.lattice.create.content.train.device.TrainDeviceLocation;
import cn.kycraft.lattice.create.content.train.device.TrainDeviceManager;
import cn.kycraft.lattice.create.content.train.drive.CabCommand;
import cn.kycraft.lattice.create.content.train.drive.CreateDriveAdapter;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;

import org.junit.jupiter.api.Test;

import java.util.*;

class CarriageCircuitTest {
    @Test
    void independentMasterBypassModeAndConstraintsSurvivePersistence() {
        var system = new TrainCircuitSystem(null);
        UUID train = UUID.randomUUID();
        var a = new TrainDeviceLocation(train, 0, UUID.randomUUID(), BlockPos.ZERO);
        var b = new TrainDeviceLocation(train, 1, UUID.randomUUID(), BlockPos.ZERO);
        UUID ac = UUID.randomUUID(), bc = UUID.randomUUID(), am = UUID.randomUUID();
        system.registerCab(a, ac, "A")
                .submit(
                        new TrainCircuitSystem.CabInput(
                                CabCommand.Reverser.FORWARD, 1, 0, 0, false));
        system.selectCab(a, ac);
        system.registerCab(b, bc, "B")
                .submit(
                        new TrainCircuitSystem.CabInput(
                                CabCommand.Reverser.REVERSE, .5, 0, 0, false));
        system.selectCab(b, bc);
        system.registerMonitor(a, am, "protection")
                .drive(new TrainCircuitSystem.MonitorOutput(true, .4, false));
        system.setTractionMode(b, TrainCircuitSystem.TractionMode.NATIVE);
        system.resolve();
        assertEquals(0, system.resolution(a).command().traction());
        assertEquals(.5, system.resolution(b).command().traction());
        assertTrue(system.sharedExecutionConflict());
        assertTrue(system.resolution().controlled());
        assertEquals(0, system.resolution().command().traction());
        assertTrue(system.resolution().tractionBlocked());
        assertEquals(.4, system.resolution().command().brakeD());
        CompoundTag tag = new CompoundTag();
        system.write(tag);
        var loaded = new TrainCircuitSystem(null);
        loaded.read(tag);
        loaded.registerCab(a, ac, "A");
        loaded.registerCab(b, bc, "B");
        loaded.registerMonitor(a, am, "protection");
        loaded.resolve();
        assertEquals(.4, loaded.resolution(a).command().brakeD());
        assertEquals(TrainCircuitSystem.TractionMode.NATIVE, loaded.tractionMode(b));
        assertTrue(loaded.devices(a).stream().anyMatch(d -> d.id().equals(ac) && d.selected()));
        loaded.setBypassed(a, am, true);
        loaded.resolve();
        assertEquals(0, loaded.resolution(a).command().brakeD());
        assertEquals(TrainCircuitSystem.TractionMode.NATIVE, loaded.tractionMode(b));
    }

    private static Carriage carriage() {
        return new Carriage(new CarriageBogey(AllBlocks.SMALL_BOGEY.get(), false, null), null, 0);
    }

    private static TrainDeviceLocation location(Train train, int index) {
        return new TrainDeviceLocation(
                train.id,
                index,
                ((CarriageIdentity) train.carriages.get(index)).lattice$carriageId(),
                BlockPos.ZERO);
    }

    @Test
    void cabOnAPlusEmergencyMonitorOnBReachesCreateAndSimurailHostsAndSeparatesBrakeChannels() {
        var carA = carriage();
        var carB = carriage();
        var train =
                new Train(
                        UUID.randomUUID(),
                        null,
                        null,
                        new ArrayList<>(List.of(carA, carB)),
                        List.of(4),
                        true,
                        0);
        var manager = TrainDeviceManager.getManager(train);
        var locA = location(train, 0);
        var locB = location(train, 1);

        UUID cabId = UUID.randomUUID();
        UUID monitorId = UUID.randomUUID();
        var cab = manager.circuit().registerCab(locA, cabId, "cab-A");
        manager.circuit().selectCab(locA, cabId);
        cab.submit(
                new TrainCircuitSystem.CabInput(CabCommand.Reverser.FORWARD, 0.8, 0, 0, false));
        var monitorB = manager.circuit().registerMonitor(locB, monitorId, "emergency-B");
        monitorB.drive(new TrainCircuitSystem.MonitorOutput(true, 1.0, true));

        // 1. Lattice / CreateDriveAdapter.step actually decelerates the consist from 0.5 bpt.
        double nextSpeed = CreateDriveAdapter.step(manager, 10, 0.5).orElseThrow();
        assertFalse(manager.circuit().sharedExecutionConflict());
        assertTrue(manager.circuit().resolution().controlled());
        assertTrue(manager.circuit().resolution().emergency());
        assertTrue(manager.circuit().resolution().tractionBlocked());
        assertEquals(0.0, manager.circuit().resolution().command().traction());
        assertEquals(1.0, manager.circuit().resolution().command().brake());
        assertTrue(nextSpeed < 0.5, "Emergency brake on B must decelerate the consist");

        // 2. Native Create host constraint path also receives traction block + full braking.
        assertEquals(
                0.4,
                CreateDriveAdapter.constrainNative(
                        0.7, 0.5, 0.1, manager.circuit().resolution()),
                1e-12);

        // 3. Coupled Simurail bogey group across A and B also receives emergency brake.
        var group = new PhysicsBogeyGroup(List.of(), new BooleanArrayList(), null);
        SimurailDriveAdapter.bind(group, manager, locA);
        SimurailDriveAdapter.bind(group, manager, locB);
        try {
            CabCommand simCmd = SimurailDriveAdapter.command(group, 10).orElseThrow();
            assertEquals(0.0, simCmd.traction());
            assertEquals(1.0, simCmd.brake());
        } finally {
            SimurailDriveAdapter.unbind(locA.carriageId());
            SimurailDriveAdapter.unbind(locB.carriageId());
        }

        // 4. Reset emergency at standstill, then verify brakeI stays local to A while brakeD
        // propagates to B.
        monitorB.drive(TrainCircuitSystem.MonitorOutput.clear());
        cab.submit(TrainCircuitSystem.CabInput.idle());
        train.speed = 0.0;
        manager.prepareControl(null, 11);
        manager.circuit().resetEmergency(locB);

        cab.submit(
                new TrainCircuitSystem.CabInput(CabCommand.Reverser.FORWARD, 0.0, 0.5, 0.0, false));
        manager.prepareControl(null, 12);
        assertEquals(0.5, manager.circuit().effectiveResolution(locA).command().brake());
        assertEquals(0.0, manager.circuit().effectiveResolution(locB).command().brake());
        assertEquals(0.5, manager.circuit().carriageBrake(locA.carriageId()));
        assertEquals(0.0, manager.circuit().carriageBrake(locB.carriageId()));

        cab.submit(
                new TrainCircuitSystem.CabInput(CabCommand.Reverser.FORWARD, 0.0, 0.0, 0.6, false));
        manager.prepareControl(null, 13);
        assertEquals(0.6, manager.circuit().effectiveResolution(locA).command().brake());
        assertEquals(0.6, manager.circuit().effectiveResolution(locB).command().brake());
        assertEquals(0.6, manager.circuit().carriageBrake(locA.carriageId()));
        assertEquals(0.6, manager.circuit().carriageBrake(locB.carriageId()));
    }
}
