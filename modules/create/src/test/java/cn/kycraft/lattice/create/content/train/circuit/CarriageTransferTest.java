package cn.kycraft.lattice.create.content.train.circuit;

import static org.junit.jupiter.api.Assertions.*;

import com.simibubi.create.AllBlocks;
import com.simibubi.create.content.trains.entity.*;

import cn.kycraft.lattice.create.compat.createconsist.*;
import cn.kycraft.lattice.create.content.train.device.*;
import cn.kycraft.lattice.create.content.train.security.*;

import net.minecraft.core.BlockPos;

import org.junit.jupiter.api.Test;

import java.util.*;

class CarriageTransferTest {
    private static Carriage carriage() {
        return new Carriage(new CarriageBogey(AllBlocks.SMALL_BOGEY.get(), false, null), null, 0);
    }

    private static Train train(Carriage carriage) {
        return new Train(
                UUID.randomUUID(),
                null,
                null,
                new ArrayList<>(List.of(carriage)),
                new ArrayList<>(),
                true,
                0);
    }

    private static TrainDeviceLocation location(Train train, int index, BlockPos pos) {
        return new TrainDeviceLocation(
                train.id,
                index,
                ((CarriageIdentity) train.carriages.get(index)).lattice$carriageId(),
                pos);
    }

    @Test
    void carriageTransferKeepsIdentitySelectionAndConstraintAndInvalidatesOldConnections() {
        Carriage moving = carriage(), other = carriage();
        Train a = train(moving), b = train(other);
        var old = TrainDeviceManager.getManager(a);
        var next = TrainDeviceManager.getManager(b);
        UUID cab = UUID.randomUUID(), monitor = UUID.randomUUID(), source = UUID.randomUUID();
        var before = location(a, 0, new BlockPos(2, 3, 4));
        old.circuit().registerCab(before, cab, "cab");
        old.circuit().selectCab(before, cab);
        var constraint = old.circuit().registerMonitor(before, monitor, "host");
        constraint.drive(new TrainCircuitSystem.MonitorOutput(true, .6, true));
        old.circuit().resolve();
        var provider =
                old.security()
                        .register(
                                before,
                                source,
                                new TrainSecuritySystem.Capability(
                                        "sensor", TrainSignalProvider.Input::unavailable));
        old.security().selectProvider(before, source);
        UUID stable = ((CarriageIdentity) moving).lattice$carriageId();
        a.carriages.clear();
        b.carriages.add(moving);
        moving.setTrain(b);
        old.remapConsistIfNeeded();
        next.remapConsistIfNeeded();
        var after = location(b, 1, new BlockPos(2, 3, 4));
        assertEquals(before, after);
        assertEquals(stable, after.carriageId());
        assertFalse(provider.active());
        var newProvider =
                next.security()
                        .register(
                                after,
                                source,
                                new TrainSecuritySystem.Capability(
                                        "sensor", TrainSignalProvider.Input::unavailable));
        assertTrue(next.security().providers(after).getFirst().selected());
        next.circuit().registerMonitor(after, monitor, "host");
        constraint.drive(TrainCircuitSystem.MonitorOutput.clear());
        constraint.close();
        next.circuit().resolve();
        assertTrue(next.circuit().resolution(after).emergency());
        assertTrue(next.circuit().resolution(after).activeMonitors().contains(monitor));
        assertTrue(old.circuit().outputs().isEmpty());
        // Current location changes again after physical reversal; stable device UUID is reused.
        var reversed = new TrainDeviceLocation(b.id, 1, stable, new BlockPos(-2, 3, -4));
        next.security()
                .register(
                        reversed,
                        source,
                        new TrainSecuritySystem.Capability(
                                "sensor", TrainSignalProvider.Input::unavailable));
        assertFalse(newProvider.active(), "Old local position must lose its endpoint");
        assertTrue(next.security().providers(reversed).getFirst().selected());
        var saved = ((CarriageDeviceState) moving).lattice$deviceState().write();
        var restoredCarriage = carriage();
        ((CarriageIdentity) restoredCarriage).lattice$setCarriageId(stable);
        ((CarriageDeviceState) restoredCarriage).lattice$deviceState().read(saved);
        Train restoredTrain = train(restoredCarriage);
        var restored = TrainDeviceManager.getManager(restoredTrain);
        var restoredLocation = location(restoredTrain, 0, reversed.position());
        restored.circuit().registerMonitor(restoredLocation, monitor, "host");
        restored.circuit().resolve();
        assertTrue(restored.circuit().resolution(restoredLocation).emergency());
        restored.security()
                .register(
                        restoredLocation,
                        source,
                        new TrainSecuritySystem.Capability(
                                "sensor", TrainSignalProvider.Input::unavailable));
        assertTrue(restored.security().providers(restoredLocation).getFirst().selected());
    }

