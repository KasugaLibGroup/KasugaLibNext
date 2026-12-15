package cn.kycraft.lattice.testkit;

import java.util.Objects;

/** Selects entities by their stable registry type identifier. */
public record EntityQuery(String typeId) {
    /** Creates a query for all entities of the specified type. */
    public EntityQuery {
        Objects.requireNonNull(typeId, "typeId");
    }

    /** Returns the entity registry type identifier selected by this query. */
    @Override
    public String typeId() {
        return typeId;
    }
}
