package cn.kycraft.lattice.rendering.models.mc.proxies;

import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Immutable, resolved model-group structure shared by generic block and domain-specific adapters.
 *
 * <p>This is a compiled geometry description. Runtime handles, instances, playback state and
 * host-specific motion binding belong to later stages.
 *
 * @param id group identifier
 * @param yOffset vertical translation added by the block model adapter, in block units
 * @param parts nonempty ordered list of parts, with unique part IDs
 */
public record CompiledModelGroup(
        String id,
        float yOffset,
        List<CompiledModelPart> parts
) {

    /**
     * Checks the identifier, finite offset and unique ordered part IDs, then snapshots the part list.
     *
     * @throws IllegalArgumentException if the identifier or offset is invalid, the list is empty,
     *         or a part ID is repeated
     * @throws NullPointerException if the part list or an entry is null
     */
    public CompiledModelGroup {
        if (id == null || !id.matches("[a-z0-9_.:/-]+")) {
            throw new IllegalArgumentException("compiled model group id is invalid: " + id);
        }
        if (!Float.isFinite(yOffset)) {
            throw new IllegalArgumentException("compiled model group y_offset must be finite");
        }
        Objects.requireNonNull(parts, "parts");
        if (parts.isEmpty()) {
            throw new IllegalArgumentException("compiled model group must contain at least one part");
        }
        parts = List.copyOf(parts);
        Set<String> ids = new HashSet<>();
        for (CompiledModelPart part : parts) {
            if (!ids.add(part.id())) {
                throw new IllegalArgumentException(
                        "compiled model group " + id + " contains duplicate part id " + part.id());
            }
        }
    }

    /**
     * Creates a single-part group with part ID {@code body} and zero vertical offset.
     * Only geometry and local placement are retained, not the input part's motion.
     *
     * @param id identifier for the group
     * @param part model reference and local placement to retain
     * @return compiled group with one part
     */
    public static CompiledModelGroup single(String id, ModelPart part) {
        return new CompiledModelGroup(
                id,
                0f,
                List.of(new CompiledModelPart(
                        "body", part.model(), part.modelName(), part.local()))
        );
    }

    /**
     * Returns the stable ordered layout used to compare block-state variants.
     *
     * @return unmodifiable part ID list in compiled order
     */
    public List<String> partIds() {
        return parts.stream().map(CompiledModelPart::id).toList();
    }

    /**
     * Converts the compiled parts to model references without adding motion.
     *
     * @return unmodifiable list of converted parts in compiled order
     */
    public List<ModelPart> modelParts() {
        return parts.stream().map(CompiledModelPart::toModelPart).toList();
    }
}
