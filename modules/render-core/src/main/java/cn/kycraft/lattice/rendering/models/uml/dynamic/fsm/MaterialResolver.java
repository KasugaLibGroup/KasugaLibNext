package cn.kycraft.lattice.rendering.models.uml.dynamic.fsm;

import com.mojang.logging.LogUtils;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ModelInstance;
import cn.kycraft.lattice.rendering.models.uml.structure.material.Material;
import cn.kycraft.lattice.rendering.models.uml.structure.material.MaterialSetInstance;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

/**
 * Resolves a frame target's material ref to a concrete {@link Material}. {@link Material} has no name
 * field, so the default resolves integer refs and direct Material references; owners with named materials supply a custom resolver.
 */
@FunctionalInterface
public interface MaterialResolver {

    /** Logger used by the default resolver for unresolved references. */
    Logger LOGGER = LogUtils.getLogger();

    /**
     * Resolves a frame's material reference for the receiving model.
     *
     * @param ref key recorded by the animation or pose
     * @return matching material, or null to skip this frame command
     */
    @Nullable Material resolve(Object ref);

    /**
     * Creates the default material resolver using the instance's current material set.
     *
     * <p>Accepts a material already in that set, an in-range {@link Number#intValue()
     * numeric index}, or a key whose string representation is an in-range decimal index.
     * Named materials require a custom resolver.
     *
     * @param model instance whose current material set should be used
     * @return resolver for the captured material set; unresolved keys return null
     */
    static MaterialResolver forInstance(ModelInstance model) {
        MaterialSetInstance set = model.getMaterialInstance();
        final Material[] materials = set != null ? set.getMaterials().getMaterials() : new Material[0];
        return ref -> {
            if (ref == null) {
                return null;
            }
            if (ref instanceof Material material && set != null && set.containsMaterial(material)) return material;
            if (ref instanceof Number n) {
                int i = n.intValue();
                if (i >= 0 && i < materials.length) {
                    return materials[i];
                }
            }
            try {
                int i = Integer.parseInt(String.valueOf(ref));
                if (i >= 0 && i < materials.length) {
                    return materials[i];
                }
            } catch (NumberFormatException ignored) {
            }
            // debug (not warn): named materials legitimately fall through to a host-supplied custom resolver
            LOGGER.debug("FSM material ref '{}' not numeric / not resolved; returning null", ref);
            return null;
        };
    }
}
