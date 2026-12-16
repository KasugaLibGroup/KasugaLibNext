package cn.kycraft.lattice.slp.javet;

import com.caoccao.javet.exceptions.JavetException;
import com.caoccao.javet.interop.V8Host;
import com.caoccao.javet.interop.V8Runtime;
import com.caoccao.javet.interop.callback.IJavetDirectCallable;
import com.caoccao.javet.interop.callback.JavetCallbackContext;
import com.caoccao.javet.interop.callback.JavetCallbackType;
import com.caoccao.javet.utils.JavetResourceUtils;
import com.caoccao.javet.values.V8Value;
import com.caoccao.javet.values.primitive.V8ValueString;
import com.caoccao.javet.values.reference.IV8ValueArray;
import com.caoccao.javet.values.reference.V8ValueFunction;
import com.caoccao.javet.values.reference.V8ValueObject;
import cn.kycraft.lattice.scripting.ScriptConsole;
import cn.kycraft.lattice.scripting.ScriptEngine;
import cn.kycraft.lattice.scripting.ScriptEngineType;
import cn.kycraft.lattice.scripting.ScriptException;
import cn.kycraft.lattice.scripting.feature.EngineFeature;
import cn.kycraft.lattice.scripting.feature.EngineFeatureType;
import cn.kycraft.lattice.scripting.module.BuiltinModuleRegistry;
import cn.kycraft.lattice.scripting.module.MapScriptModuleHandle;
import cn.kycraft.lattice.scripting.module.ModuleResolver;
import cn.kycraft.lattice.scripting.module.PackageAwareRequireResolver;
import cn.kycraft.lattice.scripting.module.PackageRegistry;
import cn.kycraft.lattice.scripting.module.ResolvedPackage;
import cn.kycraft.lattice.scripting.module.ResolvedScript;
import cn.kycraft.lattice.scripting.module.RequireResolver;
import cn.kycraft.lattice.scripting.module.ScriptModule;
import cn.kycraft.lattice.scripting.module.ScriptModuleHandle;
import cn.kycraft.lattice.scripting.security.SecurityEngineFeature;
import cn.kycraft.lattice.scripting.security.SecurityEngineFeatureType;
import cn.kycraft.lattice.scripting.value.ScriptValue;
import cn.kycraft.lattice.slp.javet.converter.FastJavetClassConverter;
import cn.kycraft.lattice.slp.javet.value.JavetValueBridge;
import lombok.Getter;
import lombok.Setter;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;


public class JavetScriptEngine implements ScriptEngine {
    @Getter V8Runtime runtime;
    private FastJavetClassConverter converter;
    @Setter
    private RequireResolver requireResolver;
    private record ModuleKey(ResolvedPackage owner, String path) {}
    private final Map<ModuleKey, ScriptModuleHandle> loadedModules = new HashMap<>();
    /** sourcePath (module filePath / entry name) → the owning ResolvedPackage, for relative-require scoping. */
    private final Map<String, ResolvedPackage> sourcePathToPackage = new HashMap<>();
    private final Map<String, ScriptModule> scriptModules = new HashMap<>();
    private final Set<String> globals = new HashSet<>();
    private LatticeJavetConsoleInterceptor consoleInterceptor;
    private Map<EngineFeatureType<?>, EngineFeature> features = Map.of();
    private int gcTicks = 0;
    private PackageRegistry scopedPackages;

    @Override public void usePackageRegistry(PackageRegistry packages) {
        if (runtime != null) throw new IllegalStateException("Package scope must be installed before engine initialization");
        scopedPackages = java.util.Objects.requireNonNull(packages);
    }

    public JavetScriptEngine() {}

    @Override
    public ScriptEngineType<?> getType() {
        return LatticeJavet.ENGINE_TYPE;
    }

