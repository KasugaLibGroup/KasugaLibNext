package cn.kycraft.lattice.slp.graalpy;

import org.graalvm.polyglot.Context;
import org.graalvm.polyglot.Value;
import org.graalvm.polyglot.proxy.ProxyExecutable;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.List;

/** Python helpers called through real guest frames, including the resource-pack module loader. */
public final class GraalPyHost {
    private static final String HELPERS = """
            import builtins as _builtins
            import importlib as _importlib
            import importlib.machinery as _machinery
            import sys as _sys

            _original_import = _builtins.__import__

            def _lattice_exec(source, namespace, filename):
                exec(compile(str(source), str(filename), 'exec'), namespace)

            def _lattice_eval(source):
                source = str(source)
                try:
                    code = compile(source, '<console>', 'eval')
                except SyntaxError:
                    exec(compile(source, '<console>', 'exec'), globals())
                    return None
                return eval(code, globals())

            def _lattice_names(module):
                return [name for name in vars(module)
                        if not name.startswith('_') and name != 'require']

            def _lattice_import(name, globals=None, locals=None, fromlist=(), level=0):
                try:
                    return _original_import(name, globals, locals, fromlist, level)
                except ModuleNotFoundError as error:
                    root = name.partition('.')[0]
                    package = (globals or {}).get('__package__') or ''
                    scope = package.partition('.')[0]
                    if level or error.name != root or not scope.startswith('_lattice_pack_'):
                        raise
                    if _lattice_find(scope + '.' + root) is None:
                        raise
                    qualified = scope + '.' + name
                    result = _original_import(qualified, globals, locals, fromlist, 0)
                    return result if fromlist else _sys.modules[scope + '.' + root]

            class _LatticeLoader:
                def create_module(self, spec):
                    return None

                def exec_module(self, module):
                    _lattice_load(module.__name__, module)

            class _LatticeFinder:
                def find_spec(self, fullname, path=None, target=None):
                    origin = _lattice_find(fullname)
                    if origin is None:
                        return None
                    origin = str(origin)
                    package = origin == '' or origin.endswith('/__init__.py')
                    spec = _machinery.ModuleSpec(fullname, _LatticeLoader(), origin=origin,
                                                is_package=package)
                    spec.has_location = bool(origin)
                    return spec

            _builtins.__import__ = _lattice_import
            """;

    private final Context context;
    private final Value exec;
    private final Value eval;
    private final Value names;
    private final Value registerGlobal;
    private final Value importModule;
    private final Value moduleType;
    private final Value string;
    private final Value truth;
    private final Value none;
    private final Value integer;
    private final Value isFloat;
    private final Value newDict;
    private final Value newList;
    private final Value append;

    public GraalPyHost(Context context) {
        this.context = context;
        context.eval("python", HELPERS);
        this.exec = context.eval("python", "_lattice_exec");
        this.eval = context.eval("python", "_lattice_eval");
        this.names = context.eval("python", "_lattice_names");
        this.registerGlobal = context.eval("python", "lambda name, value: setattr(_builtins, str(name), value)");
        this.importModule = context.eval("python", "lambda name: _importlib.import_module(str(name))");
        this.moduleType = context.eval("python", "lambda name: __import__('types').ModuleType(str(name))");
        this.string = context.eval("python", "lambda value: str(value)");
        this.truth = context.eval("python", "lambda value: bool(value)");
        this.integer = context.eval("python", "lambda value: int(str(value))");
        this.isFloat = context.eval("python", "lambda value: isinstance(value, float)");
        this.newDict = context.eval("python", "lambda: {}");
        this.newList = context.eval("python", "lambda: []");
        this.append = context.eval("python", "lambda target, value: target.append(value)");
        this.none = context.eval("python", "lambda: None").execute();
    }

    public Context context() {
        return context;
    }

    public void registerGlobal(String name, Object value) {
        registerGlobal.executeVoid(name, value);
    }

    public Value noneValue() {
        return none;
    }

    public boolean isNone(Value value) {
        return value == null || value.isNull() || value.equals(none);
    }

    public boolean isTrue(Value value) {
        return !isNone(value) && truth.execute(value).asBoolean();
    }

    public Value string(String value) {
        return string.execute(value);
    }

    public Value integer(BigInteger value) {
        return integer.execute(value.toString());
    }

    public Number number(Value value) {
        if (isFloat.execute(value).asBoolean()) return value.asDouble();
        if (value.fitsInInt()) return value.asInt();
        if (value.fitsInLong()) return value.asLong();
        if (value.fitsInBigInteger()) return value.asBigInteger();
        return value.asDouble();
    }

    public Value newDict() {
        return newDict.execute();
    }

    public Value newList() {
        return newList.execute();
    }

    public void append(Value target, Object value) {
        append.executeVoid(target, value);
    }

    public Value eval(String source) {
        return eval.execute(source);
    }

    public void exec(String source, Value namespace, String filename) {
        exec.executeVoid(source, namespace, filename);
    }

    public Value importModule(String name) {
        return importModule.execute(name);
    }

    public Value module(String name) {
        return moduleType.execute(name);
    }

    public List<String> publicNames(Value module) {
        Value result = names.execute(module);
        int count = Math.toIntExact(result.getArraySize());
        List<String> exports = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            exports.add(result.getArrayElement(i).asString());
        }
        return exports;
    }

    public void installImportFinder(ProxyExecutable find, ProxyExecutable load) {
        Value bindings = context.getBindings("python");
        bindings.putMember("_lattice_find", find);
        bindings.putMember("_lattice_load", load);
        context.eval("python", "_sys.meta_path.append(_LatticeFinder())");
    }
}
