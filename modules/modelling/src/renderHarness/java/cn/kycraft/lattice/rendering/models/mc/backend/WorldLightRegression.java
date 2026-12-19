package cn.kycraft.lattice.rendering.models.mc.backend;

import cn.kycraft.lattice.rendering.lighting.LightBuffer;
import cn.kycraft.lattice.rendering.lighting.LightTiles;
import cn.kycraft.lattice.rendering.lighting.LightSource;
import cn.kycraft.lattice.rendering.models.uml.backend.gpu.buf.tbo.TBOBuffer;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL30;
import org.lwjgl.system.MemoryUtil;

import java.nio.ByteBuffer;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;

import static cn.kycraft.lattice.rendering.models.mc.backend.GlFixture.*;

/** Production resource shaders and buffer layout, tested with actual color/depth textures. */
final class WorldLightRegression {
    private static final int WIDTH = 192;
    private static final int HEIGHT = 128;
    private static final String ROOT = "/assets/lattice/shaders/core/lighting/world_lights";

    private static final LightSource POINT = LightSource.point(0, 0, 0).build();
    private static final LightSource PANEL = LightSource.area(0, 0, 0, .6f, .4f).twoSided(true).build();
    private static final LightSource VOLUME = LightSource.volumetric(0, 0, 0).medium(.5f, .25f).build();

    private WorldLightRegression() {}

    private record Scene(int program, int target, int depth, Matrix4f projection) {}

    private static Scene setup(GlFixture fixture, int vertices, int width, int height) throws Exception {
        int program = fixture.program(resource(ROOT + ".vsh"), resource(ROOT + ".fsh"));
        GL20.glUseProgram(program);
        GL15.glBindBuffer(GL15.GL_ARRAY_BUFFER, vertices);
        GL15.glBufferData(GL15.GL_ARRAY_BUFFER, new float[]{0, 0, 0, 2, 0, 0, 0, 2, 0}, GL15.GL_STATIC_DRAW);
        int position = GL20.glGetAttribLocation(program, "Position");
        GL20.glEnableVertexAttribArray(position);
        GL20.glVertexAttribPointer(position, 3, GL11.GL_FLOAT, false, 0, 0L);
        Matrix4f projection = new Matrix4f().perspective((float) Math.toRadians(60), (float) width / height, .1f, 100);
        GL20.glUniformMatrix4fv(GL20.glGetUniformLocation(program, "InverseViewProjection"), false,
                new Matrix4f(projection).invert().get(new float[16]));
        float[] color = new float[width * height * 4];
        Arrays.fill(color, .12f);
        for (int pixel = 0; pixel < width * height; pixel++) color[pixel * 4 + 3] = .75f;
        int scene = fixture.texture(GL30.GL_RGBA32F, GL11.GL_RGBA, width, height, color);
        int result = fixture.texture(GL30.GL_RGBA32F, GL11.GL_RGBA, width, height, null);
        int target = fixture.framebuffer(result, 0);
        int depth = depth(fixture, projection, 6, width, height);
        bindTexture(0, scene);
        integer(program, "SceneSampler", 0);
        integer(program, "DepthSampler", 1);
        integer(program, "LightSampler", 8);
        return new Scene(program, target, depth, projection);
    }