    @Override
    public void init(ScriptConsole console) throws ScriptException {
        try {
            runtime = V8Host.getV8Instance().createV8Runtime();
            consoleInterceptor = new LatticeJavetConsoleInterceptor(runtime, console);
            consoleInterceptor.register(runtime.getGlobalObject());
            this.converter = new FastJavetClassConverter(runtime);
            converter.setEngine(this);
            SecurityEngineFeature securityFeature = getFeature(SecurityEngineFeatureType.INSTANCE);
            if (securityFeature != null) {
                converter.setSecurityFeature(securityFeature);
            }
            runtime.setConverter(converter);
            runtime.setPromiseRejectCallback((event, promise, value)->{
                if(event.getCode() == 0){
                    console.error("Unhandled Promise Rejection: " + com.caoccao.javet.utils.V8ValueUtils.asString(value));
                }
            });

            BuiltinModuleRegistry registry = cn.kycraft.lattice.Lattice.getBean(BuiltinModuleRegistry.class);
            Map<String, ScriptModule> modules = registry.createModules(this);
            scriptModules.putAll(modules);
            for (ScriptModule module : scriptModules.values()) {
                module.init();
            }

            if (requireResolver == null) {
                setupRequireResolver();
            }
        } catch (JavetException e) {
            throw new ScriptException(e);
        }
    }

    private void setupRequireResolver() {
        final PackageAwareRequireResolver packageAware = buildPackageAwareResolver();
        this.requireResolver = new RequireResolver() {
            @Override
            public ScriptModuleHandle resolve(String moduleName, String fromSourcePath) throws ScriptException {
                return resolve(moduleName, fromSourcePath, null);
            }

            @Override
            public ScriptModuleHandle resolve(String moduleName, String fromSourcePath, ResolvedPackage owner)
                    throws ScriptException {
                // 1. Builtin ScriptModules (e.g. lattice:timer).
                ScriptModule module = scriptModules.get(moduleName);
                if (module != null) {
                    try {
                        return wrapAsModuleHandle(moduleName, module);
                    } catch (JavetException e) {
                        throw new ScriptException(e);
                    }
                }
                // 2. Builtin Supplier modules.
                try {
                    BuiltinModuleRegistry builtinRegistry = cn.kycraft.lattice.Lattice.getBean(BuiltinModuleRegistry.class);
                    Object builtin = builtinRegistry.resolve(moduleName);
                    if (builtin != null) {
                        try {
                            return wrapAsModuleHandle(moduleName, builtin);
                        } catch (JavetException e) {
                            throw new ScriptException(e);
                        }
                    }
                } catch (ScriptException e) {
                    throw e;
                } catch (Exception ignored) {
                    // Lattice not available (e.g. unit test) — skip builtins.
                }
                // 3. Package-by-name and in-package relative require("./...") — the production path that
                //    was previously only wired in unit tests.
                if (packageAware != null) {
                    ScriptModuleHandle handle = packageAware.resolve(moduleName, fromSourcePath, owner);
                    if (handle != null) {
                        return handle;
                    }
                }
                return null;
            }
        };
    }

    /**
     * Build the package-aware resolver if a {@link PackageRegistry} bean and a {@link JsModuleResolver}
     * are available; otherwise null (unit-test engines without the scripting runtime fall back to builtins).
     */
    private PackageAwareRequireResolver buildPackageAwareResolver() {
        try {
            PackageRegistry packageRegistry = scopedPackages != null ? scopedPackages : cn.kycraft.lattice.Lattice.getBean(PackageRegistry.class);
            if (packageRegistry == null) {
                return null;
            }
            if (getType().resolver instanceof ModuleResolver moduleResolver) {
                return new PackageAwareRequireResolver(this, packageRegistry, moduleResolver);
            }
        } catch (Exception ignored) {
            // Bean context unavailable — builtins-only resolver.
        }
        return null;
    }

    private ScriptModuleHandle wrapAsModuleHandle(String name, Object object) throws JavetException {
        V8Value v8Value = converter.toV8Value(runtime, object);
        Map<String, ScriptValue> exportMap = new HashMap<>();
        exportMap.put("default", JavetValueBridge.wrap(v8Value));
        return new MapScriptModuleHandle(exportMap, name, getType());
    }

