package cn.kycraft.lattice.rendering.models.mc.backend;

import cn.kycraft.lattice.rendering.models.mc.backend.transform.BoneTransformTBO;
import cn.kycraft.lattice.rendering.models.uml.backend.gpu.GpuUploadRing;
import cn.kycraft.lattice.rendering.models.uml.backend.gpu.TextureUploadRing;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ModelInstance;
import cn.kycraft.lattice.rendering.models.uml.math.Transform;
import cn.kycraft.lattice.rendering.models.uml.math.binding.BoneBindingFunc;
import cn.kycraft.lattice.rendering.models.uml.structure.Model;
import cn.kycraft.lattice.rendering.models.uml.structure.basic.BoneBinding;
import cn.kycraft.lattice.rendering.models.uml.structure.basic.Mesh;
import cn.kycraft.lattice.rendering.models.uml.structure.basic.Vertex;
import cn.kycraft.lattice.rendering.models.uml.structure.material.Material;
import cn.kycraft.lattice.rendering.models.uml.structure.material.MaterialSet;
import cn.kycraft.lattice.rendering.models.uml.structure.material.Sprite;
import cn.kycraft.lattice.rendering.models.uml.structure.material.SpriteSet;
import cn.kycraft.lattice.rendering.models.uml.structure.material.Texture;
import cn.kycraft.lattice.rendering.models.uml.structure.skeleton.Anchor;
import cn.kycraft.lattice.rendering.models.uml.structure.skeleton.Bone;
import cn.kycraft.lattice.rendering.models.uml.structure.skeleton.Skeleton;
import cn.kycraft.lattice.rendering.models.uml.util.MeshMode;
import cn.kycraft.lattice.structure.Pair;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.blaze3d.vertex.VertexFormatElement;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Vector2f;
import org.joml.Vector3f;
import org.joml.Vector4f;
import org.lwjgl.opengl.*;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.BitSet;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;

import static cn.kycraft.lattice.rendering.models.mc.backend.GlFixture.*;

/** Render the same tiled surface with changing per-draw lighting, with and without redundant UV writes. */
final class ModelLightingBenchmark {
    private static final int SIZE = 128;
    // An odd number samples all 16 lightmap columns and both alpha states at the readback boundary.
    private static final int BATCH = 17;

    private enum Scenario { LIGHT, OVERLAY, MIXED, REPLAY, FALLBACK, STATIC, ALPHA }

    private final int program;
    private final int lightLocation;
    private final int overlayLocation;

    private ModelLightingBenchmark(GlFixture gl) throws Exception {
        program = gl.program(vertexSource("/assets/lattice/shaders/core/lattice_main.vsh"), mainFragment());
        lightLocation = GL20.glGetUniformLocation(program, "ksg_PackedLight");
        overlayLocation = GL20.glGetUniformLocation(program, "ksg_PackedOverlay");
        if (lightLocation < 0 || overlayLocation < 0
                || GL20.glGetAttribLocation(program, "UV1") >= 0 || GL20.glGetAttribLocation(program, "UV2") >= 0)
            throw new AssertionError("Test requires uniform lighting");
        float[] light = new float[16 * 16 * 4];
        float[] overlay = new float[light.length];
        for (int i = 0; i < 256; i++) {
            light[4 * i] = (i % 16 + 1) / 16f;
            light[4 * i + 1] = (i / 16 + 1) / 16f;
            light[4 * i + 2] = .75f;
            light[4 * i + 3] = 1;
            overlay[4 * i + 2] = i / 256f;
            overlay[4 * i + 3] = .5f;
        }
        int albedo = gl.texture(GL30.GL_RGBA32F, GL11.GL_RGBA, 1, 1, new float[]{1, 1, 1, 1});
        int lightTexture = gl.texture(GL30.GL_RGBA32F, GL11.GL_RGBA, 16, 16, light);
        int overlayTexture = gl.texture(GL30.GL_RGBA32F, GL11.GL_RGBA, 16, 16, overlay);
        gl.framebuffer(gl.texture(GL30.GL_RGBA32F, GL11.GL_RGBA, SIZE, SIZE, null), 0);
        GL11.glViewport(0, 0, SIZE, SIZE);
        bindTexture(0, albedo);
        bindTexture(1, overlayTexture);
        bindTexture(2, lightTexture);
        bindTexture(3, albedo);
        bindTexture(4, albedo);
        GL20.glUseProgram(program);
        VanillaBlockLightingRegression.uniforms(program, 1, false, new Matrix4f(), new Matrix3f(), true);
        integer(program, "ksg_AlphaMode", 2);
    }

