package cn.kycraft.lattice.rendering.models.uml.dynamic.physics.core;

import java.util.List;
import java.util.Objects;

/**
 * Solid geometry supplied for one cell of a static environment mesh.
 * @param solids ordered boxes belonging to the cell, copied on construction
 */
public record EnvironmentCell(List<EnvironmentBox> solids) {
    /**
     * Reusable cell with no solid geometry.
     */
    public static final EnvironmentCell EMPTY = new EnvironmentCell(List.of());

    /**
     * Snapshots the supplied box list without changing the box coordinates.
     * @throws NullPointerException if the list or an entry is null
     */
    public EnvironmentCell {
        solids = List.copyOf(Objects.requireNonNull(solids, "solids"));
    }
}
