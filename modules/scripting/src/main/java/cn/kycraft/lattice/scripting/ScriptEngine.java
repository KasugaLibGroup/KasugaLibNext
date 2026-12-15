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

public interface ScriptEngine {
    default void usePackageRegistry(cn.kycraft.lattice.scripting.module.PackageRegistry packages) {
        throw new UnsupportedOperationException("Engine does not support isolated package scopes");
    }
    default cn.kycraft.lattice.scripting.resource.ScriptSafetyCapabilities safetyCapabilities() {
        return cn.kycraft.lattice.scripting.resource.ScriptSafetyCapabilities.UNVERIFIED;
    }
    void init(ScriptConsole console) throws ScriptException;

    void setFeatures(Map<EngineFeatureType<?>, EngineFeature> features);

    @Nullable
    <F extends EngineFeature> F getFeature(EngineFeatureType<F> type);

    ScriptValue createValue(Object object) throws ScriptException;

    ScriptEngineType<?> getType();

    ScriptModuleHandle loadModule(ResolvedScript script) throws ScriptException;

    @Nullable
    ScriptModuleHandle getLoadedModule(String sourcePath);

    @Nullable
    default ScriptModuleHandle getLoadedModule(ResolvedScript script) {
        return getLoadedModule(script.filePath());
    }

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

    void tick();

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
