package cn.kycraft.lattice.scripting.value;

import cn.kycraft.lattice.scripting.ScriptException;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Truthiness and small coercion helpers for {@link ScriptValue} results returned by JS callbacks.
 * The JS↔Java bridge delivers a JS {@code boolean} as a {@link ScriptPrimitive} whose {@link
 * ScriptPrimitive#getValue()} is a {@link Boolean}; a JS {@code number} arrives as a numeric
 * primitive. {@link #isTrue(ScriptValue)} collapses both (plus null/undefined) into a Java boolean
 * for guards that bridge back into Java (e.g. an FSM condition whose body is a JS arrow function).
 */
public final class ScriptValues {

    private ScriptValues() {}

    /** Copies an engine value into data that can safely leave its script thread. */
    public static Object toData(ScriptValue value) throws ScriptException {
        return toData(value, 0, new int[]{16_384});
    }

    private static Object toData(ScriptValue value, int depth, int[] remaining) throws ScriptException {
        if (depth > 32 || --remaining[0] < 0) throw new IllegalArgumentException("LIMIT_EXCEEDED: script value");
        if (value == null) return null;
        if (value instanceof ScriptPrimitive primitive) return primitive.getValue();
        if (value instanceof ScriptArray array) {
            ScriptValue[] values = array.asArray();
            List<Object> result = new ArrayList<>();
            try {
                for (ScriptValue item : values) result.add(toData(item, depth + 1, remaining));
            } finally {
                for (ScriptValue item : values) if (item != null) item.close();
            }
            return result;
        }
        if (value instanceof ScriptObject object && !(value instanceof ScriptFunction)) {
            ScriptValue[] keys = object.getObjectKeys();
            Map<String, Object> result = new LinkedHashMap<>();
            try {
                for (ScriptValue key : keys) {
                    if (!(key instanceof ScriptPrimitive primitive) || !(primitive.getValue() instanceof String name)) {
                        throw new IllegalArgumentException("Non-string script object key");
                    }
                    ScriptValue child = object.getMember(key);
                    try {
                        result.put(name, toData(child, depth + 1, remaining));
                    } finally {
                        if (child != null) child.close();
                    }
                }
            } finally {
                for (ScriptValue key : keys) if (key != null) key.close();
            }
            return result;
        }
        throw new IllegalArgumentException("Engine functions and host objects are not script data");
    }

    /**
     * Truthiness for a callback result, under the value's <em>own language's</em> rules.
     *
     * <p>Delegates to {@link ScriptValue#isTrue()} so each engine applies its language's falsy
     * rules; a {@code null} value (an engine's "no value", e.g. JS {@code undefined}) is uniformly
     * false. Callers must not pattern-match on the value type themselves — that is what made the
     * old shared implementation silently wrong for non-JS engines.
     */
    public static boolean isTrue(ScriptValue value) {
        if (value == null) {
            return false;
        }
        try {
            return value.isTrue();
        } catch (ScriptException ignored) {
            return false;
        }
    }

    /**
     * The JavaScript truthiness rule, used as the {@link ScriptValue#isTrue()} default.
     *
     * <p>{@code null}/undefined → false; a primitive is unpacked and interpreted as boolean,
     * non-zero number, or <em>non-empty</em> string; any non-primitive value (object/array/function)
     * is truthy.
     *
     * <p>This is not Python's rule. Python additionally treats {@code None} and the empty containers
     * {@code []}, {@code {}}, {@code set()} and {@code ()} as false, and treats {@code "false"} and
     * {@code "0"} as true. Engines whose language differs override {@link ScriptValue#isTrue()} on
     * their own value types rather than changing this default.
     */
    public static boolean javascriptTruthy(ScriptValue value) {
        if (value instanceof ScriptPrimitive primitive) {
            try {
                Object unwrapped = primitive.getValue();
                if (unwrapped instanceof Boolean b) {
                    return b;
                }
                if (unwrapped instanceof Number n) {
                    double number = n.doubleValue();
                    return number != 0d && !Double.isNaN(number);
                }
                if (unwrapped instanceof String s) {
                    return !s.isEmpty();
                }
                return unwrapped != null;
            } catch (ScriptException ignored) {
                return false;
            }
        }
        return true;
    }
}