    static void run(Path output) throws Exception {
        int vertices = GL15.glGenBuffers();
        try (GlFixture fixture = new GlFixture();
             TBOBuffer lights = new TBOBuffer(() -> 8, LightBuffer.BYTES_PER_LIGHT * 64L, GL15.GL_DYNAMIC_DRAW)) {
            Scene scene = setup(fixture, vertices, WIDTH, HEIGHT);
            int program = scene.program;
            int target = scene.target;
            int depth = scene.depth;
            Matrix4f projection = scene.projection;
            float[] baseline = draw(program, lights, target, depth);
            expect(center(baseline, 0), .12, 1e-5, "No-light scene color");
            expect(center(baseline, 3), .75, 1e-6, "Scene alpha");
            LightSource point = LightSource.point(0, 0, -4).temperature(2700).intensity(16).range(8).build();
            float[] warm = draw(program, lights, target, depth, point);
            require(center(warm, 0) > center(warm, 2) + .04, "Warm point light has no warm tint");
            require(center(warm, 0) > warm[(HEIGHT / 2 * WIDTH + 8) * 4], "Point falloff is missing");
            image(output.resolve("world-light-point-warm.png"), WIDTH, HEIGHT, warm);
            float[] cool = draw(program, lights, target, depth, point.toBuilder().temperature(12000).build());
            require(center(cool, 2) > center(cool, 0), "Cool point light has no cool tint");
            image(output.resolve("world-light-point-cool.png"), WIDTH, HEIGHT, cool);
            float[] stronger = draw(program, lights, target, depth, point.toBuilder().intensity(32).build());
            require(center(stronger, 0) > center(warm, 0), "Intensity has no effect");
            image(output.resolve("world-light-point-strong.png"), WIDTH, HEIGHT, stronger);
            identical(baseline, draw(program, lights, target, depth, point.toBuilder().intensity(0).build()), "Disabled light");
            identical(baseline, draw(program, lights, target, depth, point.toBuilder().range(1).build()), "Range cutoff");
            LightSource[] overlapping = new LightSource[32];
            Arrays.fill(overlapping, point);
            overlapping[0] = point.toBuilder().intensity(0).build();
            float[] generic = draw(program, lights, target, depth, overlapping);
            integer(program, "PointLightsOnly", 1);
            identical(generic, draw(program, lights, target, depth, overlapping), "Direct point-light path");
            identical(baseline, draw(program, lights, target, depth(fixture, projection, 100), overlapping),
                    "Points must not illuminate sky pixels");
            integer(program, "PointLightsOnly", 0);
            LightSource panel = LightSource.area(0, 0, -4, 3, 1).temperature(4500).intensity(12).range(8).build();
            identical(baseline, draw(program, lights, target, depth, panel), "Back of one-sided panel");
            float[] area = draw(program, lights, target, depth, panel.toBuilder().rotation(180, 0).build());
            require(center(area, 0) > .2, "Front of area light is dark");
            identical(area, draw(program, lights, target, depth, panel.toBuilder().twoSided(true).build()), "Two-sided panel");
            image(output.resolve("world-light-area.png"), WIDTH, HEIGHT, area);
            LightSource volume = LightSource.volumetric(0, 0, -4).range(2).intensity(60).temperature(7500).medium(.5f, .25f).build();
            float[] fog = draw(program, lights, target, depth, volume);
            require(center(fog, 2) > .16, "Volumetric scattering is missing");
            image(output.resolve("world-light-volume.png"), WIDTH, HEIGHT, fog);
            identical(baseline, draw(program, lights, target, depth(fixture, projection, 1), volume), "Foreground depth did not occlude volume");
            identical(baseline, draw(program, lights, target, depth, volume.toBuilder().position(0, 0, -10).build()), "Volume behind wall");
            float[] skyFog = draw(program, lights, target, depth(fixture, projection, 100), volume);
            require(center(skyFog, 2) > .16, "Sky rays lost volume");
            // A blocker between the old cone rim and the widened beam must still shadow the rim.
            // The spot faces the wall from z = -5.75 with a 45-degree outer slope and a 1-block
            // aperture, so the virtual apex sits one block behind the emitter and the wall
            // receiver behind screen pixel (114, 64) projects to atlas quadrant (0, 0) texels
            // (5..6, 30..31) at apex-relative depth 1.25.
            LightSource beam = LightSource.spot(0, 0, -5.75).rotation(180, 0).cone(25, 45)
                    .baseRadius(1).intensity(20).range(8).medium(0, 0).build();
            bindTexture(2, blocker(fixture, 0));
            integer(program, "SolidShadow", 2);
            bindTexture(3, blocker(fixture, 0));
            integer(program, "FirstShadow", 3);
            bindTexture(4, blocker(fixture, 0));
            integer(program, "SecondShadow", 4);
            GL20.glUniform4i(GL20.glGetUniformLocation(program, "ShadowLights"), 0, -1, -1, -1);
            float[] unblocked = draw(program, lights, target, depth, beam);
            require(pixel(unblocked, 114, 64) > pixel(baseline, 114, 64) + .01,
                    "Widened beam does not reach the outer rim");
            bindTexture(2, blocker(fixture, 1.1f));
            float[] blocked = draw(program, lights, target, depth, beam);
            require(pixel(unblocked, 114, 64) - pixel(blocked, 114, 64) > .02,
                    "Outer-rim blocker is missing from the shadow atlas");
            expect(pixel(blocked, 114, 64), pixel(baseline, 114, 64), 1e-4, "Blocked rim still receives light");
            image(output.resolve("world-light-aperture.png"), WIDTH, HEIGHT, unblocked);
            image(output.resolve("world-light-aperture-shadow.png"), WIDTH, HEIGHT, blocked);
            GL20.glUniform4i(GL20.glGetUniformLocation(program, "ShadowLights"), -1, -1, -1, -1);
            float[] combined = draw(program, lights, target, depth, point, panel.toBuilder().rotation(180, 0).build(), volume);
            image(output.resolve("world-light-combined.png"), WIDTH, HEIGHT, combined);
            float[] reversed = draw(program, lights, target, depth, volume, panel.toBuilder().rotation(180, 0).build(), point);
            identical(combined, reversed, "Light insertion order changed output");
            identical(baseline, draw(program, lights, target, depth), "Light removal did not restore scene");
            LightSource smallVolume = volume.toBuilder().position(0, 0, -5.75).range(.45f).build();
            float[] single = draw(program, lights, target, depth, smallVolume);
            require(center(single, 2) > .13, "Single local volume did not illuminate the surface");
            identical(single, drawTiled(program, lights, target, depth, projection, smallVolume),
                    "A single tiled volume lost pixels");
            LightSource[] local = grid(16, .9f, POINT, PANEL, VOLUME);
            float[] reference = draw(program, lights, target, depth, local);
            require(!Arrays.equals(reference, baseline), "Local lights did not illuminate the test scene");
            float[] tiled = drawTiled(program, lights, target, depth, projection, local);
            identical(reference, tiled, "Tiled list omitted or reordered lighting");
            local = grid(16, .9f, POINT);
            local[3] = local[3].toBuilder().intensity(0).build();
            float[] points = draw(program, lights, target, depth, local);
            integer(program, "PointLightsOnly", 1);
            identical(points, drawTiled(program, lights, target, depth, projection, local),
                    "Tiled point lights differ from the direct reference");
            identical(baseline, drawTiled(program, lights, target, depth(fixture, projection, 100), projection, local),
                    "Tiled point lights must not illuminate the sky");
            integer(program, "PointLightsOnly", 0);
            LightSource strip = PANEL.toBuilder().size(2.4f, .2f).rotation(37, -15).build();
            LightSource[] strips = grid(16, .52f, strip);
            float[] panels = draw(program, lights, target, depth, strips);
            require(!Arrays.equals(panels, baseline), "Tilted panels did not light the surface");
            identical(panels, drawTiled(program, lights, target, depth, projection, strips),
                    "Tiled list clipped tilted panels");
            noError("world lights");
        } finally {
            GL15.glDeleteBuffers(vertices);
        }
    }

