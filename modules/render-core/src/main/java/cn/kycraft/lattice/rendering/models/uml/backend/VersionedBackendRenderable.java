package cn.kycraft.lattice.rendering.models.uml.backend;

import cn.kycraft.lattice.rendering.models.uml.bridge.Bridge;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ModelInstance;

public interface VersionedBackendRenderable {

    void updateForVersion(ModelInstance modelInstance, Bridge<?> bridge);
}