    @Test
    void controlsSharePhysicalPortAndRemovalRetainsQueuedFault() {
        var train = train(carriage());
        var manager = TrainDeviceManager.getManager(train);
        var location = location(train, 0, BlockPos.ZERO);
        UUID cabId = UUID.randomUUID(), hostId = UUID.randomUUID();
        var display =
                manager.security()
                        .register(
                                location,
                                cabId,
                                TrainSecuritySystem.Capability.endpoint("LKJ display"));
        List<TrainCircuitSystem.Resolution> feedback = new ArrayList<>();
        display.subscribe(TrainControlEvents.RESOLUTION, m -> feedback.add(m.payload()));
        var cab = manager.circuit().registerCab(location, cabId, "driver");
        assertSame(
                display,
                manager.security()
                        .register(
                                location,
                                cabId,
                                TrainSecuritySystem.Capability.endpoint(
                                        "different endpoint label")));
        manager.circuit().selectCab(location, cabId);
        cab.submit(
                new TrainCircuitSystem.CabInput(
                        cn.kycraft.lattice.create.content.train.drive.CabCommand.Reverser.FORWARD,
                        .5,
                        0,
                        0,
                        false));
        manager.circuit().resolve();
        manager.security().dispatch(location, 1);
        assertTrue(display.active());
        assertEquals(.5, feedback.getLast().command().traction());
        var host = manager.circuit().registerMonitor(location, hostId, "host");
        host.drive(new TrainCircuitSystem.MonitorOutput(true, 1, true));
        host.close();
        manager.circuit().resolve();
        assertTrue(manager.circuit().resolution(location).emergency());
        assertTrue(manager.circuit().resolution(location).activeMonitors().contains(hostId));
    }

    @Test
    void nativeResetRequiresSelectedValidStationaryBodySpeed() {
        var train =
                cn.kycraft.lattice.create.compat.drive.NativeTdsCarrier.create(
                        UUID.randomUUID(), UUID.randomUUID());
        var manager = TrainDeviceManager.getManager(train);
        var location = location(train, 0, BlockPos.ZERO);
        var source =
                manager.security()
                        .register(
                                location,
                                UUID.randomUUID(),
                                new TrainSecuritySystem.Capability(
                                        "native", TrainSignalProvider.Input::unavailable));
        manager.security().selectProvider(location, source.deviceId());
        var monitor = manager.circuit().registerMonitor(location, UUID.randomUUID(), "protection");
        monitor.drive(new TrainCircuitSystem.MonitorOutput(true, 1, true));
        manager.circuit().resolve();
        monitor.drive(TrainCircuitSystem.MonitorOutput.clear());
        manager.circuit().observeSpeed(0); // Native mirror zero is not a measurement.
        source.emit(TrainInputEvents.SPEED, new TrainInputEvents.Speed(4), 1);
        manager.security().sample(1);
        manager.circuit().resolve();
        manager.circuit().resetEmergency(location);
        manager.circuit().resolve();
        assertTrue(manager.circuit().resolution(location).emergency());
        manager.security().sample(2); // Missing measurement also cannot release the latch.
        manager.circuit().resetEmergency(location);
        manager.circuit().resolve();
        assertTrue(manager.circuit().resolution(location).emergency());
        source.emit(TrainInputEvents.SPEED, new TrainInputEvents.Speed(0), 3);
        manager.security().sample(3);
        manager.circuit().resetEmergency(location);
        manager.circuit().resolve();
        assertFalse(manager.circuit().resolution(location).emergency());
    }

