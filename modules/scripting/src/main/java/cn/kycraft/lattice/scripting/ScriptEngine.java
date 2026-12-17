package cn.kycraft.lattice.scripting;

import jakarta.annotation.Nullable;
import cn.kycraft.lattice.scripting.feature.EngineFeature;
import cn.kycraft.lattice.scripting.feature.EngineFeatureType;
import cn.kycraft.lattice.scripting.module.ResolvedPackage;
import cn.kycraft.lattice.scripting.module.ResolvedScript;
import cn.kycraft.lattice.scripting.module.ScriptModuleHandle;
import cn.kycraft.lattice.scripting.value.ScriptValue;

import java.io.InputStream;
import java.util.Map;

/**
 * Engine abstraction used by script packages and the game scripting layer.
 *
 * <p>An engine instance is confined to one {@link cn.kycraft.lattice.scripting.discovery.ScriptThread}
 * and is closed with that thread. Hosts load packages through module handles, execute entry
 * scripts and dispatch ticks; backend-specific features are exposed through
 * {@link EngineFeature} without leaking engine types into package discovery.</p>
 */
public interface ScriptEngine {
    default void usePackageRegistry(cn.kycraft.lattice.scripting.module.PackageRegistry packages) {
        throw new UnsupportedOperationException("Engine does not support isolated package scopes");
    }
    default cn.kycraft.lattice.scripting.resource.ScriptSafetyCapabilities safetyCapabilities() {
        return cn.kycraft.lattice.scripting.resource.ScriptSafetyCapabilities.UNVERIFIED;
    }
    /** Initializes the engine for a console surface. */
    void init(ScriptConsole console) throws ScriptException;

    /** Installs backend feature implementations such as module resolution or host bindings. */
    void setFeatures(Map<EngineFeatureType<?>, EngineFeature> features);

    /** Returns a feature implementation, or {@code null} when unsupported. */
    @Nullable
    <F extends EngineFeature> F getFeature(EngineFeatureType<F> type);

    /** Converts a Java value into the engine's value wrapper. */
    ScriptValue createValue(Object object) throws ScriptException;

    /** Returns the engine type descriptor. */
    ScriptEngineType<?> getType();

    /** Loads a resolved script module and returns a handle that can be retained by hosts. */
    ScriptModuleHandle loadModule(ResolvedScript script) throws ScriptException;

    @Nullable
    ScriptModuleHandle getLoadedModule(String sourcePath);

    @Nullable
    default ScriptModuleHandle getLoadedModule(ResolvedScript script) {
        return getLoadedModule(script.filePath());
    }

    /** Executes an entry script by name. */
    void executeEntry(String entryName, InputStream source) throws ScriptException;

    /**
     * Execute an entry script with its owning {@link ResolvedPackage} known, so a package-aware require
     * resolver can resolve in-package relative requires ({@code ./utils}) from the entry's first frame.
     * The default delegates to {@link #executeEntry(String, InputStream)} for engines that don't track
     * ownership.
     */
    default void executeEntry(String entryName, InputStream source, @Nullable ResolvedPackage owner) throws ScriptException {
        executeEntry(entryName, source);
    }

    /** Advances timers and queued engine work by one script-thread tick. */
    void tick();

    /** Disposes native resources. Called only on the owning script thread. */
    void close();

    default void registerGlobal(String name, Object api) {}

    /**
     * The package that owns {@code sourcePath} — a loaded module's file path or an entry name — or
     * {@code null} when unknown.
     *
     * <p>Engines that track module ownership (so a relative {@code require} from a file can resolve
     * against that file's own package) override this. {@link cn.kycraft.lattice.scripting.module.PackageAwareRequireResolver}
     * uses it to scope relative resolution; an ownerless lookup requires a unique match among named packages of the same engine.
     */
    default @Nullable cn.kycraft.lattice.scripting.module.ResolvedPackage getOwningPackage(String sourcePath) {
        return null;
    }
}
