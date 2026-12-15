package cn.kycraft.lattice.slp.graalpy;

import cn.kycraft.lattice.Lattice;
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
import cn.kycraft.lattice.scripting.module.ScriptModule;
import cn.kycraft.lattice.scripting.module.ScriptModuleHandle;
import cn.kycraft.lattice.scripting.resource.ScriptSafetyCapabilities;
import cn.kycraft.lattice.scripting.security.Api;
import cn.kycraft.lattice.scripting.security.SecurityEngineFeatureType;
import cn.kycraft.lattice.scripting.value.ScriptValue;
import cn.kycraft.lattice.slp.graalpy.converter.PyClassConverter;
import cn.kycraft.lattice.slp.graalpy.module.PyModuleResolver;
import cn.kycraft.lattice.slp.graalpy.value.PyValueBridge;
import org.graalvm.polyglot.Context;
import org.graalvm.polyglot.ResourceLimits;
import org.graalvm.polyglot.Value;
import org.graalvm.polyglot.proxy.ProxyExecutable;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.List;
import java.util.Objects;

/** GraalPy backend with one Python context and one resource-pack module namespace per owner. */
public class GraalPyScriptEngine implements ScriptEngine {
    private static final String SHADOWED_FILE_SUFFIX = "%00";

    /** Statement budget for one script execution, mirroring the shader frontend's bounded-execution stance. */
    private static final long STATEMENT_LIMIT = 200_000_000L;

    private Context context;
    private GraalPyHost host;
    private PyClassConverter converter;
    private BuiltinModuleRegistry builtinRegistry;
    private PackageAwareRequireResolver requireResolver;

    private record ModuleSource(ResolvedPackage owner, String path, ResolvedScript script, String entryCode) {}

    private final Map<ResolvedPackage, String> scopes = new HashMap<>();
    private final Map<String, ResolvedPackage> scopeOwners = new HashMap<>();
    private final Map<String, ModuleSource> explicitSources = new HashMap<>();
    private final Map<String, ScriptModuleHandle> loadedModules = new HashMap<>();
    private final Map<String, Value> builtinModules = new HashMap<>();
    private final Map<String, ScriptModule> scriptModules = new HashMap<>();

    private Map<EngineFeatureType<?>, EngineFeature> features = Map.of();
    private PackageRegistry scopedPackages;
    private ScriptConsole console;

    @Override
    public void usePackageRegistry(PackageRegistry packages) {
        if (context != null) {
            throw new IllegalStateException("Package scope must be installed before engine initialization");
        }
        this.scopedPackages = Objects.requireNonNull(packages);
    }

    @Override
    public ScriptEngineType<?> getType() {
        return LatticeGraalPy.ENGINE_TYPE;
    }

    @Override
    public ScriptSafetyCapabilities safetyCapabilities() {
        // Statement counting does not bound work performed by native calls or host APIs.
        return new ScriptSafetyCapabilities(true, false, false, false, false, false);
    }

    @Override
    public void init(ScriptConsole console) throws ScriptException {
        if (context != null) throw new IllegalStateException("Python engine already initialized");
        this.console = Objects.requireNonNull(console);
        try {
            GraalPyHome home = GraalPyHome.extractTo(LatticeGraalPy.nativeDirectory());
            context = home.openContext(builder -> builder
                    .out(consoleStream(console, false))
                    .err(consoleStream(console, true))
                    .resourceLimits(ResourceLimits.newBuilder()
                            .statementLimit(STATEMENT_LIMIT, source -> true)
                            .build()));
            host = new GraalPyHost(context);
            converter = new PyClassConverter(context, host);
            converter.setEngine(this);
            converter.setSecurityFeature(getFeature(SecurityEngineFeatureType.INSTANCE));

            PackageRegistry packages = scopedPackages;
            if (Lattice.isRunning()) {
                if (packages == null) packages = Lattice.getBean(PackageRegistry.class);
                builtinRegistry = Lattice.getBean(BuiltinModuleRegistry.class);
                scriptModules.putAll(builtinRegistry.createModules(this));
            }
            if (packages == null) packages = new PackageRegistry();
            requireResolver = new PackageAwareRequireResolver(this, packages, resolver());
            host.installImportFinder(this::findModule, this::executeModule);
            installConsoleObject();
            for (ScriptModule module : scriptModules.values()) {
                module.init();
            }
        } catch (IOException | RuntimeException failure) {
            try {
                close();
            } catch (RuntimeException cleanup) {
                failure.addSuppressed(cleanup);
            }
            throw new ScriptException(failure);
        }
    }