    @SuppressWarnings("unchecked")
    private static ModelInstance grid(int side) {
        Bone root = new Bone("root", new Transform(), null);
        root.setChildren(new Bone[0]);
        Bone[] bones = {root};
        Skeleton skeleton = new Skeleton(bones, root, new Anchor[0], null, new Transform());
        Material material = new Material(new Texture[0], null);
        Sprite sprite = new Sprite(null, new Vector2f(), new Vector2f(1, 0), new Vector2f(1, 1),
                new Vector2f(0, 1), new Vector4f(1, 1, 1, .5f), null, null, null);
        material.addSprite(new SpriteSet(null, sprite));
        Mesh[] meshes = new Mesh[side * side * 2];
        Vertex[] vertices = new Vertex[meshes.length * 3];
        BoneBinding binding = new BoneBinding(new Pair[]{Pair.of(root, 1f)}, BoneBindingFunc.BDEF, null);
        int[] dx = {0, 1, 1, 0, 1, 0}, dy = {0, 0, 1, 0, 1, 1};
        for (int i = 0; i < meshes.length; i++) {
            Vertex[] triangle = new Vertex[3];
            for (int j = 0; j < 3; j++) {
                int corner = i % 2 * 3 + j;
                float x = 2f * (i / 2 % side + dx[corner]) / side - 1;
                float y = 2f * (i / 2 / side + dy[corner]) / side - 1;
                Vertex vertex = new Vertex(new Vector3f(x, y, -.5f), null);
                vertex.setBinding(binding);
                triangle[j] = vertex;
                vertices[i * 3 + j] = vertex;
            }
            Mesh mesh = new Mesh(triangle, new Vector3f(0, 0, 1), new Transform(), new Material[]{material}, null);
            for (Vertex vertex : triangle) {
                vertex.addUV(mesh, material, new Vector2f(vertex.getPosition().x, vertex.getPosition().y));
            }
            meshes[i] = mesh;
        }
        Model model = new Model(vertices, meshes, bones, skeleton, new MaterialSet(List.of(), List.of(material)),
                MeshMode.TRIANGLES, null, null);
        ModelInstance instance = new ModelInstance(model, null, null, null, null, null);
        instance.update();
        return instance;
    }

    private int vertexArray(int buffer) {
        int array = GL30.glGenVertexArrays();
        GL30.glBindVertexArray(array);
        GL15.glBindBuffer(GL15.GL_ARRAY_BUFFER, buffer);
        VertexFormat format = RenderState.UML_VERTEX_FORMAT;
        for (VertexFormatElement element : format.getElements()) {
            int location = GL20.glGetAttribLocation(program, format.getElementName(element));
            if (location < 0) continue;
            GL20.glEnableVertexAttribArray(location);
            int stride = format.getVertexSize(), offset = format.getOffset(element);
            if (element == RenderState.BONE_BINDING_TYPE || element == VertexFormatElement.UV1
                    || element == VertexFormatElement.UV2) {
                GL30.glVertexAttribIPointer(location, element.count(), element.type().glType(), stride, offset);
            } else {
                boolean normalized = element == VertexFormatElement.NORMAL || element == VertexFormatElement.COLOR;
                GL20.glVertexAttribPointer(location, element.count(), element.type().glType(), normalized, stride, offset);
            }
        }
        return array;
    }