    @Override
    public void setFeatures(Map<EngineFeatureType<?>, EngineFeature> features) {
        this.features = features;
    }

    @Override
    @SuppressWarnings("unchecked")
    public <F extends EngineFeature> F getFeature(EngineFeatureType<F> type) {
        return (F) features.get(type);
    }

    public ScriptValue execute(String evaluateString) throws ScriptException {
        try{
            return JavetValueBridge.wrap(this.runtime.getExecutor(evaluateString).execute());
        }catch (JavetException e){
            throw new ScriptException(e);
        }
    }

    @Override
    public ScriptValue createValue(Object object) throws ScriptException {
        try {
            return JavetValueBridge.wrap(runtime.getConverter().toV8Value(runtime, object));
        }catch (JavetException e){
            throw new ScriptException(e);
        }
    }

    @Override
    public ScriptModuleHandle loadModule(ResolvedScript script) throws ScriptException {
        String sourcePath = script.filePath();

        ModuleKey moduleKey = new ModuleKey(script.owner(), sourcePath);
        ScriptModuleHandle cached = loadedModules.get(moduleKey);
        if (cached != null) return cached;

        String source = readSource(script);
        // Track owner so relative requires from this module scope to its own package.
        if (script.owner() != null) {
            sourcePathToPackage.put(sourcePath, script.owner());
        }

        Map<String, ScriptValue> exports = new HashMap<>();
        try (V8ValueFunction moduleFunc = runtime.getExecutor(source).setResourceName(sourcePath)
                    .compileV8ValueFunction(new String[]{"require", "exports", "module"});
             V8ValueObject moduleObj = runtime.createV8ValueObject();
             V8ValueObject exportsObj = runtime.createV8ValueObject();
             V8Value requireFunc = createRequireFunc(sourcePath, script.owner())) {
            moduleObj.set("exports", exportsObj);
            moduleFunc.callVoid(null, requireFunc, exportsObj, moduleObj);
            try (V8Value result = moduleObj.get("exports")) {
                if (result instanceof V8ValueObject object) {
                    try (IV8ValueArray keys = object.getOwnPropertyNames()) {
                        int length = keys.getLength();
                        for (int i = 0; i < length; i++) {
                            String key = keys.getString(i);
                            exports.put(key, JavetValueBridge.wrap(object.get(key)));
                        }
                    }
                }
            }
        } catch (JavetException | RuntimeException e) {
            for (ScriptValue value : exports.values()) release(value);
            sourcePathToPackage.remove(sourcePath);
            throw new ScriptException(e);
        }
        MapScriptModuleHandle handle = new MapScriptModuleHandle(exports, sourcePath, getType());
        loadedModules.put(moduleKey, handle);
        return handle;
    }

    @Override
    public ScriptModuleHandle getLoadedModule(String sourcePath) {
        ScriptModuleHandle result = null;
        for (Map.Entry<ModuleKey, ScriptModuleHandle> entry : loadedModules.entrySet()) {
            if (!entry.getKey().path().equals(sourcePath)) continue;
            if (result != null) return null;
            result = entry.getValue();
        }
        return result;
    }

    @Override
    public ScriptModuleHandle getLoadedModule(ResolvedScript script) {
        return loadedModules.get(new ModuleKey(script.owner(), script.filePath()));
    }

    @Override
    public void executeEntry(String entryName, InputStream source) throws ScriptException {
        executeEntry(entryName, source, null);
    }

    @Override
    public void executeEntry(String entryName, InputStream source, ResolvedPackage owner) throws ScriptException {
        // Seed the owner so the entry's first-frame relative requires scope to its package.
        if (owner != null) {
            sourcePathToPackage.put(entryName, owner);
        }
        String code = readSource(source);
        try (V8ValueFunction moduleFunc = runtime.getExecutor(code).setResourceName(entryName)
                    .compileV8ValueFunction(new String[]{"require", "exports", "module"});
             V8ValueObject moduleObj = runtime.createV8ValueObject();
             V8ValueObject exportsObj = runtime.createV8ValueObject();
             V8Value requireFunc = createRequireFunc(entryName, owner)) {
            moduleObj.set("exports", exportsObj);
            moduleFunc.callVoid(null, requireFunc, exportsObj, moduleObj);
        } catch (JavetException e) {
            throw new ScriptException(e);
        }
    }

