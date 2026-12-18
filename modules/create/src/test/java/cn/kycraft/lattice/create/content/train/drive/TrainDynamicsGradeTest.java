package cn.kycraft.lattice.create.content.train.drive;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static cn.kycraft.lattice.create.content.train.drive.CabCommand.Reverser.*;
import static org.junit.jupiter.api.Assertions.*;

class TrainDynamicsGradeTest {
    private static final double EPS = 1e-12;
    private static final UUID FIRST = new UUID(17, 1), SECOND = new UUID(17, 2);
    private static final CabCommand COAST = new CabCommand(NEUTRAL, 0, 4, 4);

    private static TrainDynamicsSystem.CarEquipment car(double mass, double grade) {
        return new TrainDynamicsSystem.CarEquipment(mass, List.of(), 0, 0, grade);
    }

    private static double step(TrainDynamicsSystem.CarEquipment equipment, CabCommand command, double speed) {
        var dynamics = new TrainDynamicsSystem(null);
        dynamics.report(FIRST, equipment);
        return dynamics.step(0, List.of(FIRST), command, speed).orElseThrow();
    }

    @Test
    void flatUphillAndDownhillHaveFixedGravityAndTheDeclaredPermilleUnits() {
        assertEquals(0, car(1000, 0).gradeForceN(), EPS);
        assertEquals(.25, step(car(1000, 0), COAST, .25), EPS);
        // 1000 permille means rise/run = 1, hence a 45-degree slope, not 1000 degrees.
        double diagonalGravity = 9.81 / Math.sqrt(2);
        assertEquals(-1000 * diagonalGravity, car(1000, 1000).gradeForceN(), EPS);
        assertEquals(.25 - diagonalGravity / 400, step(car(1000, 1000), COAST, .25), EPS);
        assertEquals(.25 + diagonalGravity / 400, step(car(1000, -1000), COAST, .25), EPS);
        // A 3:4 rise/run triangle has sin(theta)=3/5 and is 750 permille.
        assertEquals(-1000 * 9.81 * .6, car(1000, 750).gradeForceN(), EPS);
        // Normal 10-permille input is a ratio of .01, not a percent or an angle.
        assertEquals(-1000 * 9.81 * .01 / Math.sqrt(1.0001), car(1000, 10).gradeForceN(), EPS);
    }

    @Test
    void reversingMotionDoesNotReverseGravityAndARestingCarCanRollDownhill() {
        double delta = (9.81 / Math.sqrt(2)) / 400;
        var uphill = car(1000, 1000);
        assertEquals(-.25 - delta, step(uphill, new CabCommand(REVERSE, 0, 4, 4), -.25), EPS);
        assertEquals(-delta, step(uphill, COAST, 0), EPS);
        assertEquals(delta, step(car(1000, -1000), COAST, 0), EPS);
        assertEquals(step(uphill, COAST, .25), step(uphill, new CabCommand(REVERSE, 0, 4, 4), .25), EPS);
    }

    @Test
    void differentCarGradesAreMassWeightedAndIndependentOfConsistEnumeration() {
        var dynamics = new TrainDynamicsSystem(null);
        dynamics.report(FIRST, car(3000, 1000));
        dynamics.report(SECOND, car(1000, -1000));
        // Three tonnes uphill versus one tonne downhill: half the single-car acceleration.
        double expected = .25 - (9.81 / Math.sqrt(2)) * .5 / 400;
        assertEquals(expected, dynamics.step(0, List.of(FIRST, SECOND), COAST, .25).orElseThrow(), EPS);
        assertEquals(expected, dynamics.step(1, List.of(SECOND, FIRST), COAST, .25).orElseThrow(), EPS);
        // Equal grades yield the same acceleration for any mass distribution.
        dynamics.report(SECOND, car(1000, 1000));
        assertEquals(step(car(1, 1000), COAST, .25),
                dynamics.step(2, List.of(FIRST, SECOND), COAST, .25).orElseThrow(), EPS);
    }

    @Test
    void gradeOtherExternalForceTractionResistanceAndBrakesEachContributeOnce() {
        var axle = new TrainDynamicsSystem.Axle(2000, 800);
        var equipment = new TrainDynamicsSystem.CarEquipment(1000, List.of(axle), 300, 100, 750);
        double gravity = -1000 * 9.81 * .6;
        assertEquals(1 + (gravity + 300 + 1000 - 100) / (1000 * 400),
                step(equipment, new CabCommand(FORWARD, 2, 4, 4), 1), EPS);
        assertEquals(1 + (gravity + 300 - 100 - 400) / (1000 * 400),
                step(equipment, new CabCommand(FORWARD, -2, 4, 4), 1), EPS);
        var noOtherForce = new TrainDynamicsSystem.CarEquipment(1000, List.of(axle), 0, 100, 750);
        assertEquals(300. / (1000 * 400), step(equipment, COAST, 1) - step(noOtherForce, COAST, 1), EPS);
    }

    @Test
    void legacyFourArgumentReportsKeepTheirExactExternalForceWithoutAdditionalGravity() {
        var legacy = new TrainDynamicsSystem.CarEquipment(2000, List.of(), -600, 20);
        var explicitFlat = new TrainDynamicsSystem.CarEquipment(2000, List.of(), -600, 20, 0);
        assertEquals(explicitFlat, legacy);
        assertEquals(0, legacy.gradeForceN(), EPS);
        assertEquals(.5 - 620. / (2000 * 400), step(legacy, COAST, .5), EPS);
    }

    @Test
    void replacementGradeIsAppliedOnTheNextStepAndCurrentTickRemainsFrozen() {
        var dynamics = new TrainDynamicsSystem(null);
        dynamics.report(FIRST, car(1000, 0));
        assertEquals(.5, dynamics.step(0, List.of(FIRST), COAST, .5).orElseThrow(), EPS);
        dynamics.report(FIRST, car(1000, 1000));
        assertEquals(.5, dynamics.step(0, List.of(FIRST), COAST, .5).orElseThrow(), EPS);
        assertEquals(.5 - 9.81 / Math.sqrt(2) / 400,
                dynamics.step(1, List.of(FIRST), COAST, .5).orElseThrow(), EPS);
    }

    @Test
    void nonfiniteGradesAreRejectedAndSteepFiniteGradesStayBoundedByGravity() {
        for (double invalid : List.of(Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY))
            assertThrows(IllegalArgumentException.class, () -> car(1000, invalid));
        assertEquals(-9810, car(1000, Double.MAX_VALUE).gradeForceN(), EPS);
        assertEquals(9810, car(1000, -Double.MAX_VALUE).gradeForceN(), EPS);
    }
}