    // ------------------------------------------------------------------ console

    /**
     * Forwards Python's {@code sys.stdout}/{@code sys.stderr} to the {@link ScriptConsole}.
     *
     * <p>Lines are buffered until a newline so a multi-part {@code print} does not emit one console
     * record per fragment.
     */
    private static OutputStream consoleStream(ScriptConsole console, boolean error) {
        return new OutputStream() {
            private final ByteArrayOutputStream pending = new ByteArrayOutputStream();

            @Override
            public void write(int b) {
                if (b == '\n') {
                    flushLine();
                    return;
                }
                pending.write(b);
            }

            @Override
            public void write(byte[] b, int off, int len) {
                for (int i = off; i < off + len; i++) {
                    write(b[i]);
                }
            }

            @Override
            public void flush() {
                flushLine();
            }

            private void flushLine() {
                if (pending.size() == 0) return;
                String line = pending.toString(StandardCharsets.UTF_8);
                pending.reset();
                if (line.isEmpty()) return;
                if (error) console.error(line);
                else console.log(line);
            }
        };
    }

    /**
     * Injects a {@code console} object with the same method names the Javet backend exposes, so a
     * script ported from JavaScript keeps working. Python's own {@code print} still reaches the
     * console through the stdout stream above.
     */
    private void installConsoleObject() {
        registerGlobal("console", new ConsoleApi());
    }

    public final class ConsoleApi {
        @Api public void log(String message) { console.log(message); }
        @Api public void info(String message) { console.info(message); }
        @Api public void warn(String message) { console.warn(message); }
        @Api public void error(String message) { console.error(message); }
        @Api public void debug(String message) { console.debug(message); }
        @Api public void trace(String message) { console.debug(message); }
    }

    // ------------------------------------------------------------------ features

    @Override
    public void setFeatures(Map<EngineFeatureType<?>, EngineFeature> features) {
        this.features = features;
    }

    @Override
    @SuppressWarnings("unchecked")
    public <F extends EngineFeature> F getFeature(EngineFeatureType<F> type) {
        return (F) features.get(type);
    }

    // ------------------------------------------------------------------ values

    @Override
    public ScriptValue createValue(Object object) throws ScriptException {
        try {
            return PyValueBridge.wrap(host, context.asValue(converter.toPython(object)));
        } catch (RuntimeException e) {
            throw new ScriptException(e);
        }
    }

    /** Evaluates an expression or executes statements in the console namespace. */
    public ScriptValue execute(String expression) throws ScriptException {
        try {
            Value result = host.eval(expression);
            return PyValueBridge.wrap(host, result);
        } catch (RuntimeException e) {
            throw new ScriptException(e);
        }
    }

    @Override
    public ScriptModuleHandle loadModule(ResolvedScript script) throws ScriptException {
        String name = moduleName(script.owner(), script.filePath());
        ModuleSource source = new ModuleSource(script.owner(), script.filePath(), script, null);
        ModuleSource previous = explicitSources.putIfAbsent(name, source);
        try {
            Value module = host.importModule(name);
            ScriptModuleHandle handle = loadedModules.get(name);
            // importlib returns the partially initialized module during a circular import.
            return handle != null ? handle : collectExports(module, script.filePath());
        } catch (RuntimeException failure) {
            throw new ScriptException(failure);
        } finally {
            if (previous == null) explicitSources.remove(name, source);
        }
    }

