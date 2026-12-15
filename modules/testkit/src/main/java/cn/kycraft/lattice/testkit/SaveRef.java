package cn.kycraft.lattice.testkit;

import java.util.Objects;

/** Holds an opaque reference to one isolated save copy. */
public final class SaveRef {
    private final String id;

    /** Creates a save reference for testkit-owned launch data. */
    SaveRef(String id) {
        this.id = Objects.requireNonNull(id, "id");
    }

    /** Returns the opaque stable identifier for this save copy. */
    public String id() {
        return id;
    }
}
