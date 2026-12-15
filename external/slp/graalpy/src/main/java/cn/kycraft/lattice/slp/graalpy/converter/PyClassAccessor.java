package cn.kycraft.lattice.slp.graalpy.converter;

import cn.kycraft.lattice.scripting.security.Api;
import cn.kycraft.lattice.scripting.value.ScriptValue;
import cn.kycraft.lattice.slp.graalpy.value.PyValueBridge;
import org.graalvm.polyglot.Value;

import java.lang.reflect.Array;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Selects and invokes members that are explicitly exported to Python. */
public final class PyClassAccessor {
    private record ExportedMethod(Method method, Api api) {}
    private record ExportedField(Field field, Api api) {}
    private record Match(Object value, int cost) {}
    private record Invocation(ExportedMethod method, Object[] arguments, int cost) {}

    private final Class<?> type;
    private final Map<String, List<ExportedMethod>> methods = new HashMap<>();
    private final Map<String, ExportedField> fields = new HashMap<>();

    PyClassAccessor(Class<?> type) {
        this.type = type;
        for (Method method : type.getMethods()) {
            Api api = method.getAnnotation(Api.class);
            if (api != null && api.export() && !method.isBridge() && !method.isSynthetic()) {
                methods.computeIfAbsent(method.getName(), ignored -> new ArrayList<>())
                        .add(new ExportedMethod(method, api));
            }
        }
        for (Field field : type.getFields()) {
            Api api = field.getAnnotation(Api.class);
            if (api != null && api.export()) fields.put(field.getName(), new ExportedField(field, api));
        }
    }

    public Set<String> exportedNames() {
        Set<String> names = new HashSet<>(methods.keySet());
        names.addAll(fields.keySet());
        return names;
    }

    public boolean isField(String name) {
        return fields.containsKey(name);
    }

    public boolean isMethod(String name) {
        return methods.containsKey(name);
    }

    Object invoke(Object target, String name, Value[] arguments, PyClassConverter converter) {
        Invocation best = null;
        boolean ambiguous = false;
        for (ExportedMethod exported : methods.getOrDefault(name, List.of())) {
            Invocation candidate = match(exported, arguments, converter);
            if (candidate == null) continue;
            if (best == null || candidate.cost() < best.cost()) {
                best = candidate;
                ambiguous = false;
            } else if (candidate.cost() == best.cost()) {
                ambiguous = true;
            }
        }
        String member = type.getSimpleName() + "." + name;
        if (ambiguous) throw new IllegalArgumentException("Ambiguous overload: " + member);
        if (best == null) throw new IllegalArgumentException("No matching overload: " + member);
        converter.checkSecurity(best.method().api(), member);
        Method method = best.method().method();
        try {
            Object receiver = Modifier.isStatic(method.getModifiers()) ? null : target;
            if (!method.canAccess(receiver)) method.trySetAccessible();
            return method.invoke(receiver, best.arguments());
        } catch (InvocationTargetException failure) {
            Throwable cause = failure.getCause();
            if (cause instanceof RuntimeException runtime) throw runtime;
            if (cause instanceof Error error) throw error;
            throw new IllegalStateException("Java API failed: " + member, cause);
        } catch (IllegalAccessException failure) {
            throw new IllegalStateException("Cannot access " + member, failure);
        }
    }

    private static Invocation match(ExportedMethod exported, Value[] args, PyClassConverter converter) {
        Method method = exported.method();
        Class<?>[] types = method.getParameterTypes();
        boolean varargs = method.isVarArgs();
        int fixed = varargs ? types.length - 1 : types.length;
        if (args.length < fixed || (!varargs && args.length != fixed)) return null;

        int cost = 0;
        Object[] converted = new Object[types.length];
        for (int i = 0; i < fixed; i++) {
            Match match = convert(types[i], args[i], converter);
            if (match == null) return null;
            cost += match.cost();
            converted[i] = match.value();
        }

        if (varargs) {
            Class<?> element = types[fixed].getComponentType();
            Object array = Array.newInstance(element, args.length - fixed);
            for (int i = fixed; i < args.length; i++) {
                Match match = convert(element, args[i], converter);
                if (match == null) return null;
                cost += match.cost();
                Array.set(array, i - fixed, match.value());
            }
            converted[fixed] = array;
            // Like Java, prefer an applicable fixed-arity overload.
            cost += 100 * (args.length + 1);
        }
        return new Invocation(exported, converted, cost);
    }

