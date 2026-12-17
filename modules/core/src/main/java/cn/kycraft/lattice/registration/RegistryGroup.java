package cn.kycraft.lattice.registration;

import cn.kycraft.lattice.registration.core.IModifierConfigure;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * Composite registration node that groups entries and can contribute shared modifiers.
 *
 * <p>A group is itself a {@link Reg}, so groups can be nested to model namespaces, feature sets
 * or shared configuration. Setting a {@link BooleanSupplier} with {@link #dispatchWhen} skips
 * the group and its subtree for stages whose predicate is false, which is useful for
 * configuration-gated content.</p>
 */
public class RegistryGroup extends Reg<RegistryGroup, Void> implements Consumer<Reg<?, ?>>, IModifierConfigure<RegistryGroup> {
    public List<Function<Reg<?, ?>, Reg<?, ?>>> transformation = new ArrayList<>();
    private BooleanSupplier dispatchPredicate = () -> true;

    /**
     * Adds a structural transform used by generated registration code.
     *
     * @param function the transform to append
     * @return this group for chaining
     */
    public RegistryGroup transform(Function<Reg<?, ?>, Reg<?, ?>> function) {
        this.transformation.add(function);
        return self();
    }

    /** Attaches {@code reg} as a child of this group. */
    @Override
    public void accept(Reg<?, ?> reg) {
        reg.setParent(this);
    }

    /**
     * Gates stage dispatch for this group and all descendants.
     *
     * @param predicate evaluated on every dispatch; {@code false} skips the whole subtree
     * @return this group for chaining
     */
    public RegistryGroup dispatchWhen(BooleanSupplier predicate) {
        dispatchPredicate = Objects.requireNonNull(predicate, "predicate");
        return this;
    }

    /**
     * Evaluates the dispatch gate.
     *
     * @return {@code true} when this group should dispatch its subtree
     */
    public boolean isDispatchEnabled() {
        return dispatchPredicate.getAsBoolean();
    }

    @Override
    public void dispatchRegister(cn.kycraft.lattice.registration.core.RegisterContext<?> context) {
        if (isDispatchEnabled()) {
            super.dispatchRegister(context);
        }
    }

    /** Groups do not produce a registry value themselves. */
    @Override
    public Void getEntry() {
        return null;
    }
}
