package cn.kycraft.lattice.rendering.models.uml.dynamic.ik.compat;

import java.util.*;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.IkAssetDefinition;
import cn.kycraft.lattice.rendering.models.uml.structure.skeleton.Bone;

/** Instance-skeleton bindings are kept outside the reusable, Bone-free definition. */
public record IkLegacyImport(IkAssetDefinition definition, Map<String, Bone> roleBindings) {
    /**
     * Creates an import result with an unmodifiable copy of the role map; bone identities are retained.
     *
     * @param definition reusable canonical definition with no instance bone references
     * @param roleBindings instance map whose keys exactly match the roles in the definition
     * @throws NullPointerException if either argument is null
     * @throws IllegalArgumentException if the supplied role keys do not exactly match the definition
     */
    public IkLegacyImport {
        Objects.requireNonNull(definition, "definition");
        roleBindings = Collections.unmodifiableMap(new LinkedHashMap<>(roleBindings));
        if (!roleBindings.keySet().equals(new HashSet<>(definition.roles())))
            throw new IllegalArgumentException("legacy role bindings must exactly match declared roles");
    }
}
