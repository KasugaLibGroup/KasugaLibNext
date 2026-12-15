package cn.kycraft.lattice.slp.graalpy.value;

import cn.kycraft.lattice.scripting.ScriptException;
import cn.kycraft.lattice.scripting.value.ScriptPrimitive;
import cn.kycraft.lattice.scripting.value.ScriptValue;
import cn.kycraft.lattice.slp.graalpy.GraalPyHost;
import org.graalvm.polyglot.Value;

/**
 * Maps a GraalPy {@link Value} onto the {@link ScriptValue} subtype that matches its shape.
 *
 * <p>Order matters. A Python function reports {@code hasMembers()} as well, so the callable check
 * comes first; a {@code list} and a {@code dict} both report {@code hasMembers()}, so the array and
 * hash checks come before the generic object branch. Python's {@code None} is not reported by
 * {@code Value.isNull()} — it is recognised through {@link GraalPyHost#isNone} and mapped to
 * {@code null}, matching how the Javet backend treats {@code undefined}.
 */
public final class PyValueBridge {

    private PyValueBridge() {}

    /** Wraps {@code value}, or returns {@code null} for Python {@code None}. */
    public static ScriptValue wrap(GraalPyHost host, Value value) {
        if (value == null) return null;
        if (host.isNone(value)) return null;
        if (value.isNull()) return null;

        if (value.canExecute()) {
            return new PyValueFunction(host, value);
        }
        if (value.hasArrayElements()) {
            return new PyValueArray(host, value);
        }
        if (value.hasHashEntries()) {
            return new PyValueObject(host, value);
        }
        if (value.isBoolean() || value.isNumber() || value.isString()) {
            return new PyValuePrimitive(host, value);
        }
        if (value.hasMembers()) {
            return new PyValueObject(host, value);
        }
        return new PyValue(host, value);
    }

    public static Object payload(GraalPyHost host, ScriptValue value) throws ScriptException {
        if (value == null) return host.noneValue();
        if (value instanceof PyValue py) {
            if (py.host() != host) throw new ScriptException("Value belongs to another Python context");
            return py.delegate();
        }
        if (value instanceof ScriptPrimitive primitive) {
            Object raw = primitive.getValue();
            if (raw == null) return host.noneValue();
            if (raw instanceof java.math.BigInteger integer) return host.integer(integer);
            return raw;
        }
        throw new ScriptException("Value belongs to another script engine");
    }
}