    @Test
    void restoredSecurityBindsActualCarriageBeforeFirstSampleWithoutDeviceRegistration() {
        var carriage = carriage();
        var train = train(carriage);
        var manager = TrainDeviceManager.getManager(train);
        var location = location(train, 0, BlockPos.ZERO);
        var security = manager.security();
        UUID source = UUID.randomUUID();
        var old =
                security.register(
                        location,
                        source,
                        new TrainSecuritySystem.Capability(
                                "source", TrainSignalProvider.Input::unavailable));
        security.selectProvider(location, source);
        var saved = new net.minecraft.nbt.CompoundTag();
        security.write(saved);
        var stale = new net.minecraft.nbt.CompoundTag();
        stale.putUUID("CarriageId", UUID.randomUUID());
        stale.putUUID("Selected", UUID.randomUUID());
        saved.getCompound("Data")
                .getList("Carriages", net.minecraft.nbt.Tag.TAG_COMPOUND)
                .add(stale);
        security.read(saved);
        assertFalse(old.active(), "Reload must retire the previous physical endpoints");
        assertDoesNotThrow(() -> security.sample(100));
        List<TrainInputEvents.SourceValidity> states = new ArrayList<>();
        var observer =
                security.register(
                        location,
                        UUID.randomUUID(),
                        TrainSecuritySystem.Capability.endpoint("observer"));
        observer.subscribe(TrainInputEvents.VALIDITY, event -> states.add(event.payload()));
        security.dispatch(location, 100);
        assertEquals(source, states.getLast().selectedSource());
        assertFalse(states.getLast().valid());
        var written = new net.minecraft.nbt.CompoundTag();
        security.write(written);
        assertEquals(
                1,
                written.getCompound("Data")
                        .getList("Carriages", net.minecraft.nbt.Tag.TAG_COMPOUND)
                        .size(),
                "An unrelated serialized carriage must not remain scheduled in this train");
        var restoredCarriage = carriage();
        ((CarriageIdentity) restoredCarriage).lattice$setCarriageId(location.carriageId());
        var restoredManager = TrainDeviceManager.getManager(train(restoredCarriage));
        restoredManager.security().read(written);
        assertDoesNotThrow(() -> restoredManager.security().sample(101));
        var current = location(restoredManager.getTrain(), 0, BlockPos.ZERO);
        restoredManager
                .security()
                .register(
                        current,
                        source,
                        new TrainSecuritySystem.Capability(
                                "source", TrainSignalProvider.Input::unavailable));
        assertTrue(restoredManager.security().providers(current).getFirst().selected());
    }

    @Test
    void restoredCircuitExecutesOnlyConstraintsOwnedByTheCurrentPhysicalCarriage() {
        var train = train(carriage());
        var manager = TrainDeviceManager.getManager(train);
        var here = location(train, 0, BlockPos.ZERO);
        UUID hostId = UUID.randomUUID();
        var old = manager.circuit().registerMonitor(here, hostId, "local");
        old.drive(new TrainCircuitSystem.MonitorOutput(true, .4, false));
        manager.circuit().resolve();
        var saved = new net.minecraft.nbt.CompoundTag();
        manager.circuit().write(saved);
        var foreign = new TrainCircuitSystem(null);
        var elsewhere =
                new TrainDeviceLocation(UUID.randomUUID(), 0, UUID.randomUUID(), BlockPos.ZERO);
        foreign.registerMonitor(elsewhere, UUID.randomUUID(), "foreign emergency")
                .drive(new TrainCircuitSystem.MonitorOutput(true, 1, true));
        var foreignSaved = new net.minecraft.nbt.CompoundTag();
        foreign.write(foreignSaved);
        saved.getCompound("Data")
                .getList("Carriages", net.minecraft.nbt.Tag.TAG_COMPOUND)
                .add(
                        foreignSaved
                                .getCompound("Data")
                                .getList("Carriages", net.minecraft.nbt.Tag.TAG_COMPOUND)
                                .get(0)
                                .copy());
        manager.circuit().read(saved);
        old.drive(TrainCircuitSystem.MonitorOutput.clear());
        old.close();
        manager.circuit().resolve();
        assertEquals(1, manager.circuit().outputs().size());
        assertEquals(here.carriageId(), manager.circuit().outputs().getFirst().carriageId());
        assertEquals(.4, manager.circuit().resolution(here).command().brakeD());
        assertFalse(manager.circuit().resolution(here).emergency());
        assertEquals(List.of(hostId), manager.circuit().resolution(here).activeMonitors());
    }

