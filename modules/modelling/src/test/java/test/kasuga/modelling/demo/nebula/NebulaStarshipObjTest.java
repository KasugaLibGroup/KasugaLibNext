package test.kasuga.modelling.demo.nebula;

import lib.kasuga.rendering.output.WorldCameraView;
import org.joml.Intersectionf;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import java.awt.image.BufferedImage;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class NebulaStarshipObjTest {
    // The flat renderer uploads three vertices of sixteen floats per triangle.
    private static final int MAX_SHIP_TRIANGLES = (22 * 1024 * 1024) / (3 * 16 * Float.BYTES);

    @Test void sharedObjAndMtlProcessorsRetainPbrValuesNegativeIndicesAndMissingNormals() {
        var mesh = lib.kasuga.rendering.models.mc.typo.KsgObjLoader.loadFlatMesh("""
                v 0 0 0
                v 1 0 0
                v 0 1 0
                usemtl fixture
                f -3 -2 -1
                """, """
                newmtl fixture
                Kd 0.1 0.2 0.3
                Ke 0.3 0.4 0
                Pr 0.42
                d 1
                map_Kd base.png
                map_Bump normal.png
                map_Pr orm.png
                map_Ke emission.png
                """, ignored -> 5f);
        assertEquals(1, mesh.triangleCount());
        assertEquals(48, mesh.vertices().length);
        assertEquals(1, mesh.vertices()[5], .00001f);
        assertEquals(.5f, mesh.vertices()[12], .00001f);
        assertEquals(.42f, mesh.vertices()[13], .00001f);
        assertEquals(5, mesh.vertices()[14]);
        var material = mesh.materials().get("fixture");
        assertEquals("base.png", material.getMap_Kd());
        assertEquals("normal.png", material.getMap_Bump());
        assertEquals("orm.png", material.getMap_Pr());
        assertEquals("emission.png", material.getMap_Ke());
    }

    @Test void imagegenHullAlbedoIsUsedByEveryStandaloneMaterial() throws Exception {
        String mtl = resource("assets/kasuga_demo/models/constitution_starship.mtl");
        long materials = mtl.lines().filter(line -> line.startsWith("newmtl ")).count();
        assertEquals(materials, mtl.lines().filter(line -> line.equals(
                "map_Kd constitution_starship_imagegen_basecolor.png")).count(),
                "Standalone materials still point at the old procedural checkerboard");
        Set<String> textures = new HashSet<>();
        textures.add("constitution_starship_imagegen_basecolor.png");
        Set<String> samplers = new HashSet<>();
        for (NebulaStarshipRenderer.DetailMap detail : NebulaStarshipRenderer.DETAIL_MAPS) {
            assertTrue(textures.add(detail.file()), "Shared detail sheet " + detail.file());
            assertTrue(samplers.add(detail.sampler()), "Duplicate sampler " + detail.sampler());
        }
        assertEquals(10, samplers.size());
        Set<Integer> fingerprints = new HashSet<>();
        for (String texture : textures) {
            try (InputStream input = getClass().getClassLoader().getResourceAsStream("assets/kasuga_demo/models/" + texture)) {
                assertNotNull(input, texture);
                BufferedImage image = javax.imageio.ImageIO.read(input);
                assertNotNull(image, texture);
                assertEquals(image.getWidth(), image.getHeight());
                assertTrue(image.getWidth() >= 1024, texture);
                int low = 255, high = 0;
                int fingerprint = 1;
                for (int y = 0; y < image.getHeight(); y += 17) {
                    for (int x = 0; x < image.getWidth(); x += 17) {
                        int rgba = image.getRGB(x, y);
                        fingerprint = 31 * fingerprint + rgba;
                        assertEquals(255, rgba >>> 24, "Hull albedo must be opaque");
                        int green = (rgba >>> 8) & 255;
                        low = Math.min(low, green);
                        high = Math.max(high, green);
                    }
                }
                assertTrue(high - low > 40, "Insufficient detail for panel relief in " + texture);
                assertTrue(fingerprints.add(fingerprint), "Duplicate texture content " + texture);
            }
        }
    }

    @Test void runtimeParserProducesFiniteInterleavedGpuVertices() throws Exception {
        String obj = resource("assets/kasuga_demo/models/constitution_starship.obj");
        String mtl = resource("assets/kasuga_demo/models/constitution_starship.mtl");
        var mesh = NebulaStarshipRenderer.parseMesh(obj, mtl);
        assertTrue(mesh.triangleCount() >= 1_000 && mesh.triangleCount() <= MAX_SHIP_TRIANGLES);
        assertEquals(mesh.triangleCount() * 3, mesh.vertexCount());
        assertEquals(mesh.vertexCount() * 16, mesh.vertices().length);
        for (float value : mesh.vertices()) assertTrue(Float.isFinite(value));
        Set<Integer> kinds = new HashSet<>();
        for (int i = 14; i < mesh.vertices().length; i += 16) kinds.add((int) mesh.vertices()[i]);
        assertTrue(kinds.containsAll(List.of(2, 8, 9, 11, 12, 13, 18, 21, 22, 23, 24, 26, 27, 28, 29)),
                "Coils, doors, titanium, pressure shell, deck, nacelle and saucer require distinct shading");
        assertEquals(-.56f, mesh.minZ(), .0001f);
        assertTrue(mesh.minY() >= -.23f && mesh.maxY() <= .23f);
        assertTrue(mesh.minX() >= -.42f && mesh.maxX() <= .42f);
        assertTrue(mesh.minZ() >= -.66f && mesh.maxZ() <= .66f);
        checkCameraClearance(mesh, false);
    }

    @Test void shuttleFitsInsideOpenHangarAndLandsOnItsDeck() throws Exception {
        String mtl = resource("assets/kasuga_demo/models/constitution_starship.mtl");
        String smallCraft = resource("assets/kasuga_demo/models/shuttle_seven.obj");
        var shuttle = lib.kasuga.rendering.models.mc.typo.KsgObjLoader.loadFlatMesh(smallCraft, mtl, null);
        assertTrue(shuttle.triangleCount() > 0 && shuttle.triangleCount() < 3_000);
        assertTrue(shuttle.materials().containsKey("shuttle_drive"));
        float metres = NebulaCinematic.METRES_PER_MODEL_UNIT;
        assertEquals(9.83f, (shuttle.maxZ() - shuttle.minZ()) * metres, .02f);
        assertEquals(6.27f, (shuttle.maxX() - shuttle.minX()) * metres, .02f);
        for (float value : shuttle.vertices()) assertTrue(Float.isFinite(value));

        // Sweep the shuttle's level bounds along +Z to its final position. The eight
        // sliding panels should be the only solid surfaces in that corridor.
        var ship = NebulaStarshipRenderer.parseMesh(
                resource("assets/kasuga_demo/models/constitution_starship.obj"), mtl);
        float[] vertices = ship.vertices();
        float floor = NebulaCinematic.shuttle(NebulaCinematic.LOCK).position().y + shuttle.minY();
        assertEquals(NebulaCinematic.DECK, floor, .000001f);
        Vector3f centre = NebulaCinematic.shuttle(NebulaCinematic.LOCK).position();
        Vector3f nose = new Vector3f(centre).add(0, 0, shuttle.maxZ());
        Vector3f tail = new Vector3f(centre).add(0, 0, shuttle.minZ());
        assertEquals(9.83, NebulaCinematic.berthBlocks(tail).distanceTo(NebulaCinematic.berthBlocks(nose)), .02);
        Vector3f wheels = new Vector3f(centre).add(0, shuttle.minY(), 0);
        Vector3f target = new Vector3f(0, NebulaCinematic.DECK, NebulaCinematic.LANDING_Z);
        assertTrue(NebulaCinematic.berthBlocks(wheels).distanceTo(NebulaCinematic.berthBlocks(target)) < .001);
        float ceiling = NebulaCinematic.BAY_CENTER + shuttle.maxY();
        float bow = NebulaCinematic.LANDING_Z + shuttle.maxZ();
        boolean touchesDeck = false;
        Set<Integer> upperTracks = new HashSet<>();
        Set<Integer> lowerTracks = new HashSet<>();
        for (int i = 0; i < vertices.length; i += 3 * 16) {
            float minX = Math.min(vertices[i], Math.min(vertices[i + 16], vertices[i + 32]));
            float maxX = Math.max(vertices[i], Math.max(vertices[i + 16], vertices[i + 32]));
            float minY = Math.min(vertices[i + 1], Math.min(vertices[i + 17], vertices[i + 33]));
            float maxY = Math.max(vertices[i + 1], Math.max(vertices[i + 17], vertices[i + 33]));
            float minZ = Math.min(vertices[i + 2], Math.min(vertices[i + 18], vertices[i + 34]));
            float maxZ = Math.max(vertices[i + 2], Math.max(vertices[i + 18], vertices[i + 34]));
            float kind = vertices[i + 14];
            if (kind == 8 || kind == 9) {
                // Check every panel, even its corners outside the shuttle's swept bounds.
                int track = doorTrack(minZ);
                assertEquals(track, doorTrack(maxZ), "A slat straddles two tracks");
                assertTrue(track >= 0 && track < 4);
                float travel = .02030f - (.00225f + .00450f * track) * 1.10f;
                if (kind == 8) {
                    upperTracks.add(track);
                    assertTrue(minY + travel > ceiling && maxY + travel < -.0215f);
                } else {
                    lowerTracks.add(track);
                    assertTrue(maxY - travel < floor && minY - travel > -.085f);
                }
                assertTrue(maxZ < NebulaCinematic.LANDING_Z + shuttle.minZ(), "Doors intersect the docked shuttle");
                continue;
            }
            if (minX >= shuttle.maxX() || maxX <= shuttle.minX() || minZ >= bow) continue;
            if (minZ <= NebulaCinematic.LANDING_Z && maxZ >= NebulaCinematic.LANDING_Z
                    && Math.abs(maxY - floor) < .00001f && Math.abs(minY - floor) < .00001f) {
                touchesDeck = true;
            }
            if (maxY > floor + .00001f && minY < ceiling)
                fail("Static hull geometry obstructs the shuttle path at triangle " + i / 48);
        }
        assertEquals(Set.of(0, 1, 2, 3), upperTracks);
        assertEquals(upperTracks, lowerTracks);
        assertTrue(touchesDeck, "Missing landing surface");
    }

    private static int doorTrack(float z) {
        return Math.round((z - NebulaCinematic.BAY_Z - .001504f) / .001222f);
    }

    @Test void orbitalRingContainsAPhysicalLaunchCorridorAndLargeStationStructures() throws Exception {
        String obj = resource("assets/kasuga_demo/models/orbital_berth.obj");
        String mtl = resource("assets/kasuga_demo/models/constitution_starship.mtl");
        NebulaStarshipRenderer.MeshData station = NebulaStarshipRenderer.parseMesh(obj, mtl);
        float metres = NebulaCinematic.METRES_PER_MODEL_UNIT;
        assertTrue((station.maxX() - station.minX()) * metres > 3_200);
        assertTrue((station.maxY() - station.minY()) * metres > 2_850);
        assertTrue((station.maxZ() - station.minZ()) * metres > 2_800);
        assertEquals(NebulaCinematic.STATION_FORWARD_LIMIT, station.maxZ(), .000001f);
        assertTrue(station.triangleCount() > 60_000 && station.triangleCount() < 135_000);
        for (String group : List.of("habitation_pressure_ring", "terminal_flight_deck", "transfer_concourse",
                "orbital_spindle", "freight_port_shed", "high_port_shed", "terminal_cabins",
                "traffic_control", "radiator_panel", "ring_cabin_panes", "terminal_jamb_light",
                "ring_web", "terminal_tower", "terminal_heat_vane", "joint_plate", "coolant_header",
                "concourse_frames", "habitat_canopy", "dock_service_line", "transit_roof_main",
                "transit_coolant", "transit_airlock", "pressure_joint", "insulated_union")) {
            assertTrue(obj.contains("g " + group + "\n"), group);
        }
        float[] vertices = station.vertices();
        Set<Integer> stationKinds = new HashSet<>();
        for (int i = 14; i < vertices.length; i += 48) stationKinds.add((int) vertices[i]);
        assertTrue(stationKinds.containsAll(List.of(19, 20, 21, 25, 27, 28)),
                "Missing module, radiator, deck, gallery, pipe rack or insulation");
        checkCameraClearance(station, true);
        for (int i = 0; i < vertices.length; i += 48) {
            // Conservative triangle bounds must leave the initial taxi corridor open.
            boolean overlaps = overlaps(vertices, i, 0, .394f, .656f)
                    && overlaps(vertices, i, 1, .060f, .073f)
                    && overlaps(vertices, i, 2, -1.320f, -1.278f);
            assertFalse(overlaps, "Station surface obstructs launch near triangle " + (i / 48));
        }
    }

    @Test void wideShotsContainTheWholeOrbitalPort() throws Exception {
        String obj = resource("assets/kasuga_demo/models/orbital_berth.obj");
        String mtl = resource("assets/kasuga_demo/models/constitution_starship.mtl");
        float[] vertices = NebulaStarshipRenderer.parseMesh(obj, mtl).vertices();
        for (float time : new float[]{77.6f, 80f, 82.5f, 83.69f}) {
            NebulaFlight.WarpState warp = NebulaFlight.sampleWarp(NebulaCinematic.warpTime(time), true);
            WorldCameraView camera = NebulaCinematic.camera(NebulaCinematic.pose(time), warp, time, 1920, 1080, 0, 0);
            Matrix4f projection = new Matrix4f();
            camera.projection(.85f / NebulaCinematic.METRES_PER_RENDER_UNIT, 100, projection);
            projection.mul(camera.inverseView(new Matrix4f()).invert());
            Vector3f local = new Vector3f();
            float extent = 0;
            for (int i = 0; i < vertices.length; i += 16) {
                local.set(vertices[i], vertices[i + 1], vertices[i + 2]);
                Vector3f projected = projection.transformProject(NebulaCinematic.berthPoint(local));
                extent = Math.max(extent, Math.max(Math.abs(projected.x), Math.abs(projected.y)));
            }
            assertTrue(extent < 1f, "Station edge at " + time + " seconds projected to " + extent);
        }
    }

    private record FaceBatch(int first, int end, Vector3f low, Vector3f high) {}

    // OBJ triangles are contiguous within a panel. Batch them once to avoid
    // scanning a quarter of a million triangles for every frame of the film.
    private static List<FaceBatch> faceBatches(float[] points) {
        List<FaceBatch> groups = new ArrayList<>();
        Vector3f p = new Vector3f();
        for (int first = 0; first < points.length; first += 48 * 64) {
            int end = Math.min(first + 48 * 64, points.length);
            Vector3f low = new Vector3f(Float.POSITIVE_INFINITY);
            Vector3f high = new Vector3f(Float.NEGATIVE_INFINITY);
            for (int i = first; i < end; i += 16) {
                p.set(points[i], points[i + 1], points[i + 2]);
                low.min(p);
                high.max(p);
            }
            groups.add(new FaceBatch(first, end, low, high));
        }
        return groups;
    }

    // Test the actual OBJ faces, including the yard ribs and raised deck plates.
    // Stop before the animated vanes and the optical warp stretch change their bind pose.
    private static void checkCameraClearance(NebulaStarshipRenderer.MeshData mesh, boolean fixedStation) {
        float metres = NebulaCinematic.METRES_PER_MODEL_UNIT;
        float margin = 10f / metres;
        float[] points = mesh.vertices();
        List<FaceBatch> batches = faceBatches(points);
        Vector3f nearest = new Vector3f();
        for (int frame = 0; frame < 24 * NebulaCinematic.WARP_CHARGE; frame++) {
            float time = frame / 24f;
            NebulaFlight.Pose pose = NebulaCinematic.pose(time);
            NebulaFlight.WarpState warp = NebulaFlight.sampleWarp(NebulaCinematic.warpTime(time), true);
            WorldCameraView camera = NebulaCinematic.camera(pose, warp, time, 1920, 1080, 0, 0);
            Vector3f offset = new Vector3f((float) camera.x(), (float) camera.y(), (float) camera.z())
                    .sub(fixedStation ? NebulaCinematic.berthOrigin() : pose.position());
            Vector3f eye = new Vector3f(offset.dot(pose.right()), offset.dot(pose.up()), offset.dot(pose.forward()))
                    .div(NebulaFlight.SHIP_SCALE);
            float distanceSquared = margin * margin;
            for (FaceBatch batch : batches) {
                if (!Intersectionf.testAabSphere(batch.low, batch.high, eye, distanceSquared)) continue;
                for (int i = batch.first; i < batch.end; i += 48) {
                    Intersectionf.findClosestPointOnTriangle(points[i], points[i + 1], points[i + 2],
                            points[i + 16], points[i + 17], points[i + 18],
                            points[i + 32], points[i + 33], points[i + 34], eye.x, eye.y, eye.z, nearest);
                    distanceSquared = Math.min(distanceSquared, eye.distanceSquared(nearest));
                }
            }
            float clearance = (float) Math.sqrt(distanceSquared) * metres;
            assertTrue(clearance >= 3f, () -> "Camera only " + clearance + " m away at " + time + " s");
            if (!fixedStation && time == NebulaCinematic.HULL_PASS) {
                assertTrue(clearance <= 8f, "Start the skim within 8 m of the actual hull");
            }
        }
    }

    private static boolean overlaps(float[] vertices, int i, int axis, float low, float high) {
        float a = vertices[i + axis], b = vertices[i + 16 + axis], c = vertices[i + 32 + axis];
        return Math.max(a, Math.max(b, c)) > low && Math.min(a, Math.min(b, c)) < high;
    }

    @Test void standaloneObjMatchesNebulaEnvelopeWithoutDegenerateGeometry() throws Exception {
        String obj = resource("assets/kasuga_demo/models/constitution_starship.obj");
        String mtl = resource("assets/kasuga_demo/models/constitution_starship.mtl");
        assertTrue(obj.contains("mtllib constitution_starship.mtl"));

        List<float[]> positions = new ArrayList<>();
        List<float[]> texCoords = new ArrayList<>();
        List<float[]> normals = new ArrayList<>();
        Set<String> groups = new HashSet<>();
        Set<String> usedMaterials = new HashSet<>();
        Map<String, List<float[]>> details = new HashMap<>();
        for (String name : List.of("registry", "registry_lamp", "saucer_tiles", "saucer_windows_lower",
                "saucer_windows_upper", "deflector_vanes", "bridge_windows", "bridge_frames",
                "bridge_pier", "rim_reveal", "nozzle_shroud", "collector_clamp", "coil_isolator",
                "collector_hood", "collector_turbine", "collector_seal", "collector_lens", "collector_spine",
                "warp_fin", "fin_duct", "fin_heat_sink", "fin_hinge", "fin_actuator", "nacelle_registry",
                "bay_lock", "hangar_conduit", "hangar_coaming", "dorsal_trunk", "neck_windows",
                "engineering_hull", "pylon_saddle", "deflector", "secondary_windows",
                "deflector_rings", "deflector_slots", "deflector_cleats", "secondary_reveals",
                "keel_louvres", "keel_fairing", "keel_endplate")) details.put(name, new ArrayList<>());
        int triangles = 0;
        String group = "", material = "";
        for (String raw : obj.split("\\R")) {
            String line = raw.strip();
            if (line.isEmpty() || line.startsWith("#")) continue;
            String[] p = line.split("\\s+");
            switch (p[0]) {
                case "g" -> { group = p[1]; groups.add(group); }
                case "usemtl" -> { material = p[1]; usedMaterials.add(material); }
                case "v" -> positions.add(vec(p, 1));
                case "vt" -> texCoords.add(new float[]{Float.parseFloat(p[1]), Float.parseFloat(p[2])});
                case "vn" -> normals.add(vec(p, 1));
                case "f" -> {
                    assertFalse(group.isEmpty(), "Every OBJ face must belong to a named group");
                    assertFalse(material.isEmpty(), "Every OBJ face must declare a material");
                    List<int[]> corners = new ArrayList<>();
                    for (int i = 1; i < p.length; i++) corners.add(binding(p[i], positions.size(), texCoords.size(), normals.size()));
                    assertEquals(3, corners.size(), "This compact asset must triangulate every face explicitly");
                    float[] a = positions.get(corners.get(0)[0]);
                    float[] b = positions.get(corners.get(1)[0]);
                    float[] c = positions.get(corners.get(2)[0]);
                    // Compare against the longest edge as well as the generator's area floor.
                    // This catches slivers without discarding tiny, well-shaped grille faces.
                    float edge2 = Math.max(distance2(a, b), Math.max(distance2(b, c), distance2(c, a)));
                    assertTrue(area2(a, b, c) > Math.max(1e-16f, 1e-7f * edge2 * edge2),
                            "Degenerate triangle in group " + group);
                    List<float[]> selected = details.get(group);
                    if (selected != null) {
                        selected.add(a);
                        selected.add(b);
                        selected.add(c);
                    }
                    triangles++;
                }
                default -> { }
            }
        }

        assertTrue(triangles >= 1_000 && triangles <= MAX_SHIP_TRIANGLES,
                "OBJ triangle budget should preserve near-detail without pointless cost: " + triangles);
        assertEquals(positions.size(), texCoords.size(), "Every generated vertex needs a PBR UV");
        for (float[] uv : texCoords) for (float v : uv) assertTrue(Float.isFinite(v));
        for (float[] p : positions) for (float v : p) assertTrue(Float.isFinite(v));
        for (float[] n : normals) {
            float length = (float) Math.sqrt(n[0] * n[0] + n[1] * n[1] + n[2] * n[2]);
            assertTrue(Float.isFinite(length) && length > .98f && length < 1.02f, "OBJ normal is not unit length");
        }

        float minX = Float.POSITIVE_INFINITY, minY = Float.POSITIVE_INFINITY, minZ = Float.POSITIVE_INFINITY;
        float maxX = Float.NEGATIVE_INFINITY, maxY = Float.NEGATIVE_INFINITY, maxZ = Float.NEGATIVE_INFINITY;
        for (float[] p : positions) {
            minX = Math.min(minX, p[0]); maxX = Math.max(maxX, p[0]);
            minY = Math.min(minY, p[1]); maxY = Math.max(maxY, p[1]);
            minZ = Math.min(minZ, p[2]); maxZ = Math.max(maxZ, p[2]);
        }
        assertTrue(minX >= -.42f && maxX <= .42f, "OBJ escaped X envelope: " + minX + ".." + maxX);
        assertTrue(minY >= -.23f && maxY <= .23f, "OBJ escaped Y envelope: " + minY + ".." + maxY);
        assertTrue(minZ >= -.66f && maxZ <= .66f, "OBJ escaped Z envelope: " + minZ + ".." + maxZ);
        assertEquals(-.56f, minZ, .0001f, "Nozzle plane must stay at the CPU particle origin");
        assertTrue(maxZ > .52f, "Saucer did not retain a credible forward silhouette");
        float length = maxZ - minZ;
        float beam = maxX - minX;
        assertTrue(beam / length > .46f && beam / length < .49f, "Check saucer width against overall length");
        float metres = NebulaCinematic.METRES_PER_MODEL_UNIT;
        assertEquals(725f, length * metres, .03f);
        assertEquals(339f, beam * metres, .30f);
        assertEquals(167f, (maxY - minY) * metres, .15f);
        assertEquals(-minX, maxX, .0001f);
        assertEquals(.116f, NebulaTextures.NACELLE_AXIS_X);
        assertEquals(.054f, NebulaTextures.NACELLE_AXIS_Y);
        assertEquals(-.56f, NebulaTextures.NACELLE_NOZZLE_Z);
        assertTrue(hasVertex(positions, -.116f, .054f, -.56f), "Left OBJ nozzle drifted from the CPU emitter");
        assertTrue(hasVertex(positions, .116f, .054f, -.56f), "Right OBJ nozzle drifted from the CPU emitter");

        assertCloseUpDetails(details);
        assertSecondaryHull(details, metres);
        assertTrue(groups.contains("saucer_top"));
        assertTrue(groups.contains("bridge"));
        assertTrue(groups.contains("neck"));
        assertTrue(groups.contains("engineering_hull"));
        assertTrue(groups.contains("pylon_left"));
        assertTrue(groups.contains("pylon_right"));
        assertTrue(groups.contains("nacelle_left"));
        assertTrue(groups.contains("nacelle_right"));
        assertTrue(groups.stream().filter(g -> g.startsWith("coil_left_")).count() >= 18,
                "Left nacelle needs readable field channels");
        assertTrue(groups.stream().filter(g -> g.startsWith("coil_right_")).count() >= 18,
                "Right nacelle needs readable field channels");

        Map<String, String> mtlColors = new HashMap<>();
        String current = null;
        for (String raw : mtl.split("\\R")) {
            String line = raw.strip();
            if (line.startsWith("newmtl ")) current = line.substring(7);
            else if (current != null && line.startsWith("Kd ")) mtlColors.put(current, line);
        }
        assertFalse(usedMaterials.isEmpty());
        for (String used : usedMaterials) assertTrue(mtlColors.containsKey(used), "Undefined OBJ material " + used);
        for (String map : new String[]{"map_Kd", "map_Bump", "map_Pr", "map_Ke"})
            assertTrue(mtl.contains(map + " constitution_starship_"), "Missing PBR slot " + map);
        assertPbrImage("assets/kasuga_demo/models/constitution_starship_basecolor.png");
        assertPbrImage("assets/kasuga_demo/models/constitution_starship_normal.png");
        assertPbrImage("assets/kasuga_demo/models/constitution_starship_metallic_roughness.png");
        assertPbrImage("assets/kasuga_demo/models/constitution_starship_emissive.png");
    }

    private static void assertSecondaryHull(Map<String, List<float[]>> details, float metres) {
        float stern = Float.POSITIVE_INFINITY;
        float bow = Float.NEGATIVE_INFINITY;
        float keel = Float.POSITIVE_INFINITY;
        float sternKeel = Float.POSITIVE_INFINITY;
        for (float[] p : details.get("engineering_hull")) {
            stern = Math.min(stern, p[2]);
            bow = Math.max(bow, p[2]);
            keel = Math.min(keel, p[1]);
            if (Math.abs(p[2] - NebulaCinematic.BAY_Z) < .00001f) sternKeel = Math.min(sternKeel, p[1]);
        }
        assertEquals(NebulaCinematic.BAY_Z, stern, .00001f);
        assertEquals(264.25f, (bow - stern) * metres, .1f, "Pressure vessel length");
        assertEquals(23.9f, (sternKeel - keel) * metres, .1f, "Keel rise to flight deck");
        assertEquals(241.86f, (stern - NebulaTextures.NACELLE_NOZZLE_Z) * metres, .1f);
        float radius = 0;
        for (float[] p : details.get("deflector")) radius = Math.max(radius, Math.abs(p[0]));
        assertEquals(48.63f, 2 * radius * metres, .1f, "Main deflector diameter");
        float rim = Float.NEGATIVE_INFINITY;
        float throat = Float.POSITIVE_INFINITY;
        for (float[] p : details.get("deflector")) {
            double radial = Math.hypot(p[0], p[1] + .0735);
            if (radial > .034) rim = Math.max(rim, p[2]);
            if (radial > .014 && radial < .018) throat = Math.min(throat, p[2]);
        }
        assertEquals(8.96f, (rim - throat) * metres, .05f, "Dish recess behind the lip");
        assertEquals(2 * 8 * 8 * 6, details.get("keel_louvres").size());
        assertEquals(8 * details.get("secondary_windows").size(), details.get("secondary_reveals").size());
        for (float[] p : details.get("keel_fairing")) {
            assertTrue(p[1] >= keel && p[2] > 0, "Cooling banks must clear the keel and the flight deck");
        }
    }

    private static void assertCloseUpDetails(Map<String, List<float[]>> details) {
        for (Map.Entry<String, List<float[]>> entry : details.entrySet())
            assertFalse(entry.getValue().isEmpty(), "Missing close-up geometry: " + entry.getKey());

        // The lamps sit inboard of the painted name. Their footprints must not
        // overlap the lettering when the camera flies over the forward deck.
        double innerInk = Double.POSITIVE_INFINITY;
        double outerLamp = 0;
        for (float[] p : details.get("registry"))
            innerInk = Math.min(innerInk, Math.hypot(p[0], p[2] - .304));
        for (float[] p : details.get("registry_lamp"))
            outerLamp = Math.max(outerLamp, Math.hypot(p[0], p[2] - .304));
        assertTrue(innerInk - outerLamp > .002, "Registry lamps overlap the ship's name");

        // Test the actual mesh at both ends of USS ENTERPRISE, including
        // the trailing edge of the port plate that previously hid the U.
        double inkLeft = 0, inkRight = 0, plateEdge = Math.PI;
        for (float[] p : details.get("registry")) {
            double angle = Math.atan2(p[0] / .7595, (p[2] - .304) / .78);
            inkLeft = Math.min(inkLeft, angle);
            inkRight = Math.max(inkRight, angle);
        }
        for (float[] p : details.get("saucer_tiles")) {
            double x = p[0] / .7595, z = (p[2] - .304) / .78;
            double radius = Math.hypot(x, z);
            if (radius > .15 && radius < .287) plateEdge = Math.min(plateEdge, Math.abs(Math.atan2(x, z)));
        }
        assertTrue(inkLeft < -.62 && inkRight > .61, "Missing outer strokes of the ship name");
        assertTrue(plateEdge > Math.max(-inkLeft, inkRight) + .01 && plateEdge < .8,
                "Raised armour crosses the lettering or leaves an excessive gap");
        List<float[]> ink = details.get("registry");
        for (int i = 0; i < ink.size(); i += 3) {
            double low = Double.POSITIVE_INFINITY, high = 0;
            for (int k = i; k < i + 3; k++) {
                float[] p = ink.get(k);
                double radius = Math.hypot(p[0] / .7595, (p[2] - .304) / .78);
                low = Math.min(low, radius);
                high = Math.max(high, radius);
            }
            assertTrue(low >= .234998 || high <= .235002, "Registry stroke bridges the deck crest");
        }

        // Each illuminated aperture is a separate quad made of two triangles.
        List<float[]> lower = details.get("saucer_windows_lower");
        List<float[]> upper = details.get("saucer_windows_upper");
        assertTrue(lower.size() >= 100 * 6 && upper.size() >= 100 * 6);
        float lowerTop = Float.NEGATIVE_INFINITY;
        float upperBottom = Float.POSITIVE_INFINITY;
        for (float[] p : lower) lowerTop = Math.max(lowerTop, p[1]);
        for (float[] p : upper) upperBottom = Math.min(upperBottom, p[1]);
        float metres = NebulaCinematic.METRES_PER_MODEL_UNIT;
        float lowerBottom = lower.stream().map(p -> p[1]).min(Float::compare).orElseThrow();
        assertEquals(1.45f, (lowerTop - lowerBottom) * metres, .03f);
        assertEquals(3.6f, (upperBottom - lowerBottom) * metres, .03f);
        assertEquals(40 * 6, details.get("deflector_vanes").size(), "Missing deflector vanes");

        // Undo the primary hull fit before measuring radii about the bridge axis.
        double glassRadius = 0;
        double frameRadius = 0;
        float top = Float.NEGATIVE_INFINITY;
        float bottom = Float.POSITIVE_INFINITY;
        for (float[] p : details.get("bridge_windows")) {
            if (p[1] < .100f) continue;
            glassRadius = Math.max(glassRadius, bridgeRadius(p));
            top = Math.max(top, p[1]);
            bottom = Math.min(bottom, p[1]);
        }
        for (float[] p : details.get("bridge_frames")) {
            if (p[1] >= .100f) frameRadius = Math.max(frameRadius, bridgeRadius(p));
        }
        assertEquals(1.08f, (top - bottom) * metres, .03f);
        double recess = (frameRadius - glassRadius) * .7595 * metres;
        assertTrue(recess > .45 && recess < .75, "Check pressure-window recess: " + recess);
    }

    private static double bridgeRadius(float[] p) {
        return Math.hypot(p[0] / .7595, (p[2] - .304) / .78 + .010);
    }

    private static float[] vec(String[] parts, int offset) {
        return new float[]{Float.parseFloat(parts[offset]), Float.parseFloat(parts[offset + 1]),
                Float.parseFloat(parts[offset + 2])};
    }

    private static boolean hasVertex(List<float[]> positions, float x, float y, float z) {
        for (float[] p : positions) {
            if (Math.abs(p[0] - x) < .0001f && Math.abs(p[1] - y) < .0001f && Math.abs(p[2] - z) < .0001f)
                return true;
        }
        return false;
    }

    private static int[] binding(String token, int vertices, int texCoords, int normals) {
        String[] parts = token.split("/", -1);
        int vi = Integer.parseInt(parts[0]);
        if (vi < 0) vi = vertices + vi;
        else vi--;
        if (vi < 0 || vi >= vertices) throw new AssertionError("Vertex index out of range: " + token);
        assertTrue(parts.length >= 2 && !parts[1].isEmpty(), "Every face needs a PBR UV");
        int ti = Integer.parseInt(parts[1]);
        if (ti < 0) ti = texCoords + ti;
        else ti--;
        if (ti < 0 || ti >= texCoords) throw new AssertionError("UV index out of range: " + token);
        assertTrue(parts.length >= 3 && !parts[2].isEmpty(), "Every face needs a normal");
        int ni = Integer.parseInt(parts[2]);
        if (ni < 0) ni = normals + ni;
        else ni--;
        if (ni < 0 || ni >= normals) throw new AssertionError("Normal index out of range: " + token);
        return new int[]{vi, ni};
    }

    private static void assertPbrImage(String path) throws Exception {
        var stream = NebulaStarshipObjTest.class.getClassLoader().getResourceAsStream(path);
        assertNotNull(stream, "Missing PBR texture: " + path);
        try (stream) {
            var image = javax.imageio.ImageIO.read(stream);
            assertNotNull(image, "Cannot decode PBR texture: " + path);
            assertEquals(512, image.getWidth());
            assertEquals(512, image.getHeight());
            boolean varying = false;
            int first = image.getRGB(0, 0);
            for (int y = 0; y < image.getHeight() && !varying; y += 16)
                for (int x = 0; x < image.getWidth(); x += 16)
                    if (image.getRGB(x, y) != first) { varying = true; break; }
            assertTrue(varying, "PBR texture is a flat placeholder without usable detail: " + path);
        }
    }

    private static float distance2(float[] a, float[] b) {
        float dx = b[0] - a[0], dy = b[1] - a[1], dz = b[2] - a[2];
        return dx * dx + dy * dy + dz * dz;
    }

    private static float area2(float[] a, float[] b, float[] c) {
        float ux = b[0] - a[0], uy = b[1] - a[1], uz = b[2] - a[2];
        float vx = c[0] - a[0], vy = c[1] - a[1], vz = c[2] - a[2];
        float x = uy * vz - uz * vy, y = uz * vx - ux * vz, z = ux * vy - uy * vx;
        return x * x + y * y + z * z;
    }

    private static String resource(String path) throws Exception {
        var stream = NebulaStarshipObjTest.class.getClassLoader().getResourceAsStream(path);
        assertNotNull(stream, "Missing standalone OBJ resource: " + path);
        try (stream) { return new String(stream.readAllBytes(), StandardCharsets.UTF_8); }
    }
}
