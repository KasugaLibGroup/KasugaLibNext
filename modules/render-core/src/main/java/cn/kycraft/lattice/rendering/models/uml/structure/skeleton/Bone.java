package cn.kycraft.lattice.rendering.models.uml.structure.skeleton;

import cn.kycraft.lattice.rendering.models.uml.math.Transform;
import cn.kycraft.lattice.rendering.models.uml.structure.skeleton.data.BoneData;
import lombok.Getter;
import lombok.NonNull;
import lombok.Setter;
import org.jetbrains.annotations.Nullable;

@Getter
public class Bone {

    private final String name;

    @NonNull
    @Setter
    private Transform transform;

    @Nullable
    private final BoneData boneData;

    @Nullable
    @Setter
    private Bone parent;

    @Nullable
    @Setter
    private Bone[] children;

    @Getter
    @Setter
    private int index;

    /** Authored visibility, configured before creating the model. */
    @Setter
    private boolean visible = true;

    public Bone(String name, @NonNull Transform transform, @Nullable BoneData boneData) {
        this.name = name;
        this.boneData = boneData;
        this.transform = transform;
    }

    public boolean isVisibleInHierarchy() {
        for (Bone bone = this; bone != null; bone = bone.getParent()) {
            if (!bone.isVisible()) return false;
        }
        return true;
    }
}
