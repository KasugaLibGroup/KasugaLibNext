package cn.kycraft.lattice.rendering.models.uml.dynamic.ik.compat;

import java.util.*;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.IkAssetDefinition;
import cn.kycraft.lattice.rendering.models.uml.structure.skeleton.Bone;

/** Instance-skeleton bindings are kept outside the reusable, Bone-free definition. */
public record IkLegacyImport(IkAssetDefinition definition, Map<String, Bone> roleBindings) {
    public IkLegacyImport {
        Objects.requireNonNull(definition, "definition");
        roleBindings = Collections.unmodifiableMap(new LinkedHashMap<>(roleBindings));
        if (!roleBindings.keySet().equals(new HashSet<>(definition.roles())))
            throw new IllegalArgumentException("legacy role bindings must exactly match declared roles");
    }
}