    @Override
    public ScriptModuleHandle getLoadedModule(String sourcePath) {
        ScriptModuleHandle result = null;
        for (ScriptModuleHandle handle : loadedModules.values()) {
            if (!handle.getSourcePath().equals(sourcePath)) continue;
            if (result != null) return null;
            result = handle;
        }
        return result;
    }

    @Override
    public ScriptModuleHandle getLoadedModule(ResolvedScript script) {
        if (!scopes.containsKey(script.owner())) return null;
        return loadedModules.get(moduleName(script.owner(), script.filePath()));
    }

    @Override
    public void executeEntry(String entryName, InputStream source) throws ScriptException {
        executeEntry(entryName, source, null);
    }

    @Override
    public void executeEntry(String entryName, InputStream source, ResolvedPackage owner) throws ScriptException {
        ResolvedScript entry = owner == null ? null : resolver().locateScript(owner, List.of(entryName));
        String path = entry == null ? entryName : entry.filePath();
        String name = moduleName(owner, path);
        try {
            ModuleSource pending = new ModuleSource(owner, path, entry, readSource(source));
            explicitSources.put(name, pending);
            try {
                host.importModule(name);
            } finally {
                explicitSources.remove(name, pending);
            }
        } catch (IOException | RuntimeException failure) {
            throw new ScriptException(failure);
        }
    }

    private ModuleResolver resolver() {
        ScriptEngineType<?> type = getType();
        return type == null || type.resolver == null ? defaultResolver() : type.resolver;
    }

    private String moduleName(ResolvedPackage owner, String sourcePath) {
        String scope = scopes.computeIfAbsent(owner, key -> {
            String name = "_lattice_pack_" + scopes.size();
            scopeOwners.put(name, key);
            return name;
        });
        String path = sourcePath;
        boolean shadowedFile = false;
        if (path.endsWith("/__init__.py")) {
            path = path.substring(0, path.length() - "/__init__.py".length());
        } else if (path.endsWith(".py")) {
            path = path.substring(0, path.length() - ".py".length());
            shadowedFile = owner != null
                    && owner.packResources().isRegularFile(owner.packRelativeRoot(), path + "/__init__.py");
        }
        String encodedPath = path.replace("%", "%25").replace(".", "%2E").replace('/', '.');
        return scope + "." + encodedPath + (shadowedFile ? SHADOWED_FILE_SUFFIX : "");
    }

    private Object findModule(Value... arguments) {
        String name = arguments[0].asString();
        if (scopeOwners.containsKey(name)) return host.string("");
        ModuleSource source = locateModule(name);
        return source == null ? host.noneValue() : host.string(source.path());
    }

    private ModuleSource locateModule(String name) {
        ModuleSource explicit = explicitSources.get(name);
        if (explicit != null) return explicit;
        int separator = name.indexOf('.');
        if (separator == -1) return null;
        ResolvedPackage owner = scopeOwners.get(name.substring(0, separator));
        if (owner == null) return null;
        String encodedPath = name.substring(separator + 1);
        boolean shadowedFile = encodedPath.endsWith(SHADOWED_FILE_SUFFIX);
        if (shadowedFile) encodedPath = encodedPath.substring(0, encodedPath.length() - SHADOWED_FILE_SUFFIX.length());
        String path = encodedPath.replace('.', '/').replace("%2E", ".").replace("%25", "%");
        if (shadowedFile) path += ".py";
        ResolvedScript script = resolver().locateScript(owner, List.of(path));
        if (script != null) return new ModuleSource(owner, script.filePath(), script, null);
        if (owner.packResources().isDirectory(owner.packRelativeRoot(), path)) {
            return new ModuleSource(owner, "", null, null);
        }
        return null;
    }