    /** The package that owns {@code sourcePath} (a loaded module's filePath or an entry name), or null. */
    public ResolvedPackage getOwningPackage(String sourcePath) {
        return sourcePath == null ? null : sourcePathToPackage.get(sourcePath);
    }

    @Override
    public void tick() {
        for (ScriptModule module : scriptModules.values()) {
            module.tick();
        }
        if (gcTicks++ > 20) {
            runtime.lowMemoryNotification();
            gcTicks = 0;
        }
    }

    @Override
    public void registerGlobal(String name, Object api) {
        try (V8ValueObject v8Obj = converter.toV8Value(runtime, api)) {
            runtime.getGlobalObject().set(name, v8Obj);
            globals.add(name);
        } catch (JavetException e) {
            throw new RuntimeException("Failed to register global API: " + name, e);
        }
    }

    public void close() {
        for (ScriptModule module : scriptModules.values()) {
            try { module.close(); } catch (Exception ignored) {}
        }
        scriptModules.clear();
        for (ScriptModuleHandle handle : loadedModules.values()) {
            for (String name : handle.getExportNames()) release(handle.getExport(name));
        }
        loadedModules.clear();
        sourcePathToPackage.clear();
        if (runtime != null) {
            try {
                V8ValueObject global = runtime.getGlobalObject();
                for (String name : globals) global.delete(name);
                if (consoleInterceptor != null) consoleInterceptor.unregister(global);
            } catch (JavetException ignored) {
            }
            if (converter != null) converter.releaseCachedReferences();
            try {
                runtime.lowMemoryNotification();
                runtime.close();
            } catch (JavetException e) {
                // ignore
            }
            runtime = null;
        }
        globals.clear();
        consoleInterceptor = null;
    }

    private static void release(ScriptValue value) {
        if (value == null) return;
        try { value.close(); } catch (ScriptException ignored) {}
    }

    public FastJavetClassConverter getConverter() {
        return converter;
    }

    private V8Value createRequireFunc(String fromSourcePath, ResolvedPackage owner) throws JavetException {
        return runtime.createV8ValueFunction(new JavetCallbackContext(
                "require", JavetCallbackType.DirectCallNoThisAndResult,
                (IJavetDirectCallable.NoThisAndResult<Exception>) arguments -> {
                    if (arguments == null || arguments.length != 1 || !(arguments[0] instanceof V8ValueString name)) {
                        throw new IllegalArgumentException("require() expects one module name string");
                    }
                    return requireModule(name.getValue(), fromSourcePath, owner);
                }));
    }

    private V8ValueObject requireModule(String moduleName, String fromSourcePath, ResolvedPackage owner) throws JavetException, ScriptException {
        if (requireResolver == null) throw new IllegalStateException("No require resolver set");
        ScriptModuleHandle handle = requireResolver.resolve(moduleName, fromSourcePath, owner);
        if (handle == null) throw new IllegalArgumentException("Module not found: " + moduleName);

        V8ValueObject exports = runtime.createV8ValueObject();
        try {
            for (String key : handle.getExportNames()) {
                ScriptValue value = handle.getExport(key);
                if (value == null) continue;
                try (V8Value converted = converter.toV8Value(runtime, value)) {
                    exports.set(key, converted);
                }
            }
            // Javet closes the reference after returning it to V8.
            return exports;
        } catch (JavetException | RuntimeException error) {
            JavetResourceUtils.safeClose(exports);
            throw error;
        }
    }

    private String readSource(ResolvedScript script) throws ScriptException {
        try (InputStream is = script.open()) {
            return readSource(is);
        } catch (IOException e) {
            throw new ScriptException(e);
        }
    }

    private String readSource(InputStream is) throws ScriptException {
        try {
            return new String(is.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new ScriptException(e);
        }
    }
}
