package cn.kycraft.lattice.rendering.models.uml.typo.wavefont_obj;

import cn.kycraft.lattice.rendering.models.uml.loaders.serial.ContextData;
import cn.kycraft.lattice.rendering.models.uml.loaders.serial.SerialContext;
import cn.kycraft.lattice.rendering.models.uml.math.Transform;
import cn.kycraft.lattice.rendering.models.uml.math.binding.BoneBindingFunc;
import cn.kycraft.lattice.rendering.models.uml.structure.basic.BoneBinding;
import cn.kycraft.lattice.rendering.models.uml.structure.basic.Mesh;
import cn.kycraft.lattice.rendering.models.uml.structure.basic.Vertex;
import cn.kycraft.lattice.rendering.models.uml.structure.material.Material;
import cn.kycraft.lattice.rendering.models.uml.structure.skeleton.Bone;
import cn.kycraft.lattice.structure.Pair;
import lombok.Getter;
import lombok.Setter;
import org.joml.Vector2f;
import org.joml.Vector3f;

import java.util.*;

public class ObjContextData implements ContextData<ObjContextData> {

    @Getter
    private final String name;

    @Getter
    private final ArrayList<Vector3f> vertexPositions, vertexNormals;

    @Getter
    private final ArrayList<Vector2f> vertexUvs;

    @Getter
    private final ArrayList<ArrayList<ObjVertexBinding>> bindings;

    @Getter
    private final ArrayList<String> bindingMaterials;

    @Getter
    private String mtlName;

    @Getter
    @Setter
    private boolean smoothShading;

    @Getter
    private final boolean isGroup;

    public ObjContextData(String name, boolean isGroup) {
        this.name = name;
        vertexPositions = new ArrayList<>();
        vertexNormals = new ArrayList<>();
        vertexUvs = new ArrayList<>();
        this.bindings = new ArrayList<>();
        this.bindingMaterials = new ArrayList<>();
        mtlName = null;
        smoothShading = false;
        this.isGroup = isGroup;
    }

    public void v(Vector3f vertex) {
        vertexPositions.add(vertex);
    }

    public void vn(Vector3f normal) {
        vertexNormals.add(normal);
    }

    public void useMtl(String mtlName) {
        this.mtlName = mtlName;
    }

    public void vt(Vector2f uv) {
        vertexUvs.add(uv);
    }

    public void s(boolean smooth) {
        this.smoothShading = smooth;
    }

    public void f(ArrayList<ObjVertexBinding> vertexBindings) {
        if (vertexBindings.size() < 2) {
            throw new IllegalArgumentException("Face must have at least 2 vertices");
        }
        bindings.add(vertexBindings);
        bindingMaterials.add(mtlName);
    }

    @Override
    public void build(SerialContext<ObjContextData> context) {
    }

    public void buildVertexAndMesh(ObjModelLoader<?, ?, ?> loader, Bone bone) {
        String boneName = bone.getName();
        ArrayList<Pair<ObjVertexBinding, Pair<Integer, Integer>>>[] verticesAndMeshes = new ArrayList[loader.getObjVertexPositions().size()];
        Mesh[] meshes = new Mesh[bindings.size()];
        for (int i = 0; i < bindings.size(); i++) {
            ArrayList<ObjVertexBinding> faces = bindings.get(i);
            if (!hasValidVertexIndices(faces, verticesAndMeshes.length)) {
                continue;
            }
            String materialName = bindingMaterials.get(i);
            Vector3f faceNormal = calculateFaceNormal(faces, loader.getObjVertexPositions());
            meshes[i] = new Mesh(new Vertex[faces.size()], faceNormal, new Transform(),
                    new Material[]{loader.getMaterial(this, loader, materialName)},
                    loader.getMeshData(this, loader));
            int j = 0;
            for (ObjVertexBinding binding : faces) {
                int vIndex = binding.vertexIndex();
                ArrayList<Pair<ObjVertexBinding, Pair<Integer, Integer>>> m = verticesAndMeshes[vIndex];
                if (m == null) {
                    m = new ArrayList<>();
                    verticesAndMeshes[vIndex] = m;
                }
                m.add(Pair.of(binding, Pair.of(i, j)));
                j++;
            }
        }
        List<Vertex> vertices = new ArrayList<>();
        for (ArrayList<Pair<ObjVertexBinding, Pair<Integer, Integer>>> b : verticesAndMeshes) {
            if (b == null || b.isEmpty()) continue;
            Vector3f position = null;
            int i = 0;
            Vertex vertex = null;
            for (Pair<ObjVertexBinding, Pair<Integer, Integer>> pair : b) {
                ObjVertexBinding binding = pair.getFirst();
                Pair<Integer, Integer> p = pair.getSecond();
                Mesh mesh = meshes[p.getFirst()];
                if (position == null) {
                    position = loader.getObjVertexPositions().get(binding.vertexIndex());
                    vertex = new Vertex(
                            position, loader.getVertexData(this, loader, boneName)
                    );
                }
                mesh.getVertices()[p.getSecond()] = vertex;
                vertex.getNormals().put(mesh, mesh.getNormal());
                if (binding.textureIndex() >= 0 && binding.textureIndex() < loader.getObjVertexUvs().size()) {
                    vertex.addUV(mesh, mesh.getMaterials()[0], loader.getObjVertexUvs().get(binding.textureIndex()));
                }
                if (binding.normalIndex() >= 0 && binding.normalIndex() < loader.getObjVertexNormals().size()) {
                    Vector3f normal = loader.getObjVertexNormals().get(binding.normalIndex());
                    if (isUsableNormal(normal)) {
                        vertex.getNormals().put(mesh, new Vector3f(normal).normalize());
                    }
                }
            }
            vertex.setBinding(new BoneBinding(new Pair[]{Pair.of(bone, 1.0f)}, BoneBindingFunc.BDEF, null));

            vertices.add(vertex);
        }
        loader.getVertices().addAll(vertices);
        loader.getMeshes().addAll(Arrays.stream(meshes).filter(Objects::nonNull).toList());
    }

    private boolean hasValidVertexIndices(ArrayList<ObjVertexBinding> faces, int vertexCount) {
        for (ObjVertexBinding binding : faces) {
            if (binding.vertexIndex() < 0 || binding.vertexIndex() >= vertexCount) {
                return false;
            }
        }
        return true;
    }

    private static Vector3f calculateFaceNormal(
            List<ObjVertexBinding> face,
            List<Vector3f> positions
    ) {
        Vector3f origin = positions.get(face.getFirst().vertexIndex());
        Vector3f normal = new Vector3f();
        for (int i = 1; i + 1 < face.size(); i++) {
            Vector3f a = positions.get(face.get(i).vertexIndex());
            Vector3f b = positions.get(face.get(i + 1).vertexIndex());
            normal.add(new Vector3f(a).sub(origin).cross(new Vector3f(b).sub(origin)));
        }
        if (isUsableNormal(normal)) {
            return normal.normalize();
        }
        return new Vector3f(0f, 1f, 0f);
    }

    private static boolean isUsableNormal(Vector3f normal) {
        return normal != null
                && Float.isFinite(normal.x())
                && Float.isFinite(normal.y())
                && Float.isFinite(normal.z())
                && normal.lengthSquared() > 1e-12f;
    }
}
