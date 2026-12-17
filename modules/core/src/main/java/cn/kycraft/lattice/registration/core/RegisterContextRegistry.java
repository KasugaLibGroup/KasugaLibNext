package cn.kycraft.lattice.registration.core;

import io.micronaut.context.annotation.Context;
import cn.kycraft.lattice.registration.Registry;
import cn.kycraft.lattice.registration.stages.RegistrationStage;
import net.neoforged.bus.api.IEventBus;

import java.util.*;

/**
 * Coordinates independent {@link Registry} roots with the NeoForge event pipeline.
 *
 * <p>Each physical side (common or client) has its own list of dispatch functions and attached
 * registries. A registry attached later receives every existing dispatch function once, while
 * a dispatch function registered later immediately visits already-attached registries. This
 * makes registration order between mods and library bootstrap code irrelevant.</p>
 */
@Context()
public class RegisterContextRegistry {

    /** Physical-side dispatch lane. */
    public static enum Side {
        COMMON, CLIENT
    }

    /** Registers one NeoForge event listener for a mod event bus. */
    public static interface RegistryDispatchFunction {
        public void dispatch(Registry registry, IEventBus eventBus);
    }

    /** Runs before a registry's subtree dispatches one registration stage. */
    @FunctionalInterface
    public interface RegistryStageDispatchFunction {
        void dispatch(Registry registry, RegisterContext<?> context);
    }

    protected record RegistryEntry(Side side, Registry registry, IEventBus eventBus) {
        void dispatch(RegistryDispatchFunction dispatchFunction) {
            dispatchFunction.dispatch(registry, eventBus);
        }
    }

    protected Map<Side, List<RegistryDispatchFunction>> dispatchFunctions = new HashMap<>();

    protected Map<Side, List<RegistryEntry>> registries = new HashMap<>();

    protected Map<Side, Map<RegistrationStage<?>, List<RegistryStageDispatchFunction>>> beforeDispatchFunctions = new HashMap<>();

    /**
     * Attaches a registry to a side and immediately runs listeners already installed for it.
     *
     * @param side the side lane
     * @param registry the registry tree to attach
     * @param eventBus the owning mod event bus
     */
    public void configure(Side side, Registry registry, IEventBus eventBus) {
        RegistryEntry entry = new RegistryEntry(side, registry, eventBus);
        registries.computeIfAbsent(side, (i)->new ArrayList<>()).add(entry);
        dispatchFunctions.getOrDefault(side, List.of()).forEach(entry::dispatch);
    }

    /**
     * Installs a dispatch function for a side and applies it to every registry already attached.
     *
     * @param side the side lane
     * @param dispatchFunction the listener installer
     */
    public void register(Side side, RegistryDispatchFunction dispatchFunction) {
        dispatchFunctions.computeIfAbsent(side, (i)->new ArrayList<>()).add(dispatchFunction);
        for (RegistryEntry registryEntry : registries.getOrDefault(side, List.of())) {
            registryEntry.dispatch(dispatchFunction);
        }
    }

    /**
     * Installs a hook that runs before a specific stage reaches a registry's subtree.
     *
     * @param side the side lane
     * @param stage the stage to intercept
     * @param dispatchFunction the hook to run
     */
    public void registerBefore(
            Side side,
            RegistrationStage<?> stage,
            RegistryStageDispatchFunction dispatchFunction
    ) {
        beforeDispatchFunctions
                .computeIfAbsent(side, ignored -> new IdentityHashMap<>())
                .computeIfAbsent(stage, ignored -> new ArrayList<>())
                .add(dispatchFunction);
    }

    /**
     * Dispatches one stage context to a single registry tree.
     *
     * @param side the side lane
     * @param registry the target registry
     * @param context the stage context
     */
    public void dispatch(Side side, Registry registry, RegisterContext<?> context) {
        beforeDispatchFunctions
                .getOrDefault(side, Map.of())
                .getOrDefault(context.getStage(), List.of())
                .forEach(function -> function.dispatch(registry, context));
        registry.dispatchRegister(context);
    }
}
