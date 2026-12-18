package cn.kycraft.lattice.testkit;

import java.lang.reflect.Array;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.Collections;
import java.util.Map;
import java.util.TreeMap;
import java.util.ArrayList;
import java.util.List;
import java.util.IdentityHashMap;

/** Represents an immutable value whose JSON form uses only strict JSON values. */
public interface TestValue {
    /** Returns a JSON null, boolean, number, string, array, or string-key object value. */
    Object toJsonValue();

    /** Converts a strict JSON-compatible value into a test value. */
    static TestValue of(Object value) {
        return new JsonValue(freeze(value));
    }

    private static Object freeze(Object value) {
        return freeze(value, new IdentityHashMap<>(), 0);
    }

    private static Object freeze(Object value, IdentityHashMap<Object, Boolean> ancestors, int depth) {
        if (depth > 256) throw new IllegalArgumentException("JSON value nesting exceeds 256");
        if (value == null || value instanceof Boolean || value instanceof String) return value;
        if (value instanceof TestValue testValue) {
            enter(value, ancestors);
            try { return freeze(testValue.toJsonValue(), ancestors, depth + 1); }
            finally { ancestors.remove(value); }
        }
        if (value instanceof Number number) {
            if (number instanceof Double d && !Double.isFinite(d) || number instanceof Float f && !Float.isFinite(f))
                throw new IllegalArgumentException("JSON numbers must be finite");
            if (number instanceof BigDecimal || number instanceof BigInteger || number instanceof Byte
                    || number instanceof Short || number instanceof Integer || number instanceof Long) return number;
            return new BigDecimal(number.toString());
        }
        if (value instanceof Map<?, ?> map) {
            enter(value, ancestors);
            TreeMap<String, Object> sorted = new TreeMap<>();
            try { map.forEach((key, item) -> {
                    if (!(key instanceof String stringKey)) throw new IllegalArgumentException("JSON object keys must be strings");
                    sorted.put(stringKey, freeze(item, ancestors, depth + 1));
                });
            } finally { ancestors.remove(value); }
            return Collections.unmodifiableMap(sorted);
        }
        if (value instanceof Iterable<?> iterable) {
            enter(value, ancestors);
            ArrayList<Object> copy = new ArrayList<>();
            try { iterable.forEach(item -> copy.add(freeze(item, ancestors, depth + 1))); }
            finally { ancestors.remove(value); }
            return Collections.unmodifiableList(copy);
        }
        if (value.getClass().isArray()) {
            enter(value, ancestors);
            int length = Array.getLength(value);
            ArrayList<Object> copy = new ArrayList<>(length);
            try { for (int i = 0; i < length; i++) copy.add(freeze(Array.get(value, i), ancestors, depth + 1)); }
            finally { ancestors.remove(value); }
            return Collections.unmodifiableList(copy);
        }
        throw new IllegalArgumentException("Not a strict JSON value: " + value.getClass().getName());
    }

    private static void enter(Object value, IdentityHashMap<Object, Boolean> ancestors) {
        if (ancestors.put(value, Boolean.TRUE) != null) throw new IllegalArgumentException("Cyclic JSON values are not supported");
    }

    final class JsonValue implements TestValue {
        private final Object value;
        private JsonValue(Object value) { this.value = value; }
        @Override public Object toJsonValue() { return value; }
        @Override public String toString() { return String.valueOf(value); }
    }
}
