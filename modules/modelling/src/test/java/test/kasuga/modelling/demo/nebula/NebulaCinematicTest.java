package test.kasuga.modelling.demo.nebula;

import lib.kasuga.rendering.output.WorldCameraView;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class NebulaCinematicTest {
    @Test void berthAndCameraUseOneBlockPerMetreThroughoutTheFlight() {
        Vec3 centre = new Vec3(0, 513.62, 576);
        assertEquals(centre, NebulaCinematic.toBlocks(NebulaCinematic.berthOrigin()));
        assertEquals(centre, NebulaCinematic.berthBlocks(new Vector3f()));
        Vec3 bow = NebulaCinematic.berthBlocks(new Vector3f(0, 0, .5731f));
        Vec3 stern = NebulaCinematic.berthBlocks(new Vector3f(0, 0, NebulaCinematic.STERN));
        assertEquals(725, bow.distanceTo(stern), .001);
        Vec3 far = centre.add(13_250.123, -2_470.65, 56_234.987);
        assertTrue(far.distanceTo(NebulaCinematic.toBlocks(NebulaCinematic.toRender(far))) < .005);
        for (float time : new float[]{0, 18, 35, 50.8f, 71.5f, 75, 90, 94.2f, 99.96f}) {
            Vector3f eye = eye(camera(time));
            Vector3f craft = NebulaCinematic.pose(time).position();
            Vec3 blocks = NebulaCinematic.toBlocks(craft);
            assertEquals(NebulaCinematic.berthDistance(time) * NebulaCinematic.METRES_PER_MODEL_UNIT,
                    blocks.distanceTo(centre), .01, "Flight distance at " + time);
            assertEquals(eye.distance(craft) * NebulaCinematic.METRES_PER_RENDER_UNIT,
                    blocks.distanceTo(NebulaCinematic.toBlocks(eye)), .002, "Eye distance at " + time);
            assertEquals(eye, NebulaCinematic.toRender(NebulaCinematic.toBlocks(eye)));
        }
    }

    @Test void impulseClearsThePortBeforeWarpCanCharge() {
        assertEquals(0, NebulaCinematic.impulsePower(NebulaCinematic.IMPULSE_IGNITION));
        assertEquals(0, NebulaCinematic.berthDistance(NebulaCinematic.DEPART));
        assertTrue(NebulaCinematic.impulsePower(79) > .9f);
        assertTrue(NebulaCinematic.berthDistance(85) > 2f);
        for (int i = 0; i < NebulaCinematic.WARP_CHARGE * 60; i++) {
            NebulaFlight.WarpState warp = warp(i / 60f);
            assertEquals(0f, warp.charge());
            assertEquals(1f, warp.stretch());
            assertEquals(0f, warp.warpSpeed());
        }
        assertTrue(NebulaCinematic.clearanceMetres(NebulaCinematic.WARP_CHARGE) > 1_300);
        assertTrue(warp(91.6f).charge() > .5f);
        assertEquals(0f, warp(91.6f).warpSpeed());
        assertTrue(warp(93.43f).stretch() > 2.10f);
        assertEquals(0f, NebulaCinematic.impulsePower(93.6f));
        assertTrue(NebulaCinematic.berthDistance(95) - NebulaCinematic.berthDistance(94) > 10f);
        for (float t = 97f; t < 150f; t += .1f) {
            assertEquals(0f, warp(t).flash());
            assertEquals(1f, warp(t).charge());
            assertEquals(1f, warp(t).warpActive());
            assertEquals(16f, warp(t).warpSpeed());
            assertTrue(warp(t + .01f).warpDistance() > warp(t).warpDistance());
        }
    }

    @Test void launchApproachAndSealingShareTheSamePhysicalTrajectory() {
        NebulaCinematic.Shuttle beforeLaunch = NebulaCinematic.shuttle(10);
        assertTrue(beforeLaunch.position().x > .60f);
        assertEquals(-Math.PI / 2, beforeLaunch.yaw(), 1e-6f);
        NebulaCinematic.Shuttle outsidePort = NebulaCinematic.shuttle(18);
        assertTrue(outsidePort.position().x < .40f && outsidePort.position().z < -1.20f);
        assertEquals(0f, outsidePort.doorOpen());
        assertEquals(1f, NebulaCinematic.shuttle(64).doorOpen());
        assertEquals(0f, NebulaCinematic.shuttle(66).position().x);
        NebulaCinematic.Shuttle landed = NebulaCinematic.shuttle(NebulaCinematic.LOCK);
        assertEquals(new Vector3f(0, NebulaCinematic.DECK + .00256f, NebulaCinematic.LANDING_Z), landed.position());
        assertEquals(0f, landed.throttle());
        assertEquals(0f, NebulaCinematic.shuttle(NebulaCinematic.SEALED).doorOpen());
        Vector3f previous = beforeLaunch.position();
        for (int i = 60 * 10; i <= 60 * NebulaCinematic.SEALED; i++) {
            Vector3f pose = NebulaCinematic.shuttle(i / 60f).position();
            assertTrue(pose.distance(previous) * 60 * NebulaCinematic.METRES_PER_MODEL_UNIT < 60f);
            previous = pose;
        }
    }

    @Test void entranceHandoffAndWarpTrackingKeepTheSameWorldCamera() {
        assertTrue(eye(camera(17.999f)).distance(eye(camera(18f))) < .001f);
        WorldCameraView startOfTracking = camera(NebulaCinematic.WARP_CHARGE);
        NebulaFlight.Pose craft = NebulaCinematic.pose(NebulaCinematic.WARP_CHARGE);
        Vector3f offset = eye(startOfTracking).sub(craft.position()).normalize();
        assertTrue(-offset.dot(craft.right()) > .7f, "Warp needs a visible port quarter");
        assertTrue(offset.dot(craft.forward()) < -.3f, "Warp needs an aft sightline");
        Vector3f last = eye(camera(94f));
        float length = projectedLength(94f);
        for (int frame = 94 * 60 + 1; frame <= NebulaCinematic.DURATION * 60; frame++) {
            float time = frame / 60f;
            Vector3f next = eye(camera(time));
            Vector3f relative = new Vector3f(next).sub(NebulaCinematic.pose(time).position());
            assertTrue(relative.dot(craft.forward()) < -1f && relative.dot(craft.right()) < -2f);
            float advance = new Vector3f(next).sub(last).dot(craft.forward());
            assertTrue(advance > .13f && advance < .20f, "Camera advance at " + time + " = " + advance);
            float current = projectedLength(time);
            assertTrue(current < length, "Hull grew at " + time + " from " + length + " to " + current);
            length = current;
            last = next;
        }
    }

    @Test void cameraStaysBehindShuttleDuringAlignment() {
        for (int frame = 58 * 120; frame < 73 * 120; frame++) {
            float time = frame / 120f;
            Vector3f boat = NebulaCinematic.berthPoint(NebulaCinematic.shuttle(time).position());
            float lead = boat.sub(eye(camera(time))).dot(NebulaCinematic.pose(time).forward());
            assertTrue(lead * NebulaCinematic.METRES_PER_RENDER_UNIT > 30f, "Shuttle clearance at " + time);
        }
    }

    @Test void lensKicksAtIgnitionAndSettlesInCruise() {
        assertEquals(28f, camera(93.3f).verticalFov(), .01f);
        assertEquals(68f, camera(93.77f).verticalFov(), .01f);
        assertTrue(camera(98f).verticalFov() < 41f);
    }

    @Test void rendezvousAndWarpRemainFramedInTheActualCameraProjection() {
        for (int frame = 18 * 60; frame < 35 * 60; frame++) {
            float time = frame / 60f;
            Vector3f boat = NebulaCinematic.berthPoint(NebulaCinematic.shuttle(time).position());
            assertFramed(time, boat, .84f);
        }
        for (int frame = 90 * 60; frame <= NebulaCinematic.DURATION * 60; frame++) {
            float time = frame / 60f;
            NebulaFlight.Pose pose = NebulaCinematic.pose(time);
            if (time >= NebulaCinematic.FIN_PASS && time < NebulaCinematic.WARP_WIDE) {
                for (float z : new float[]{-.55f, -.43f, -.328f}) {
                    assertFramed(time, NebulaCinematic.world(pose, new Vector3f(-.116f, .082f, z)), .96f);
                }
                continue;
            }
            for (float x : new float[]{-.266f,.266f}) {
                for (float y : new float[]{-.14f,.14f}) {
                    for (float z : new float[]{-.56f,.574f}) {
                        Vector3f corner = new Vector3f(x, y, z * warp(time).stretch());
                        assertFramed(time, NebulaCinematic.world(pose, corner), .85f);
                    }
                }
            }
        }
    }

    @Test void revealSeparatesSevenFromTheDoorAndBringsTheNacellesToFrameEdge() {
        float previousSpan = 0;
        for (int frame = 28 * 24; frame < 35 * 24; frame++) {
            float time = frame / 24f;
            Matrix4f view = viewProjection(time);
            Vector3f left = view.transformProject(NebulaCinematic.berthPoint(new Vector3f(.116f,.054f,-.56f)));
            Vector3f right = view.transformProject(NebulaCinematic.berthPoint(new Vector3f(-.116f,.054f,-.56f)));
            Vector3f boat = view.transformProject(NebulaCinematic.berthPoint(NebulaCinematic.shuttle(time).position()));
            Vector3f door = view.transformProject(NebulaCinematic.berthPoint(
                    new Vector3f(0,NebulaCinematic.BAY_CENTER,NebulaCinematic.BAY_Z)));
            float span = Math.abs(right.x - left.x);
            assertTrue(span > previousSpan, "Reveal reversed at " + time);
            if (time >= 31f) {
                assertTrue(Math.abs(boat.x - door.x) > .25f, "Shuttle overlaps the bay at " + time);
                assertTrue(Math.abs(door.x) < .55f && Math.abs(door.y) < .72f);
            }
            previousSpan = span;
        }
        assertTrue(previousSpan > 1.56f, "Nozzle separation should exceed 78% of the frame");
    }

    @Test void lowerPassKeepsDishAndSensorOnScreen() {
        for (int frame = Math.round(NebulaCinematic.DEFLECTOR_PASS * 60); frame < NebulaCinematic.COLLECTOR_PASS * 60; frame++) {
            float time = frame / 60f;
            NebulaFlight.Pose pose = NebulaCinematic.pose(time);
            assertFramed(time, NebulaCinematic.world(pose, new Vector3f(0, -.0735f, .252f)), .88f);
            assertFramed(time, NebulaCinematic.world(pose, new Vector3f(0, -.005f, .304f)), .88f);
        }
    }

    @Test void collectorPassKeepsTheHubInViewAndClearsTheSaucer() {
        for (int frame = (int) (NebulaCinematic.COLLECTOR_PASS * 60); frame < NebulaCinematic.PYLON_PASS * 60; frame++) {
            float time = frame / 60f;
            NebulaFlight.Pose pose = NebulaCinematic.pose(time);
            Vector3f hub = NebulaCinematic.world(pose, new Vector3f(-.116f, .098f, .0422f));
            assertFramed(time, hub, .92f);
            Vector3f position = eye(camera(time)).sub(pose.position());
            float x = position.dot(pose.right()) / NebulaFlight.SHIP_SCALE;
            float y = position.dot(pose.up()) / NebulaFlight.SHIP_SCALE;
            float z = position.dot(pose.forward()) / NebulaFlight.SHIP_SCALE;
            assertTrue(y > .115f || Math.hypot(x, z - .304f) > .28, "Saucer clearance at " + time);
        }
    }

    @Test void warpPullbackPreservesScaleCues() {
        float impulse = projectedLength(NebulaCinematic.FOLLOW);
        float charge = projectedLength(NebulaCinematic.WARP_CHARGE);
        float stretched = projectedLength(NebulaCinematic.IGNITION + .13f);
        float tracking = projectedLength(94.2f);
        float cruising = projectedLength(99.9f);
        assertTrue(charge < impulse * .92f);
        assertTrue(stretched > charge * 1.15f);
        assertTrue(tracking < charge * .60f && tracking > .08f);
        assertTrue(cruising > .035f && cruising < tracking * .55f, "Final width " + cruising + " vs " + tracking);
    }

    // Fraction of the horizontal frame occupied by the projected longitudinal axis.
    private static float projectedLength(float time) {
        NebulaFlight.Pose pose = NebulaCinematic.pose(time);
        float stretch = warp(time).stretch();
        Vector3f bow = NebulaCinematic.world(pose, new Vector3f(0, 0, .5731f * stretch));
        Vector3f stern = NebulaCinematic.world(pose, new Vector3f(0, 0, NebulaCinematic.STERN * stretch));
        Matrix4f clip = viewProjection(time);
        return .5f * Math.abs(clip.transformProject(bow).x - clip.transformProject(stern).x);
    }

    private static Matrix4f viewProjection(float time) {
        WorldCameraView view = camera(time);
        Matrix4f clip = new Matrix4f();
        view.projection(.85f / NebulaCinematic.METRES_PER_RENDER_UNIT, 100, clip);
        return clip.mul(view.inverseView(new Matrix4f()).invert());
    }

    private static void assertFramed(float time, Vector3f position, float limit) {
        viewProjection(time).transformProject(position);
        assertTrue(Math.abs(position.x) < limit && Math.abs(position.y) < limit && Math.abs(position.z) < 1,
                () -> "Framing at " + time + " seconds: " + position);
    }

    @Test void interactiveTicksAndOfflineFramesAgreeAtEachNarrativeBeat() {
        for (int fps : new int[]{20, 24, 60}) {
            NebulaSimulation simulation = new NebulaSimulation(7);
            simulation.reset(true);
            for (int frame = 1; frame <= fps * NebulaCinematic.DURATION; frame++) {
                if (fps == 20) simulation.tick();
                else simulation.captureFrame(fps);
                if (frame % fps != 0) continue;
                int seconds = frame / fps;
                float t = simulation.time(1);
                assertEquals(seconds, t, .00018);
                assertEquals(NebulaCinematic.warpTime(t), simulation.warpTime(1));
                WorldCameraView pose = simulation.camera(NebulaCinematic.pose(t), warp(t), 1920, 1080, 0, 0, 1);
                assertEquals(camera(t), pose);
                assertTrue(pose.inverseView(new Matrix4f()).isFinite());
                assertFalse(simulation.triggerWarp());
            }
            assertEquals(0, simulation.emitted());
            simulation.paused(true);
            simulation.tick();
            assertEquals(NebulaCinematic.DURATION, simulation.time(1), .00018);
        }
    }

    private static NebulaFlight.WarpState warp(float time) {
        return NebulaFlight.sampleWarp(NebulaCinematic.warpTime(time), true);
    }

    private static WorldCameraView camera(float time) {
        return NebulaCinematic.camera(NebulaCinematic.pose(time), warp(time), time, 1920, 1080, 0, 0);
    }

    private static Vector3f eye(WorldCameraView camera) {
        return new Vector3f((float) camera.x(), (float) camera.y(), (float) camera.z());
    }
}
