package cn.kycraft.lattice.registration.core;

/**
 * Identity key for one registration modification channel.
 *
 * <p>Channels are usually declared as {@code public static final ModifierType<T>} constants on
 * the registration class that owns them.</p>
 *
 * @param <T> the value type carried by this channel
 */
public class ModifierType<T> {
    /**
     * When {@code true}, a lookup initiated by the node that owns the modifier skips its own
     * modifiers and only consumes inherited ones. Scope channels use this to let children inherit
     * a resolved value without the owner resolving itself recursively.
     */
    public final boolean skipSelf;


    /** Creates a channel that includes the origin node's own modifiers. */
    public ModifierType() {
        this(false);
    }

    /**
     * Creates a channel.
     *
     * @param skipSelf whether lookups initiated at the owning node skip its own modifiers
     */
    public ModifierType(boolean skipSelf) {
        this.skipSelf = skipSelf;
    }
}
