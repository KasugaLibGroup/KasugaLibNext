package cn.kycraft.lattice.slp.graalpy.converter;

import cn.kycraft.lattice.scripting.ScriptEngine;
import cn.kycraft.lattice.scripting.security.Api;
import cn.kycraft.lattice.scripting.security.SecurityEngineFeature;
import cn.kycraft.lattice.scripting.value.ReusableScriptHandle;
import cn.kycraft.lattice.scripting.value.ScriptPrimitive;
import cn.kycraft.lattice.scripting.value.ScriptValue;
import cn.kycraft.lattice.slp.graalpy.GraalPyHost;
import cn.kycraft.lattice.slp.graalpy.value.PyValue;
import cn.kycraft.lattice.slp.graalpy.value.PyValueBridge;
import org.graalvm.polyglot.Context;
import org.graalvm.polyglot.Value;
import org.graalvm.polyglot.proxy.Proxy;

import java.lang.reflect.Array;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Converts values across one context's Java API boundary. */
public final class PyClassConverter {
    private final Context context;
    private final GraalPyHost host;
    private final Map<Class<?>, PyClassAccessor> accessors = new HashMap<>();
    private final Map<ReusableScriptHandle, Value> reusableProxies = new IdentityHashMap<>();

    private SecurityEngineFeature securityFeature;
    private ScriptEngine engine;

    public PyClassConverter(Context context, GraalPyHost host) {
        this.context = context;
        this.host = host;
    }

    public void setSecurityFeature(SecurityEngineFeature securityFeature) {
        this.securityFeature = securityFeature;
    }

    public void setEngine(ScriptEngine engine) {
        this.engine = engine;
    }

    public GraalPyHost host() {
        return host;
    }

    void checkSecurity(Api api, String member) {
        boolean allowed = securityFeature != null && engine != null
                ? securityFeature.check(engine, api) : api.conditions().length == 0;
        if (!allowed) throw new SecurityException("Security check denied: " + member);
    }

    public Object toPython(Object object) {
        return toPython(object, new IdentityHashMap<>());
    }

    private Object toPython(Object object, IdentityHashMap<Object, Value> converted) {
        if (object == null) return host.noneValue();
        if (object instanceof PyValue value) {
            if (value.host() != host) throw new IllegalArgumentException("Value belongs to another Python context");
            return value.delegate();
        }
        if (object instanceof ScriptPrimitive primitive) {
            try {
                return toPython(primitive.getValue(), converted);
            } catch (cn.kycraft.lattice.scripting.ScriptException failure) {
                throw new IllegalArgumentException("Cannot convert script primitive", failure);
            }
        }
        if (object instanceof ScriptValue) throw new IllegalArgumentException("Value belongs to another script engine");
        if (object instanceof ReusableScriptHandle handle) {
            return reusableProxies.computeIfAbsent(handle, this::wrapHostObject);
        }
        if (object instanceof Value || object instanceof Proxy) return object;
        if (object instanceof Character character) return character.toString();
        if (object instanceof BigInteger integer) return host.integer(integer);
        if (object instanceof String || object instanceof Boolean || object instanceof Byte
                || object instanceof Short || object instanceof Integer || object instanceof Long
                || object instanceof Float || object instanceof Double) return object;

        Value existing = converted.get(object);
        if (existing != null) return existing;
        if (object instanceof Map<?, ?> map) {
            Value dict = host.newDict();
            converted.put(object, dict);
            for (Map.Entry<?, ?> entry : map.entrySet()) {
                dict.putHashEntry(toPython(entry.getKey(), converted), toPython(entry.getValue(), converted));
            }
            return dict;
        }
        if (object instanceof List<?> list) {
            Value array = host.newList();
            converted.put(object, array);
            for (Object item : list) host.append(array, toPython(item, converted));
            return array;
        }
        if (object.getClass().isArray()) {
            Value array = host.newList();
            converted.put(object, array);
            int length = Array.getLength(object);
            for (int i = 0; i < length; i++) host.append(array, toPython(Array.get(object, i), converted));
            return array;
        }
        return wrapHostObject(object);
    }

    private Value wrapHostObject(Object object) {
        PyClassAccessor accessor = accessors.computeIfAbsent(object.getClass(), PyClassAccessor::new);
        return context.asValue(new PyHostObject(object, accessor, this));
    }

    public Object toJava(Value value) {
        return toJava(value, new HashMap<>());
    }

    private Object toJava(Value value, Map<Value, Object> converted) {
        if (host.isNone(value)) return null;
        if (value.isProxyObject() && value.asProxyObject() instanceof PyHostObject object) return object.target();
        if (value.isBoolean()) return value.asBoolean();
        if (value.isString()) return value.asString();
        if (value.isNumber()) return number(value);

        Object existing = converted.get(value);
        if (existing != null) return existing;
        if (value.hasArrayElements()) {
            int size = Math.toIntExact(value.getArraySize());
            List<Object> result = new ArrayList<>(size);
            converted.put(value, result);
            for (int i = 0; i < size; i++) result.add(toJava(value.getArrayElement(i), converted));
            return result;
        }
        if (value.hasHashEntries()) {
            Map<Object, Object> result = new LinkedHashMap<>();
            converted.put(value, result);
            Value keys = value.getHashKeysIterator();
            while (keys.hasIteratorNextElement()) {
                Value key = keys.getIteratorNextElement();
                result.put(toJava(key, converted), toJava(value.getHashValue(key), converted));
            }
            return result;
        }
        return PyValueBridge.wrap(host, value);
    }

    Number number(Value value) {
        return host.number(value);
    }

    public void release() {
        reusableProxies.clear();
        accessors.clear();
    }

    Object toFunctional(Class<?> interfaceType, Value callable) {
        return java.lang.reflect.Proxy.newProxyInstance(interfaceType.getClassLoader(), new Class<?>[]{interfaceType},
                (proxy, method, arguments) -> {
                    if (method.getDeclaringClass() == Object.class) {
                        return switch (method.getName()) {
                            case "equals" -> proxy == arguments[0];
                            case "hashCode" -> System.identityHashCode(proxy);
                            case "toString" -> "Python callback for " + interfaceType.getName();
                            default -> throw new IllegalStateException(method.toString());
                        };
                    }
                    if (method.isDefault()) return java.lang.reflect.InvocationHandler.invokeDefault(proxy, method, arguments);
                    Object[] payload = new Object[arguments == null ? 0 : arguments.length];
                    for (int i = 0; i < payload.length; i++) payload[i] = toPython(arguments[i]);
                    return PyClassAccessor.convertResult(method.getReturnType(), callable.execute(payload), this);
                });
    }
}
