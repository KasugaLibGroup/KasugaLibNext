package cn.kycraft.lattice.rendering.models.mc.api;

import cn.kycraft.lattice.rendering.models.uml.dynamic.ModelInstance;
import cn.kycraft.lattice.rendering.models.uml.math.Transform;
import cn.kycraft.lattice.rendering.models.uml.structure.Model;
import cn.kycraft.lattice.rendering.models.uml.structure.basic.Mesh;
import cn.kycraft.lattice.rendering.models.uml.structure.basic.Vertex;
import cn.kycraft.lattice.rendering.models.uml.structure.material.Material;
import cn.kycraft.lattice.rendering.models.uml.structure.material.MaterialSet;
import cn.kycraft.lattice.rendering.models.uml.structure.material.MaterialSetInstance;
import cn.kycraft.lattice.rendering.models.uml.structure.material.Texture;
import cn.kycraft.lattice.rendering.models.uml.structure.skeleton.Anchor;
import cn.kycraft.lattice.rendering.models.uml.structure.skeleton.Bone;
import cn.kycraft.lattice.rendering.models.uml.structure.skeleton.Skeleton;
import cn.kycraft.lattice.rendering.models.uml.util.MeshMode;
import net.minecraft.resources.ResourceLocation;

/** Test-only mounted handle without touching the real model pipeline. */
public final class McModelHandleTestSupport {

    private McModelHandleTestSupport() {
    }

    public static McModelHandle custom(ResourceLocation modelLoc, ResourceLocation instanceLoc) {
        return McModelHandle.custom(
                modelLoc, null, instanceLoc, ignored -> minimalModel(), ignored -> null);
    }

    private static ModelInstance minimalModel() {
        Bone root = new Bone("root", new Transform(), null);
        Skeleton skeleton = new Skeleton(
                new Bone[]{root}, root, new Anchor[0], null, new Transform());
        Texture texture = new Texture("tex", 1f, 1f, null);
        Material material = new Material(new Texture[]{texture}, null);
        MaterialSet materialSet = new MaterialSet(texture, material);
        Model model = new Model(
                new Vertex[0], new Mesh[0], new Bone[]{root}, skeleton, materialSet,
                MeshMode.TRIANGLES, null, null);
        return new ModelInstance(
                model, null, null, null, new MaterialSetInstance(materialSet), null);
    }
}