    private static LightSource[] grid(int count, float range, LightSource... pattern) {
        LightSource[] sources = new LightSource[count];
        for (int i = 0; i < count; i++) {
            double x = count == 1 ? 0 : (i % 4 - 1.5) * 2.4;
            double y = count == 1 ? 0 : (i / 4 % 4 - 1.5) * 1.5;
            double z = -5.75 + .05 * (i / 16);
            sources[i] = pattern[i % pattern.length].toBuilder().position(x, y, z).range(range).intensity(12).build();
        }
        return sources;
    }

    static Map<String, Object> benchmark(StandaloneRenderHarness.Options options) throws Exception {
        Map<String, LightSource[]> cases = new LinkedHashMap<>();
        cases.put("point-4", grid(4, .9f, POINT));
        cases.put("point-16", grid(16, .9f, POINT));
        cases.put("point-64", grid(64, 1.4f, POINT));
        cases.put("panel-4", grid(4, .9f, PANEL));
        cases.put("panel-16", grid(16, .9f, PANEL));
        cases.put("panel-strips", grid(16, .52f, PANEL.toBuilder().size(2.4f, .2f).build()));
        cases.put("panel-dense", grid(16, 8, PANEL));
        cases.put("volume-1", grid(1, .9f, VOLUME));
        cases.put("volume-16", grid(16, .9f, VOLUME));
        cases.put("mixed", grid(16, .9f, POINT, PANEL, VOLUME));

        Map<String, Object> results = new LinkedHashMap<>();
        int width = options.width();
        int height = options.height();
        int vertices = GL15.glGenBuffers();
        try (GlFixture fixture = new GlFixture();
             TBOBuffer lights = new TBOBuffer(() -> 8, 1L << 20, GL15.GL_DYNAMIC_DRAW)) {
            Scene scene = setup(fixture, vertices, width, height);
            for (Map.Entry<String, LightSource[]> entry : cases.entrySet()) {
                LightSource[] sources = entry.getValue();
                boolean pointsOnly = true;
                for (LightSource light : sources) {
                    if (light.type() != LightSource.Type.POINT) pointsOnly = false;
                }
                integer(scene.program, "PointLightsOnly", pointsOnly ? 1 : 0);
                int tileBytes = bindLights(scene.program, lights, scene.target, scene.depth, scene.projection,
                        width, height, sources);
                try {
                    double[] times = GlFixture.measureDraws(options.warmup(), options.frames());
                    Arrays.sort(times);
                    results.put(entry.getKey(), Map.of("gpuP50Ms", times[times.length / 2],
                            "gpuP95Ms", times[(int) Math.ceil(times.length * .95) - 1],
                            "frames", times.length, "warmup", options.warmup(), "lights", sources.length,
                            "tileBytes", tileBytes, "lastFrameSha256", frameHash(width, height)));
                } finally {
                    lights.unbind();
                }
            }
        } finally {
            GL15.glDeleteBuffers(vertices);
        }
        return Map.of("type", "world-lights", "width", width, "height", height, "scenarios", results,
                "measurement", "GL_TIME_ELAPSED for full-resolution lighting draws, excluding upload and readback");
    }