    private Object executeModule(Value... arguments) {
        String name = arguments[0].asString();
        if (scopeOwners.containsKey(name)) return host.noneValue();
        ModuleSource source = Objects.requireNonNull(locateModule(name), name);
        if (source.path().isEmpty()) return host.noneValue();
        Value module = arguments[1];
        module.putMember("require", (ProxyExecutable) args -> {
            if (args.length != 1 || !args[0].isString()) {
                throw new IllegalArgumentException("require() expects one module name string");
            }
            return require(args[0].asString(), source);
        });
        loadedModules.remove(name);
        try {
            String code = source.entryCode();
            if (code == null) {
                try (InputStream input = source.script().open()) {
                    code = readSource(input);
                }
            }
            host.exec(code, module.getMember("__dict__"), source.path());
            loadedModules.put(name, collectExports(module, source.path()));
            return host.noneValue();
        } catch (IOException failure) {
            throw new IllegalStateException("Cannot read Python module " + source.path(), failure);
        }
    }

    private ScriptModuleHandle collectExports(Value module, String path) {
        Map<String, ScriptValue> exports = new HashMap<>();
        Value namespace = module.getMember("__dict__");
        for (String name : host.publicNames(module)) {
            exports.put(name, PyValueBridge.wrap(host, namespace.getHashValue(host.string(name))));
        }
        return new MapScriptModuleHandle(exports, path, getType());
    }

    private Value require(String name, ModuleSource from) {
        Value cached = builtinModules.get(name);
        if (cached != null) return cached;
        Object builtin = scriptModules.get(name);
        if (builtin == null && builtinRegistry != null) builtin = builtinRegistry.resolve(name);
        if (builtin != null) {
            Value module = host.module(name);
            module.putMember("default", converter.toPython(builtin));
            builtinModules.put(name, module);
            return module;
        }

        ResolvedPackage owner = from.owner();
        ResolvedScript script = requireResolver.locate(name, from.path(), owner);
        if (script == null && owner != null && !name.isEmpty() && !name.startsWith("./") && !name.startsWith("../")) {
            script = resolver().locateScript(owner, List.of(name));
        }
        if (script == null) throw new ModuleNotFound(name, from.path());
        return host.importModule(moduleName(script.owner(), script.filePath()));
    }

    // ------------------------------------------------------------------ lifecycle

    @Override
    public void tick() {
        for (ScriptModule module : scriptModules.values()) {
            module.tick();
        }
    }

    @Override
    public void registerGlobal(String name, Object api) {
        try {
            Object value = converter.toPython(api);
            host.registerGlobal(name, value);
            context.getBindings("python").putMember(name, value);
        } catch (RuntimeException e) {
            throw new RuntimeException("Failed to register global API: " + name, e);
        }
    }

    @Override
    public void close() {
        for (ScriptModule module : scriptModules.values()) {
            try {
                module.close();
            } catch (Exception ignored) {
                // A failing module must not keep the rest of the engine from closing.
            }
        }
        scriptModules.clear();
        loadedModules.clear();
        builtinModules.clear();
        explicitSources.clear();
        scopeOwners.clear();
        scopes.clear();
        builtinRegistry = null;
        requireResolver = null;
        if (converter != null) {
            converter.release();
            converter = null;
        }
        if (context != null) {
            try {
                context.close(true);
            } catch (RuntimeException ignored) {
                // Closing a Truffle context can throw when a script is mid-execution.
            }
            context = null;
        }
        host = null;
        console = null;
    }

    private static String readSource(InputStream input) throws IOException {
        return new String(input.readAllBytes(), StandardCharsets.UTF_8);
    }

    /** Raised when neither the resolver nor any package can supply a requested module. */
    public static class ModuleNotFound extends RuntimeException {
        public ModuleNotFound(String moduleName, String fromSourcePath) {
            super("Module not found: " + moduleName
                    + (fromSourcePath == null ? "" : " (from " + fromSourcePath + ")"));
        }
    }

    /** The resolver this engine uses by default; exposed so tests can build an engine without a mod. */
    public static ModuleResolver defaultResolver() {
        return new PyModuleResolver();
    }
}
