package cn.kycraft.lattice.rendering.models.uml.dynamic.morph.blender;

import cn.kycraft.lattice.rendering.models.uml.dynamic.morph.types.MorphType;
import cn.kycraft.lattice.rendering.models.uml.structure.basic.Vertex;

import java.util.Collection;
import java.util.Map;

public interface BlenderType<BlendedType> {

    BlendedType blend(BlendedType original, Map<? extends MorphType, Float[]> map, Collection<BlendedType> blended);
}
