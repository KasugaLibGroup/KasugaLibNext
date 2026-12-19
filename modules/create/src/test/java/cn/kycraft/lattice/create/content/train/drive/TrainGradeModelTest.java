package cn.kycraft.lattice.create.content.train.drive;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class TrainGradeModelTest {
    @Test void latticeFactoryAndPersistedModesUseTheCurrentName() {
        assertEquals(TrainGradeModel.Backend.LATTICE, TrainGradeModel.lattice().backend());
        assertEquals("LATTICE", TrainGradeModel.lattice().backend().name());
        assertEquals("LATTICE", cn.kycraft.lattice.create.content.train.circuit.TrainCircuitSystem
                .TractionMode.LATTICE.name());
    }

    @Test void explicitBackendPoliciesUseSuppliedGravityWithoutAddingNativeGravity() {
        var simu = TrainGradeModel.vertical(TrainGradeModel.Backend.SIMURAIL, 0, -4, 0);
        var loco = TrainGradeModel.vertical(TrainGradeModel.Backend.LOCONAUTICS, 0, -4, 0);
        assertEquals(4 / Math.sqrt(2), simu.contribution(1000), 1e-12);
        assertEquals(-4 / Math.sqrt(2), simu.contribution(-1000), 1e-12);
        assertEquals(0, loco.contribution(1000));
        assertEquals(-4 / Math.sqrt(2), loco.contribution(-1000), 1e-12);
        assertEquals(0, TrainGradeModel.create().contribution(1000));
        assertEquals(TrainDynamicsSystem.gradeDecelerationMps2(1000), TrainGradeModel.lattice().contribution(1000));
        assertFalse(TrainGradeModel.vertical(TrainGradeModel.Backend.SIMURAIL, .001, -4, 0).supported());
        assertFalse(TrainGradeModel.vertical(TrainGradeModel.Backend.SIMURAIL, 0, 4, 0).supported());
        assertThrows(IllegalArgumentException.class, () -> new TrainGradeModel(TrainGradeModel.Backend.LATTICE, 4));
    }

}
