package cn.kycraft.lattice.testkit;

import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/** Holds a stable identity and last-seen position for a queried world entity. */
public final class EntityRef {
    private final UUID uuid;
    private final String typeId;
    private final Vec3 lastSeenPos;
    private final Optional<String> tag;

    /** Creates a reference for testkit query results without exposing public construction. */
    EntityRef(UUID uuid, String typeId, Vec3 lastSeenPos, Optional<String> tag) {
        this.uuid = Objects.requireNonNull(uuid, "uuid");
        this.typeId = Objects.requireNonNull(typeId, "typeId");
        this.lastSeenPos = Objects.requireNonNull(lastSeenPos, "lastSeenPos");
        this.tag = Objects.requireNonNull(tag, "tag");
    }

    /** Returns the stable UUID used to resolve this reference on the target thread. */
    public UUID uuid() {
        return uuid;
    }

    /** Returns the entity registry type identifier. */
    public String typeId() {
        return typeId;
    }

    /** Returns the immutable position recorded when the reference was queried. */
    public Vec3 lastSeenPos() {
        return lastSeenPos;
    }

    /** Returns the optional matching entity tag. */
    public Optional<String> tag() {
        return tag;
    }
}
