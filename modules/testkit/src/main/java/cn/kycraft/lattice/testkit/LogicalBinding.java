package cn.kycraft.lattice.testkit;

import java.util.Objects;

/** Stores an options key name whose current client binding is resolved per operation. */
public record LogicalBinding(String optionsKeyName) {
    /** Creates an immutable dynamic binding descriptor. */
    public LogicalBinding {
        Objects.requireNonNull(optionsKeyName, "optionsKeyName");
    }

    /** Returns the options key name resolved by each input operation. */
    @Override
    public String optionsKeyName() {
        return optionsKeyName;
    }
}