    @Test
    void sameTrainCarriageReorderUpdatesCircuitLocationAndReceiverRouting() {
        Carriage first = carriage(), second = carriage();
        Train train =
                new Train(
                        UUID.randomUUID(),
                        null,
                        null,
                        new ArrayList<>(List.of(first, second)),
                        List.of(4),
                        true,
                        0);
        var manager = TrainDeviceManager.getManager(train);
        var loc0 = location(train, 0, new BlockPos(1, 2, 3));
        var loc1 = location(train, 1, new BlockPos(4, 5, 6));
        UUID cabId = UUID.randomUUID(), monitorId = UUID.randomUUID();

        var cab = manager.circuit().registerCab(loc0, cabId, "cab");
        cab.placement(net.minecraft.core.Direction.NORTH);
        manager.circuit().selectCab(loc0, cabId);
        cab.submit(
                new TrainCircuitSystem.CabInput(
                        cn.kycraft.lattice.create.content.train.drive.CabCommand.Reverser.FORWARD,
                        0.5,
                        0,
                        0,
                        false));
        var monitor = manager.circuit().registerMonitor(loc1, monitorId, "monitor");
        monitor.drive(new TrainCircuitSystem.MonitorOutput(false, 0.25, false));
        assertDoesNotThrow(() -> manager.prepareControl(null, 1));

        // Swap carriage order in-place on the SAME train.
        Collections.swap(train.carriages, 0, 1);
        manager.remapConsistIfNeeded();

        assertDoesNotThrow(() -> cab.submit(
                new TrainCircuitSystem.CabInput(
                        cn.kycraft.lattice.create.content.train.drive.CabCommand.Reverser.FORWARD,
                        0.7,
                        0,
                        0,
                        false)));
        assertDoesNotThrow(() -> monitor.drive(new TrainCircuitSystem.MonitorOutput(false, 0.3, false)));
        assertDoesNotThrow(() -> manager.prepareControl(null, 2));

        var reorderedCabLoc = location(train, 1, new BlockPos(1, 2, 3));
        assertEquals(1, cab.location().carriageIndex());
        assertEquals(0, monitor.location().carriageIndex());
        assertEquals(
                1,
                manager.circuit()
                        .selectedCab(reorderedCabLoc)
                        .orElseThrow()
                        .location()
                        .carriageIndex());
        assertEquals(0.3, manager.circuit().resolution().command().brakeD(), 1e-12);
    }

    @Test
    void transferredCarriageRetiresLiveCabInputInBothRemapOrdersUntilFreshCommand() {
        for (boolean oldRemapsFirst : new boolean[] {true, false}) {
            Carriage moving = carriage(), other = carriage();
            Train a = train(moving), b = train(other);
            var old = TrainDeviceManager.getManager(a);
            var next = TrainDeviceManager.getManager(b);
            UUID cabId = UUID.randomUUID();
            var before = location(a, 0, new BlockPos(2, 3, 4));
            var oldCab = old.circuit().registerCab(before, cabId, "cab");
            old.circuit().selectCab(before, cabId);
            oldCab.submit(
                    new TrainCircuitSystem.CabInput(
                            cn.kycraft.lattice.create.content.train.drive.CabCommand.Reverser
                                    .FORWARD,
                            0.75,
                            0,
                            0,
                            false));
            old.prepareControl(null, 10);
            assertEquals(0.75, old.circuit().resolution().command().traction(), 1e-12);

            a.carriages.clear();
            b.carriages.add(moving);
            moving.setTrain(b);
            if (oldRemapsFirst) {
                old.remapConsistIfNeeded();
                next.remapConsistIfNeeded();
            } else {
                next.remapConsistIfNeeded();
                old.remapConsistIfNeeded();
            }

            oldCab.submit(TrainCircuitSystem.CabInput.idle());
            oldCab.close();

            // Without a live cab registered on B, B must stay stationary from rest.
            double stepped =
                    cn.kycraft.lattice.create.content.train.drive.CreateDriveAdapter.step(
                                    next, 20, 0.0)
                            .orElse(0.0);
            assertEquals(0.0, stepped, 1e-12, "oldRemapsFirst=" + oldRemapsFirst);

            // Selection survives: registering a fresh cab handle on B restores selected status,
            // still outputs 0 traction until a fresh command is submitted, then powers B.
            var after = location(b, 1, new BlockPos(2, 3, 4));
            var freshCab = next.circuit().registerCab(after, cabId, "cab");
            assertTrue(
                    next.circuit().devices(after).stream()
                            .anyMatch(d -> d.id().equals(cabId) && d.selected() && d.connected()));
            assertEquals(
                    0.0,
                    cn.kycraft.lattice.create.content.train.drive.CreateDriveAdapter.step(
                                    next, 21, 0.0)
                            .orElse(0.0),
                    1e-12);
            freshCab.submit(
                    new TrainCircuitSystem.CabInput(
                            cn.kycraft.lattice.create.content.train.drive.CabCommand.Reverser
                                    .FORWARD,
                            0.75,
                            0,
                            0,
                            false));
            assertTrue(
                    cn.kycraft.lattice.create.content.train.drive.CreateDriveAdapter.step(
                                            next, 22, 0.0)
                                    .orElseThrow()
                            > 0.0);
        }
    }

