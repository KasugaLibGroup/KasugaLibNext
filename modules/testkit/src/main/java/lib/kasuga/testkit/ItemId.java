package lib.kasuga.testkit;

import java.util.Objects;

/** Holds a stable namespaced item identifier without retaining an item stack. */
public record ItemId(String value) {
    /** Creates an item identifier from its namespaced string form. */
    public ItemId {
        Objects.requireNonNull(value, "value");
    }

    /** Returns the namespaced item identifier. */
    @Override
    public String value() {
        return value;
    }

    /** Converts a namespaced string into an item identifier. */
    public static ItemId of(String value) {
        throw new UnsupportedOperationException();
    }
}