    private static int depth(GlFixture fixture, Matrix4f projection, float distance) {
        return depth(fixture, projection, distance, WIDTH, HEIGHT);
    }

    private static int depth(GlFixture fixture, Matrix4f projection, float distance, int width, int height) {
        float value = projection.transformProject(new Vector3f(0, 0, -distance)).z * .5f + .5f;
        float[] pixels = new float[width * height];
        Arrays.fill(pixels, value);
        return fixture.texture(GL30.GL_DEPTH_COMPONENT32F, GL11.GL_DEPTH_COMPONENT, width, height, pixels);
    }

    private static float[] draw(int program, TBOBuffer buffer, int target, int depth, LightSource... sources) {
        return drawTiled(program, buffer, target, depth, null, sources);
    }

    private static float[] drawTiled(int program, TBOBuffer buffer, int target, int depth,
                                     Matrix4f clip, LightSource... sources) {
        int tileBytes = bindLights(program, buffer, target, depth, clip, WIDTH, HEIGHT, sources);
        try {
            if (clip != null) require(tileBytes > 0, "Sparse fixture did not activate light tiles");
            GlFixture.draw();
        } finally {
            buffer.unbind();
        }
        float[] pixels = read(WIDTH, HEIGHT, GL11.GL_RGBA, 4);
        for (float value : pixels) require(Float.isFinite(value), "Non-finite lighting output");
        return pixels;
    }

    private static int bindLights(int program, TBOBuffer buffer, int target, int depth, Matrix4f clip,
                                  int width, int height, LightSource[] sources) {
        int suffix = 0;
        ByteBuffer data = MemoryUtil.memAlloc((int) buffer.getSize());
        try {
            for (LightSource source : sources) LightBuffer.write(data, source, 0, 0, 0);
            if (clip != null) {
                LightTiles tiles = new LightTiles();
                suffix = tiles.prepare(data, sources.length, clip, width, height, data.capacity() / 16);
                if (suffix > 0) {
                    int start = data.position();
                    tiles.append(data, sources.length);
                    require(data.position() == start + suffix, "Invalid tile buffer size");
                }
            }
            data.flip();
            if (data.hasRemaining()) buffer.updateAll(data);
        } finally {
            MemoryUtil.memFree(data);
        }
        GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, target);
        GL11.glViewport(0, 0, width, height);
        GL11.glDisable(GL11.GL_DEPTH_TEST);
        GL11.glDisable(GL11.GL_BLEND);
        GL11.glDisable(GL11.GL_CULL_FACE);
        GL11.glDisable(GL11.GL_SCISSOR_TEST);
        GL11.glColorMask(true, true, true, true);
        bindTexture(1, depth);
        integer(program, "TileSize", suffix == 0 ? 0 : LightTiles.TILE_SIZE);
        integer(program, "LightCount", sources.length);
        buffer.bind(8);
        return suffix;
    }

    private static float center(float[] pixels, int channel) {
        return pixels[(HEIGHT / 2 * WIDTH + WIDTH / 2) * 4 + channel];
    }

    private static float pixel(float[] pixels, int x, int y) {
        return pixels[(y * WIDTH + x) * 4];
    }

    /**
     * A 64x64 solid-shadow atlas with a small blocker patch over the widened-rim receiver's
     * taps in quadrant (0, 0). Each atlas quadrant is 32 texels; the receiver's bilinear taps
     * cover texels x in [1, 5], y in [13, 18]. The patch leaves texel column x 0 clear, so
     * pre-aperture clamping reads unshadowed texels while the aligned receiver projects
     * inside the patch. R holds apex-relative distance, zero elsewhere.
     */
    private static int blocker(GlFixture fixture, float depth) {
        float[] pixels = new float[64 * 64 * 4];
        if (depth > 0) {
            for (int y = 13; y <= 18; y++) {
                for (int x = 1; x <= 5; x++) pixels[(y * 64 + x) * 4] = depth;
            }
        }
        return fixture.texture(GL30.GL_RGBA32F, GL11.GL_RGBA, 64, 64, pixels);
    }

    private static void identical(float[] expected, float[] actual, String label) {
        for (int index = 0; index < expected.length; index++) expect(actual[index], expected[index], 1e-5, label);
    }

    private static void require(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }
}
