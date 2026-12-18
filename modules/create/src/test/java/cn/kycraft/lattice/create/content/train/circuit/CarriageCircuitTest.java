package cn.kycraft.lattice.create.content.train.circuit;

import static org.junit.jupiter.api.Assertions.*;

import cn.kycraft.lattice.create.content.train.device.TrainDeviceLocation;
import cn.kycraft.lattice.create.content.train.drive.CabCommand;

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
        assertFalse(system.resolution().controlled());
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
}