    static Object convertResult(Class<?> type, Value value, PyClassConverter converter) {
        if (type == void.class || type == Void.class) return null;
        Match match = convert(type, value, converter);
        if (match == null) throw new IllegalArgumentException("Python value is incompatible with " + type.getTypeName());
        return match.value();
    }

    private static Match convert(Class<?> type, Value value, PyClassConverter converter) {
        if (converter.host().isNone(value)) return type.isPrimitive() ? null : new Match(null, 3);
        if (ScriptValue.class.isAssignableFrom(type)) {
            ScriptValue wrapped = PyValueBridge.wrap(converter.host(), value);
            return type.isInstance(wrapped) ? new Match(wrapped, type == ScriptValue.class ? 6 : 2) : null;
        }
        if (type.isAnnotationPresent(FunctionalInterface.class) && value.canExecute()) {
            return new Match(converter.toFunctional(type, value), 3);
        }
        if (value.isNumber()) {
            Object natural = converter.number(value);
            Class<?> boxed = boxed(type);
            if (boxed == natural.getClass()) return new Match(natural, type.isPrimitive() ? 0 : 1);
            Match numeric = convertNumber(boxed, value);
            if (numeric != null) return numeric;
            return type.isInstance(natural) ? new Match(natural, 8) : null;
        }
        if (type == boolean.class && value.isBoolean()) return new Match(value.asBoolean(), 0);
        if ((type == char.class || type == Character.class) && value.isString()) {
            String string = value.asString();
            return string.length() == 1 ? new Match(string.charAt(0), 4) : null;
        }
        if (value.hasArrayElements() && type.isArray()) {
            int size = Math.toIntExact(value.getArraySize());
            Class<?> element = type.getComponentType();
            Object array = Array.newInstance(element, size);
            for (int i = 0; i < size; i++) {
                Match item = convert(element, value.getArrayElement(i), converter);
                if (item == null) return null;
                Array.set(array, i, item.value());
            }
            return new Match(array, 3);
        }
        if (value.hasArrayElements() && !type.isAssignableFrom(ArrayList.class)) return null;
        if (value.hasHashEntries() && !type.isAssignableFrom(java.util.LinkedHashMap.class)) return null;
        Object nativeValue = converter.toJava(value);
        if (!type.isInstance(nativeValue)) return null;
        return new Match(nativeValue, type == nativeValue.getClass() ? 0 : 8);
    }

    private static Class<?> boxed(Class<?> type) {
        if (type == byte.class) return Byte.class;
        if (type == short.class) return Short.class;
        if (type == int.class) return Integer.class;
        if (type == long.class) return Long.class;
        if (type == float.class) return Float.class;
        if (type == double.class) return Double.class;
        return type;
    }

    private static Match convertNumber(Class<?> type, Value value) {
        if (type == Long.class && value.fitsInLong()) return new Match(value.asLong(), 2);
        if (type == Double.class && value.fitsInDouble()) return new Match(value.asDouble(), 3);
        if (type == BigInteger.class && value.fitsInBigInteger()) return new Match(value.asBigInteger(), 4);
        if (type == Integer.class && value.fitsInInt()) return new Match(value.asInt(), 4);
        if (type == Short.class && value.fitsInShort()) return new Match(value.asShort(), 5);
        if (type == Byte.class && value.fitsInByte()) return new Match(value.asByte(), 6);
        if (type == Float.class && value.fitsInFloat()) return new Match(value.asFloat(), 5);
        return null;
    }

    Object get(Object target, String name, PyClassConverter converter) {
        ExportedField exported = fields.get(name);
        converter.checkSecurity(exported.api(), name);
        try {
            Field field = exported.field();
            Object receiver = Modifier.isStatic(field.getModifiers()) ? null : target;
            if (!field.canAccess(receiver)) field.trySetAccessible();
            return field.get(receiver);
        } catch (IllegalAccessException failure) {
            throw new IllegalStateException("Cannot read " + name, failure);
        }
    }

    void set(Object target, String name, Value value, PyClassConverter converter) {
        ExportedField exported = fields.get(name);
        converter.checkSecurity(exported.api(), name);
        Field field = exported.field();
        if (Modifier.isFinal(field.getModifiers())) throw new IllegalArgumentException("Read-only field: " + name);
        Object converted = convertResult(field.getType(), value, converter);
        try {
            Object receiver = Modifier.isStatic(field.getModifiers()) ? null : target;
            if (!field.canAccess(receiver)) field.trySetAccessible();
            field.set(receiver, converted);
        } catch (IllegalAccessException failure) {
            throw new IllegalStateException("Cannot write " + name, failure);
        }
    }
}