    static Map<String, Object> benchmark(StandaloneRenderHarness.Options options) throws Exception {
        Map<String, Object> scenarios = new LinkedHashMap<>();
        try (GlFixture gl = new GlFixture()) {
            ModelLightingBenchmark benchmark = new ModelLightingBenchmark(gl);
            for (int side : new int[]{4, 32}) {
                try (ModelInstance model = grid(side)) {
                    for (Scenario scenario : Scenario.values()) {
                        String name = (side * side * 6) + "/" + scenario.name().toLowerCase(Locale.ROOT);
                        Result packed = benchmark.measure(model, scenario, false, options);
                        Result uniforms = benchmark.measure(model, scenario, true, options);
                        if (!packed.frameHashesSha256.equals(uniforms.frameHashesSha256)) {
                            throw new AssertionError("Lighting changed the framebuffer in " + name);
                        }
                        scenarios.put(name, Map.of("packed", packed, "uniforms", uniforms));
                    }
                }
            }
        }
        return Map.of("type", "model-lighting", "width", SIZE, "height", SIZE, "updatesPerSample", BATCH,
                "samples", options.frames(), "warmup", options.warmup(), "scenarios", scenarios,
                "measurement", "Mean microseconds per update in a batch, before and after glFinish. Readback excluded.");
    }

    private record Result(double submitP50Us, double submitP95Us, double completeP50Us, double completeP95Us,
                          long vertexUploads, long vertexBytes, long busyOrphans, String frameHashesSha256) {}

    private Result measure(ModelInstance model, Scenario scenario, boolean defer,
                           StandaloneRenderHarness.Options options) throws Exception {
        VertexFormat format = RenderState.UML_VERTEX_FORMAT;
        Map<Integer, Integer> arrays = new HashMap<>();
        Function<Integer, Integer> createArray = this::vertexArray;
        try (FlatModelData data = new FlatModelData(model, format.getVertexSize(), FlatModelData.genVertexFormat(format),
                     null, 1, true, false, 0, 0);
             BoneTransformTBO palette = new BoneTransformTBO(model.getSkeletonInstance());
             TextureUploadRing bones = new TextureUploadRing();
             GpuUploadRing ring = new GpuUploadRing()) {
            GL13.glActiveTexture(GL13.GL_TEXTURE6);
            GL11.glBindTexture(GL31.GL_TEXTURE_BUFFER, bones.upload(palette.getUploadCache()));
            data.updateModel(false);
            data.getDirtyVertices().clear();
            int stride = data.getVertexSize();
            int vertices = data.getVertexCount();
            ring.upload(data.getBuffer(), null, stride, 64, true);
            int frame = 0;
            int draws = scenario == Scenario.REPLAY ? 3 : 1;
            double[] submit = new double[options.frames()];
            double[] complete = new double[options.frames()];
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            GpuUploadRing.Stats initial = ring.stats();
            GL11.glFinish();
            for (int round = -options.warmup(); round < options.frames(); round++) {
                if (round == 0) initial = ring.stats();
                long start = System.nanoTime();
                for (int i = 0; i < BATCH; i++) {
                    frame++;
                    update(data, scenario, frame, defer);
                    BitSet dirty = data.getDirtyVertices();
                    if (!dirty.isEmpty()) {
                        boolean full = dirty.cardinality() * 4 >= vertices * 3;
                        ring.upload(data.getBuffer().duplicate().clear(), dirty, stride, 64, full);
                        dirty.clear();
                    }
                    int array = arrays.computeIfAbsent(ring.bufferId(), createArray);
                    for (int pass = 0; pass < draws; pass++) draw(data, array, ring, bones);
                }
                long submitted = System.nanoTime();
                GL11.glFinish();
                long finished = System.nanoTime();
                noError("model lighting");
                checkPixel(data, data.isReadAlpha());
                digest.update(frameHash(SIZE, SIZE).getBytes(StandardCharsets.US_ASCII));
                if (round >= 0) {
                    submit[round] = (submitted - start) / 1000.0 / BATCH;
                    complete[round] = (finished - start) / 1000.0 / BATCH;
                }
            }
            GpuUploadRing.Stats stats = ring.stats();
            long uploads = stats.uploads() - initial.uploads();
            long bytes = stats.bytesUploaded() - initial.bytesUploaded();
            long expected = expectedUploads(scenario, defer, options);
            if (uploads != expected || bytes != expected * vertices * stride) {
                throw new AssertionError(scenario + " defer=" + defer + " expected " + expected
                        + " full vertex uploads, got " + uploads + " uploads and " + bytes + " bytes");
            }
            Arrays.sort(submit);
            Arrays.sort(complete);
            int p50 = submit.length / 2;
            int p95 = (int) Math.ceil(submit.length * .95) - 1;
            return new Result(submit[p50], submit[p95], complete[p50], complete[p95], uploads, bytes,
                    stats.busyOrphans() - initial.busyOrphans(), HexFormat.of().formatHex(digest.digest()));
        } finally {
            GL30.glBindVertexArray(0);
            for (int array : arrays.values()) GL30.glDeleteVertexArrays(array);
        }
    }

