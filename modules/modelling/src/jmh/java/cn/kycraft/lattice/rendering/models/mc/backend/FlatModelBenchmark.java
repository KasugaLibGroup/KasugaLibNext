package cn.kycraft.lattice.rendering.models.mc.backend;

import cn.kycraft.lattice.rendering.models.mc.backend.transform.BoneTransformTBO;
import cn.kycraft.lattice.rendering.models.uml.backend.BonePalettePacker;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ModelInstance;
import cn.kycraft.lattice.rendering.models.uml.math.Transform;
import cn.kycraft.lattice.rendering.models.uml.math.binding.BoneBindingFunc;
import cn.kycraft.lattice.rendering.models.uml.structure.Model;
import cn.kycraft.lattice.rendering.models.uml.structure.basic.BoneBinding;
import cn.kycraft.lattice.rendering.models.uml.structure.basic.Mesh;
import cn.kycraft.lattice.rendering.models.uml.structure.basic.Vertex;
import cn.kycraft.lattice.rendering.models.uml.structure.material.*;
import cn.kycraft.lattice.rendering.models.uml.structure.skeleton.Anchor;
import cn.kycraft.lattice.rendering.models.uml.structure.skeleton.Bone;
import cn.kycraft.lattice.rendering.models.uml.structure.skeleton.Skeleton;
import cn.kycraft.lattice.rendering.models.uml.util.MeshMode;
import cn.kycraft.lattice.structure.Pair;
import org.joml.Vector2f;
import org.joml.Vector3f;
import org.openjdk.jmh.annotations.*;

import java.util.List;
import java.util.concurrent.TimeUnit;

/** CPU preparation of 2,048 triangles distributed evenly along a 64-bone chain. */
@State(Scope.Thread)
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.MICROSECONDS)
public class FlatModelBenchmark {
    private final Bone[] bones = new Bone[64];
    private final Transform odd = new Transform().translate(.125f, 0, 0);
    private final Transform even = new Transform().translate(-.125f, 0, 0);
    private ModelInstance instance;
    private FlatModelData data;
    private FlatModelData gpu;
    private BoneTransformTBO palette;
    private int step;

    @Setup
    @SuppressWarnings("unchecked")
    public void setup() {
        Bone parent = null;
        for (int i = 0; i < bones.length; i++) {
            Bone bone = new Bone("bone" + i, new Transform(), null);
            bones[i] = bone;
            bone.setParent(parent);
            if (parent != null) parent.setChildren(new Bone[]{bone});
            parent = bone;
        }
        bones[bones.length - 1].setChildren(new Bone[0]);
        Skeleton skeleton = new Skeleton(bones, bones[0], new Anchor[0], null, new Transform());
        Material material = new Material(new Texture[0], null);
        Sprite sprite = new Sprite(null, new Vector2f(), new Vector2f(1, 0), new Vector2f(1, 1),
                new Vector2f(0, 1), null, null, null, null);
        material.addSprite(new SpriteSet(null, sprite));
        Mesh[] meshes = new Mesh[2048];
        Vertex[] vertices = new Vertex[meshes.length * 3];
        for (int i = 0; i < meshes.length; i++) {
            Vertex[] triangle = new Vertex[3];
            BoneBinding binding = new BoneBinding(new Pair[]{Pair.of(bones[i / 32], 1f)}, BoneBindingFunc.BDEF, null);
            for (int j = 0; j < 3; j++) {
                Vertex vertex = new Vertex(new Vector3f(j == 1 ? 1 : 0, j == 2 ? 1 : 0, i), null);
                vertex.setBinding(binding);
                triangle[j] = vertex;
                vertices[i * 3 + j] = vertex;
            }
            Mesh mesh = new Mesh(triangle, new Vector3f(0, 0, 1), new Transform(), new Material[]{material}, null);
            meshes[i] = mesh;
            for (Vertex vertex : triangle) {
                vertex.getNormals().put(mesh, new Vector3f(0, 0, 1));
                vertex.addUV(mesh, material, new Vector2f(vertex.getPosition().x, vertex.getPosition().y));
            }
        }
        MaterialSet materials = new MaterialSet(List.of(), List.of(material));
        Model model = new Model(vertices, meshes, bones, skeleton, materials, MeshMode.TRIANGLES, null, null);
        instance = new ModelInstance(model, null, null, null, null, null);
        instance.update();
        palette = new BoneTransformTBO(instance.getSkeletonInstance());
        data = createData(true);
        data.updateModel(false);
        data.getDirtyVertices().clear();
        gpu = createData(false);
        gpu.updateModel(false);
        gpu.getDirtyVertices().clear();
    }

    private FlatModelData createData(boolean cpu) {
        return new FlatModelData(instance, RenderState.UML_VERTEX_FORMAT.getVertexSize(),
                FlatModelData.genVertexFormat(RenderState.UML_VERTEX_FORMAT), null, 1, true, cpu, 0, 0);
    }

    @Benchmark public int initialize() throws Exception {
        try (FlatModelData fresh = createData(true)) {
            return fresh.getBuffer().getInt(fresh.getPosOffset());
        }
    }

    @Benchmark public int initializeGpu() throws Exception {
        try (FlatModelData fresh = createData(false)) {
            return fresh.getBuffer().getInt(fresh.getPosOffset());
        }
    }

    // A packed consumer needs UVs. Instancing and uniform-only draws can leave them pending.
    @Benchmark public int packedLight() { return lighting(true, false); }
    @Benchmark public int lightAndAlpha() { return lighting(true, true); }
    @Benchmark public int deferredLight() { return lighting(false, false); }

    @Benchmark public int uniformLight() {
        gpu.setLight((++step & 1) != 0 ? 0x00f000f0 : 0x00400020);
        gpu.updateForDraw(true);
        gpu.getDirtyVertices().clear();
        return gpu.getLightmap();
    }

    private int lighting(boolean writePacked, boolean changeAlpha) {
        boolean oddFrame = (++step & 1) != 0;
        gpu.setLight(oddFrame ? 0x00f000f0 : 0x00400020);
        if (changeAlpha) gpu.setReadAlpha(!oddFrame);
        gpu.updateModel(false, writePacked);
        gpu.getDirtyVertices().clear();
        if (!writePacked) return gpu.getLightmap();
        int last = (gpu.getVertexCount() - 1) * gpu.getVertexSize();
        return gpu.getBuffer().getInt(last + gpu.getLightmapOffset());
    }

    @Benchmark public float stageLeaf() { return stage(63); }
    @Benchmark public float stageFull() { return stage(0); }

    private float stage(int index) {
        updatePose(index);
        palette.updateForVersion();
        return palette.getUploadCache().get(index * BonePalettePacker.FLOATS_PER_BONE + 3);
    }

    @Benchmark public float leaf() { return move(63); }
    @Benchmark public float subtree() { return move(48); }
    @Benchmark public float full() { return move(0); }

    private void updatePose(int index) {
        instance.getSkeletonInstance().transform(bones[index], (++step & 1) == 1 ? odd : even);
        instance.update();
    }

    private float move(int index) {
        updatePose(index);
        data.updateModel(false);
        data.getDirtyVertices().clear();
        return data.getBuffer().getFloat((data.getVertexCount() - 1) * data.getVertexSize() + data.getPosOffset());
    }

    @TearDown public void close() throws Exception {
        palette.close();
        gpu.close();
        data.close();
        instance.close();
    }
}
