package test.lattice.modelling.demo.film;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class FilmShotTest {
    private static final int WIDTH = 1920;
    private static final int HEIGHT = 1080;

    private static FilmShot path() {
        return new FilmShot(List.of(
                FilmShot.Key.of(0, 0, 66.5, -38, 0, -2, 56),
                FilmShot.Key.linear(4, 0, 66.5, -14, 0, -2, 56),
                FilmShot.Key.of(10, 4, 70, 6, 90, 8, 40)));
    }

    @Test
    void durationIsTheLastKeyframe() {
        assertEquals(10, path().durationSeconds(), 1e-9);
    }

    @Test
    void endpointsAreExact() {
        var start = path().sample(0, WIDTH, HEIGHT);
        assertEquals(0, start.x(), 1e-9);
        assertEquals(-38, start.z(), 1e-9);
        assertEquals(56, start.verticalFov(), 1e-6);
        var end = path().sample(10, WIDTH, HEIGHT);
        assertEquals(4, end.x(), 1e-9);
        assertEquals(90, end.yaw(), 1e-6);
        assertEquals(WIDTH, end.width());
        assertEquals(HEIGHT, end.height());
    }

    @Test
    void linearSegmentsKeepConstantSpeedAndEasedSegmentsDoNot() {
        FilmShot path = path();
        // 0..4 is linear: half the time is half the distance.
        assertEquals(-26, path.sample(2, WIDTH, HEIGHT).z(), 1e-9);
        // 4..10 is eased smoothstep: at its midpoint the value is exactly halfway,
        // but a quarter in it must lag a linear path.
        assertEquals(2, path.sample(7, WIDTH, HEIGHT).x(), 1e-9);
        // smoothstep(0.25) = 0.15625
        assertEquals(0.625, path.sample(5.5, WIDTH, HEIGHT).x(), 1e-9);
        // smoothstep(0.75) = 0.84375
        assertEquals(3.375, path.sample(8.5, WIDTH, HEIGHT).x(), 1e-9);
    }

    @Test
    void samplingOutsideThePathClampsToTheEndpoints() {
        var before = path().sample(-3, WIDTH, HEIGHT);
        assertEquals(-38, before.z(), 1e-9);
        var after = path().sample(99, WIDTH, HEIGHT);
        assertEquals(4, after.x(), 1e-9);
    }

    @Test
    void invalidPathsAreRejectedAtConstruction() {
        assertThrows(IllegalArgumentException.class, () -> new FilmShot(List.of()));
        assertThrows(IllegalArgumentException.class,
                () -> new FilmShot(List.of(FilmShot.Key.of(0, 0, 0, 0, 0, 0, 50))));
        assertThrows(IllegalArgumentException.class, () -> new FilmShot(List.of(
                FilmShot.Key.of(2, 0, 0, 0, 0, 0, 50),
                FilmShot.Key.of(2, 0, 0, 0, 0, 0, 50))));
        assertThrows(IllegalArgumentException.class,
                () -> FilmShot.Key.of(0, 0, 0, 0, 0, 0, 180));
    }

    @Test
    void keysAreSortedByTimeSoAuthoringOrderDoesNotMatter() {
        var shot = new FilmShot(List.of(
                FilmShot.Key.of(5, 5, 0, 0, 0, 0, 50),
                FilmShot.Key.of(0, 0, 0, 0, 0, 0, 50)));
        assertEquals(5, shot.durationSeconds(), 1e-9);
        assertEquals(0, shot.sample(0, WIDTH, HEIGHT).x(), 1e-9);
    }
}
