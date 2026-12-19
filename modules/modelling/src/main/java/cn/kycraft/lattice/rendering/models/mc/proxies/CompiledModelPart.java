package cn.kycraft.lattice.rendering.models.mc.proxies;

import cn.kycraft.lattice.rendering.models.uml.math.Transform;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * One resolved geometry reference in a compiled group, independent of runtime motion.
 *
 * @param id part identifier within its group
 * @param model resource key used to resolve the model
 * @param modelName optional name of the model inside the resource
 * @param local transform relative to the group, copied during construction and on read
 */
public record CompiledModelPart(
        String id,
        ResourceLocation model,
        @Nullable String modelName,
        Transform local
) {

    /**
     * Validates the part identifier and snapshots its local transform.
     *
     * @throws IllegalArgumentException if the part identifier is missing or invalid
     * @throws NullPointerException if the model resource or transform is null
     */
    public CompiledModelPart {
        if (id == null || !id.matches("[a-z0-9_.-]+")) {
            throw new IllegalArgumentException("invalid model part id: " + id);
        }
        Objects.requireNonNull(model, "model");
        local = Objects.requireNonNull(local, "local").copy();
    }

    /**
     * Returns an independent copy of the transform relative to the group.
     *
     * @return mutable copy; editing it cannot change the compiled part
     */
    @Override
    public Transform local() {
        return local.copy();
    }

    /**
     * Creates a part reference with the compiled geometry and placement, without motion.
     *
     * @return model part ready for later runtime binding
     */
    public ModelPart toModelPart() {
        return new ModelPart(model, modelName, local, null);
    }

    /**
     * Creates a part reference with an explicit host-provided motion binding.
     *
     * @param motion non-null runtime motion binding
     * @return model part with the supplied motion
     * @throws NullPointerException if the motion is null
     */
    public ModelPart toModelPart(ModelPart.Motion motion) {
        return new ModelPart(model, modelName, local, Objects.requireNonNull(motion, "motion"));
    }
}
