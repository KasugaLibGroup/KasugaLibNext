package cn.kycraft.lattice.scripting;

import cn.kycraft.lattice.scripting.feature.EngineFeature;
import cn.kycraft.lattice.scripting.feature.EngineFeatureType;
import cn.kycraft.lattice.scripting.module.ModuleResolver;

import java.util.*;
import java.util.function.Function;
import java.util.function.Supplier;

/** Configuration and lifecycle factory for a registered script engine implementation. */
public class ScriptEngineType<T extends ScriptEngine> {
    /** Language or script format identifier handled by this engine. */
    public final String scriptType;
    /** Creates fresh engine instances for script sessions. */
    public final Supplier<T> engineSupplier;
    /** Whether this engine supports execution on multiple threads. */
    public final boolean multiThreadSupporting;
    /** Precedence used when several engines claim the same language. */
    public final int priority;
    /** Issues reported during engine setup; a non-empty list makes the engine unavailable. */
    public final List<Throwable> loadingIssues;
    /** Optional features instantiated and installed on each new engine. */
    public final Set<EngineFeatureType<?>> featureTypes;
    /** Resource resolver used to locate modules in this engine's script format. */
    public final ModuleResolver resolver;
    /** Global API objects registered on every initialized engine. */
    public final List<GlobalApiEntry> globalApis;

    /**
     * Factory for one global object exposed to scripts. The supplier receives the initialized
     * {@link ScriptEngine}, which lets the API capture an engine reference when needed. APIs that
     * do not need that reference can use the {@code Supplier} overload of
     * {@link Builder#addGlobalApi(String, Supplier)}.
     *
     * @param name name under which the object is registered
     * @param supplier creates the API object for an initialized engine
     */
    public record GlobalApiEntry(String name, Function<ScriptEngine, Object> supplier) {}

    /**
     * Creates an engine type from its runtime capabilities and script APIs.
     *
     * @param scriptType script format identifier
     * @param engineSupplier creates a fresh engine instance
     * @param resolver locates modules for this script format
     * @param multiThreadSupporting whether instances support multi-threaded execution
     * @param priority precedence when selecting among engines for one language
     * @param featureTypes features to install on each instance
     * @param globalApis global API objects to register on each instance
     */
    public ScriptEngineType(
            String scriptType,
            Supplier<T> engineSupplier,
            ModuleResolver resolver,
            boolean multiThreadSupporting,
            int priority,
            Set<EngineFeatureType<?>> featureTypes,
            List<GlobalApiEntry> globalApis
    ) {
        this.scriptType = scriptType;
        this.engineSupplier = engineSupplier;
        this.resolver = resolver;
        this.multiThreadSupporting = multiThreadSupporting;
        this.priority = priority;
        this.featureTypes = Set.copyOf(featureTypes);
        this.loadingIssues = new ArrayList<>();
        this.globalApis = List.copyOf(globalApis);
    }

    /** Records an issue that prevents this engine from being selected as available. */
    public void addLoadingIssue(Throwable issue) {
        this.loadingIssues.add(issue);
    }

    /**
     * Starts a builder with the supplier for engine instances.
     *
     * @param engineSupplier creates fresh engine instances
     * @param <T> engine implementation type
     * @return builder for the engine configuration
     */
    public static <T extends ScriptEngine> Builder<T> builder(Supplier<T> engineSupplier) {
        return new Builder<T>().engineSupplier(engineSupplier);
    }

    /**
     * Checks whether engine setup reported any loading issues.
     *
     * @return true when the engine is available for use
     */
    public boolean isAvailable() {
        return loadingIssues.isEmpty();
    }

    /**
     * Creates and initializes an engine without a package registry.
     *
     * @param console console used for engine output and errors
     * @return initialized engine instance
     * @throws ScriptException if engine initialization fails
     */
    public T create(ScriptConsole console) throws ScriptException {
        return create(console, null);
    }

    /**
     * Creates an engine and offers it the package registry when supported.
     *
     * @param console console used for engine output and errors
     * @param packages discovered package registry; may be null
     * @return initialized engine instance
     * @throws ScriptException if engine initialization fails
     * @throws UnsupportedOperationException if the engine does not support package registries
     */
    public T create(ScriptConsole console, cn.kycraft.lattice.scripting.module.PackageRegistry packages) throws ScriptException {
        return create(console, packages, false);
    }

    /**
     * Creates an engine for in-game execution, allowing legacy engines to ignore package registries.
     *
     * @param console console used for engine output and errors
     * @param packages discovered package registry; may be null
     * @return initialized engine instance
     * @throws ScriptException if engine initialization fails
     */
    public T createForGame(ScriptConsole console, cn.kycraft.lattice.scripting.module.PackageRegistry packages) throws ScriptException {
        return create(console, packages, true);
    }

    private T create(ScriptConsole console, cn.kycraft.lattice.scripting.module.PackageRegistry packages,
                     boolean allowLegacyRegistry) throws ScriptException {
        T engine = engineSupplier.get();
        try {
            if (packages != null) {
                try {
                    engine.usePackageRegistry(packages);
                } catch (UnsupportedOperationException unsupported) {
                    if (!allowLegacyRegistry) throw unsupported;
                }
            }
            Map<EngineFeatureType<?>, EngineFeature> features = new HashMap<>();
            for (EngineFeatureType<?> featureType : featureTypes) {
                features.put(featureType, featureType.build());
            }
            engine.setFeatures(features);
            engine.init(console);
            for (GlobalApiEntry entry : globalApis) {
                engine.registerGlobal(entry.name(), entry.supplier().apply(engine));
            }
            return engine;
        } catch (ScriptException | RuntimeException failure) {
            try { engine.close(); } catch (RuntimeException cleanup) { failure.addSuppressed(cleanup); }
            throw failure;
        }
    }

    public static class Builder<T extends ScriptEngine> {

        protected String scriptType;
        protected Supplier<T> engineSupplier;
        protected ModuleResolver resolver;
        protected boolean multiThreadSupporting = false;
        protected int priority = 0;
        protected final Set<EngineFeatureType<?>> featureTypes = new HashSet<>();
        protected final List<GlobalApiEntry> globalApis = new ArrayList<>();

        public Builder<T> scriptType(String scriptType) {
            this.scriptType = scriptType;
            return this;
        }

        public Builder<T> resolver(ModuleResolver resolver) {
            this.resolver = resolver;
            return this;
        }

        public Builder<T> engineSupplier(Supplier<T> engineSupplier) {
            this.engineSupplier = engineSupplier;
            return this;
        }

        public Builder<T> multiThreadSupporting(boolean multiThreadSupporting) {
            this.multiThreadSupporting = multiThreadSupporting;
            return this;
        }

        public Builder<T> priority(int priority) {
            this.priority = priority;
            return this;
        }

        public Builder<T> addFeature(EngineFeatureType<?> featureType) {
            this.featureTypes.add(featureType);
            return this;
        }

        public Builder<T> addGlobalApi(String name, Function<ScriptEngine, Object> supplier) {
            this.globalApis.add(new GlobalApiEntry(name, supplier));
            return this;
        }

        /** Convenience for APIs that don't need an engine back-reference (wrapped to ignore the engine). */
        public Builder<T> addGlobalApi(String name, Supplier<Object> supplier) {
            this.globalApis.add(new GlobalApiEntry(name, engine -> supplier.get()));
            return this;
        }

        public ScriptEngineType<T> build() {
            return new ScriptEngineType<>(scriptType, engineSupplier, resolver, multiThreadSupporting, priority, featureTypes, globalApis);
        }
    }
}