    private static void update(FlatModelData data, Scenario scenario, int frame, boolean defer) {
        if (scenario != Scenario.STATIC && scenario != Scenario.OVERLAY) {
            data.setLight(((frame & 15) << 4) | (((frame >>> 4) & 15) << 20));
        }
        if (scenario == Scenario.OVERLAY || scenario == Scenario.REPLAY) {
            data.setOverlay((frame & 15) | (((frame >>> 4) & 15) << 16));
        }
        if (scenario == Scenario.ALPHA || (scenario == Scenario.MIXED && frame % 8 == 0)) {
            data.setReadAlpha(!data.isReadAlpha());
        }
        // FALLBACK requests the vertex representation every eighth update, using the same shader for timing.
        boolean uniforms = defer && (scenario != Scenario.FALLBACK || frame % 8 != 0);
        data.updateForDraw(uniforms);
    }

    private void draw(FlatModelData data, int array, GpuUploadRing ring, TextureUploadRing bones) {
        GL20.glUniform2i(lightLocation, data.getLightmap() & 0xffff, data.getLightmap() >>> 16);
        GL20.glUniform2i(overlayLocation, data.getOverlay() & 0xffff, data.getOverlay() >>> 16);
        GL30.glBindVertexArray(array);
        GL11.glDrawArrays(GL11.GL_TRIANGLES, 0, data.getVertexCount());
        ring.markSubmitted();
        bones.markSubmitted();
    }

    private static long expectedUploads(Scenario scenario, boolean defer, StandaloneRenderHarness.Options options) {
        long updates = (long) options.frames() * BATCH;
        if (scenario == Scenario.STATIC) return 0;
        if (!defer || scenario == Scenario.ALPHA) return updates;
        if (scenario == Scenario.MIXED || scenario == Scenario.FALLBACK) {
            long warmup = (long) options.warmup() * BATCH;
            return (warmup + updates) / 8 - warmup / 8;
        }
        return 0;
    }

    private static void checkPixel(FlatModelData data, boolean alpha) {
        // Positive Z faces have shade 0.8, and the overlay retains half the lit albedo.
        float[] pixel = read(1, 1, GL11.GL_RGBA, 4);
        int light = data.getLightmap();
        int overlay = data.getOverlay();
        float red = .4f * (((light >> 4) & 15) + 1) / 16f;
        float green = .4f * ((light >>> 20) + 1) / 16f;
        float blue = .4f * .75f + .5f * ((overlay >>> 16) * 16 + (overlay & 15)) / 256f;
        expect(pixel[0], red, 1e-5, "block light");
        expect(pixel[1], green, 1e-5, "sky light");
        expect(pixel[2], blue, 1e-5, "overlay");
        expect(pixel[3], alpha ? 128f / 255 : 1, 1e-5, "alpha");
    }
}