    @Test
    void staleMonitorHandlesAreIgnoredCarriagesStayIsolatedAndSharedEndpointSurvivesClose() {
        Carriage carA = carriage(), carB = carriage();
        Train train =
                new Train(
                        UUID.randomUUID(),
                        null,
                        null,
                        new ArrayList<>(List.of(carA, carB)),
                        List.of(4),
                        true,
                        0);
        var manager = TrainDeviceManager.getManager(train);
        var locA = location(train, 0, BlockPos.ZERO);
        var locB = location(train, 1, BlockPos.ZERO);
        UUID sharedMonitorId = UUID.randomUUID();
        UUID sharedCabId = UUID.randomUUID();

        // External endpoint sharing the same UUID as the monitor on carriage A.
        var endpoint =
                manager.security()
                        .register(
                                locA,
                                sharedMonitorId,
                                TrainSecuritySystem.Capability.endpoint("observer"));
        List<TrainCircuitSystem.Resolution> observed = new ArrayList<>();
        endpoint.subscribe(TrainControlEvents.RESOLUTION, m -> observed.add(m.payload()));

        // 1. Stale monitor handle cannot clear replacement's brake.
        var first = manager.circuit().registerMonitor(locA, sharedMonitorId, "monitor");
        var second = manager.circuit().registerMonitor(locA, sharedMonitorId, "monitor");
        second.drive(new TrainCircuitSystem.MonitorOutput(false, 0.6, false));
        manager.circuit().resolve();
        assertEquals(0.6, manager.circuit().resolution(locA).command().brakeD(), 1e-12);

        first.drive(TrainCircuitSystem.MonitorOutput.clear());
        manager.circuit().resolve();
        assertEquals(0.6, manager.circuit().resolution(locA).command().brakeD(), 1e-12);

        // 2. Late close on first handle must neither disconnect second nor close shared endpoint.
        first.close();
        assertTrue(endpoint.active());
        second.drive(new TrainCircuitSystem.MonitorOutput(true, 1.0, true));
        manager.circuit().resolve();
        manager.security().dispatch(locA, 1);
        assertTrue(manager.circuit().resolution(locA).emergency());
        assertTrue(endpoint.active());
        assertTrue(observed.getLast().emergency());

        // 3. Cross-carriage isolation with the SAME device UUIDs on carriage B.
        var cabA = manager.circuit().registerCab(locA, sharedCabId, "cab-A");
        cabA.placement(net.minecraft.core.Direction.NORTH);
        manager.circuit().selectCab(locA, sharedCabId);
        var cabB = manager.circuit().registerCab(locB, sharedCabId, "cab-B");
        cabB.placement(net.minecraft.core.Direction.SOUTH);
        cabB.close();
        assertEquals(
                net.minecraft.core.Direction.NORTH,
                manager.circuit().selectedCab(locA).orElseThrow().facing());

        var monitorOnB = manager.circuit().registerMonitor(locB, sharedMonitorId, "monitor-B");
        monitorOnB.drive(TrainCircuitSystem.MonitorOutput.clear());
        monitorOnB.close();
        assertTrue(
                manager.circuit().devices(locA).stream()
                        .anyMatch(d -> d.id().equals(sharedMonitorId) && d.connected()),
                "Closing same-UUID monitor on carriage B must not disconnect carriage A's monitor");

        // 4. Even when the active monitor on carriage A closes, the shared external endpoint stays
        // active and continues receiving resolutions.
        second.close();
        assertTrue(endpoint.active(), "Shared external endpoint must survive monitor close");
        manager.circuit().resolve();
        manager.security().dispatch(locA, 2);
        assertTrue(endpoint.active());
        assertTrue(observed.size() >= 2);
    }
}
