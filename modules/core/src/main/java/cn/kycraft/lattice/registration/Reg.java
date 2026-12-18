package cn.kycraft.lattice.registration;

import cn.kycraft.lattice.registration.core.Modifier;
import cn.kycraft.lattice.registration.core.ModifierType;
import cn.kycraft.lattice.registration.core.RegisterContext;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * Base node of the declarative registration tree.
 *
 * <p>Every entry has an optional parent and any number of children. Configuration is expressed
 * as modifiers and class-keyed property functions. Both are evaluated from the root downward,
 * so a {@link Registry} or {@link RegistryGroup} can supply defaults such as a namespace or
 * creative tab that every descendant inherits automatically.</p>
 *
 * <h2>Example</h2>
 * <pre>{@code
 * public static final Registry REGISTRY = LatticeRegistry.getRegistryOf(MODID);
 * public static final BlockReg<Block> LAMP = BlockReg.of("signal_lamp", Block::new)
 *         .strength(2.0f, 3.0f)
 *         .setParent(REGISTRY);
 * }</pre>
 *
 * @param <S> the concrete self type returned by fluent methods
 * @param <T> the value produced by this registration
 */
public abstract class Reg<S extends Reg<?, ?>, T> implements TransformerProvider, EntrySupplier<T> {
    protected HashMap<ModifierType<?>, List<Modifier<?>>> modifiers = new HashMap<ModifierType<?>, List<Modifier<?>>>();

    // Class-keyed property functions, separate from Modifier/transform to avoid codegen coupling
    protected Map<Class<?>, List<Function<?, ?>>> propertyFunctions = new HashMap<>();

    protected Reg<?, ?> parent;

    protected Set<Reg<?, ?>> children = ConcurrentHashMap.newKeySet();


    /**
     * Returns this registration typed as {@code S} for fluent chaining.
     *
     * @return this registration
     */
    @SuppressWarnings("unchecked")
    public S self() {
        return (S) this;
    }

    /**
     * Adds a modifier for the modifier's own {@link ModifierType}.
     *
     * @param modifier the modifier to add
     * @return this registration for chaining
     */
    public S configure(Modifier<?> modifier) {
        this.modifiers.computeIfAbsent(modifier.getType(), (u)->new ArrayList<>()).add(modifier);
        return self();
    }

    /**
     * Applies a configuration callback immediately to this registration.
     *
     * @param consumer the configuration callback
     * @return this registration for chaining
     */
    public S configure(Consumer<? super S> consumer) {
        consumer.accept(self());
        return self();
    }

    /**
     * Evaluates a modifier chain against {@code element}, starting from the root ancestor.
     *
     * @param modifierType the channel to evaluate
     * @param element the initial value
     * @param <L> the value type
     * @return the transformed value
     */
    public <L> L transform(ModifierType<L> modifierType, L element) {
        return transform(this, modifierType, element);
    }

    /**
     * Evaluates a modifier chain while distinguishing the origin node from the current ancestor.
     *
     * <p>Parent modifiers run first. When {@code origin == this} and
     * {@link ModifierType#skipSelf} is set, this node's own modifiers are skipped. That is how
     * scope modifiers let children inherit a resolved value while preventing the owner from
     * consuming its own definition twice.</p>
     *
     * @param origin the node that initiated the lookup
     * @param modifierType the channel to evaluate
     * @param element the initial value
     * @param <L> the value type
     * @return the transformed value
     */
    public <L> L transform(Reg<?, ?> origin, ModifierType<L> modifierType, L element) {
        if(this.parent != null) {
            element = this.parent.transform(origin, modifierType, element);
        }

        if(!this.modifiers.containsKey(modifierType)) {
            return element;
        }

        if(origin == this && modifierType.skipSelf)
            return element;

        for (Modifier<?> modifier : this.modifiers.get(modifierType)) {
            // noinspection unchecked cast
            Modifier<L> casted = (Modifier<L>) modifier;
            element = casted.transform(this, element);
        }

        return element;
    }

    /**
     * Handles one registration stage for this node.
     *
     * <p>The default implementation does nothing. Subclasses inspect the stage with
     * {@link RegisterContext#onStage} and only act on the stages they own.</p>
     *
     * @param context the current registration stage context
     */
    public void register(RegisterContext<?> context) {}

    /**
     * Dispatches {@code context} to this node and then to every descendant.
     *
     * @param context the current registration stage context
     */
    public void dispatchRegister(RegisterContext<?> context) {
        this.register(context);
        for (Reg<?, ?> child : this.children) {
            child.dispatchRegister(context);
        }
    }

    /**
     * Adds a child and sets this node as its parent.
     *
     * @param child the child registration
     * @return this registration for chaining
     */
    public S addChild(Reg<?, ?> child) {
        child.setParent(this);
        return self();
    }

    protected S addChildrenInternal(Reg<?, ?> child) {
        children.add(child);
        return self();
    }

    /**
     * Attaches this registration to {@code parent}, inheriting its modifiers and properties.
     *
     * @param parent the parent registration
     * @return this registration for chaining
     */
    public S setParent(Reg<?, ?> parent) {
        this.parent = parent;
        this.parent.addChildrenInternal(this);
        return self();
    }

    /**
     * Runs a callback with this registration and returns it for chaining.
     *
     * @param targetRegistration the callback to run
     * @return this registration for chaining
     */
    public S consumeBy(Consumer<S> targetRegistration) {
        targetRegistration.accept(self());
        return self();
    }

    /**
     * @return the registration this one is attached to, or {@code null} for a root registration.
     */
    public Reg<?, ?> getParentReg() {
        return parent;
    }

    /**
     * Returns the live set of child registrations.
     *
     * @return the direct children of this node
     */
    public Set<Reg<?, ?>> getChildren() {
        return children;
    }

    /**
     * Adds a class-keyed property transform that is independent of code generation.
     *
     * <p>Properties are evaluated root-first, mirroring {@link #transform(ModifierType, Object)}.
     * They are used for generic objects such as {@code BlockBehaviour.Properties} that are not
     * tied to a generated modifier class.</p>
     *
     * @param type the property key
     * @param modifier the transform to apply to a value of {@code type}
     * @param <P> the property value type
     * @return this registration for chaining
     */
    public <P> S withProperty(Class<P> type, Function<P, P> modifier) {
        propertyFunctions.computeIfAbsent(type, k -> new ArrayList<>()).add(modifier);
        return self();
    }

    /**
     * Applies every inherited and local transform registered for {@code type}.
     *
     * @param type the property key
     * @param value the initial value
     * @param <P> the property value type
     * @return the transformed value
     */
    @SuppressWarnings("unchecked")
    public <P> P applyProperties(Class<P> type, P value) {
        if (parent != null) {
            value = parent.applyProperties(type, value);
        }
        List<Function<?, ?>> mods = propertyFunctions.get(type);
        if (mods != null) {
            for (Function<?, ?> m : mods) {
                value = ((Function<P, P>) m).apply(value);
            }
        }
        return value;
    }
}
