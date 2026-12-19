package cn.kycraft.lattice.shader.v8;

import cn.kycraft.lattice.shader.BoolExpr;
import cn.kycraft.lattice.shader.FloatArrayExpr;
import cn.kycraft.lattice.shader.FloatExpr;
import cn.kycraft.lattice.shader.FragmentShaderBuilder;
import cn.kycraft.lattice.shader.IntExpr;
import cn.kycraft.lattice.shader.Mat2Expr;
import cn.kycraft.lattice.shader.Mat3Expr;
import cn.kycraft.lattice.shader.Mat4Expr;
import cn.kycraft.lattice.shader.Sampler2DExpr;
import cn.kycraft.lattice.shader.ShaderExpression;
import cn.kycraft.lattice.shader.ShaderParameter;
import cn.kycraft.lattice.shader.ShaderParameterRange;
import cn.kycraft.lattice.shader.ShaderParameterSchema;
import cn.kycraft.lattice.shader.ShaderParameterType;
import cn.kycraft.lattice.shader.ShaderProgram;
import cn.kycraft.lattice.shader.ShaderStructField;
import cn.kycraft.lattice.shader.ShaderStructType;
import cn.kycraft.lattice.shader.ShaderSwitchBuilder;
import cn.kycraft.lattice.shader.ShaderType;
import cn.kycraft.lattice.shader.ShaderValueType;
import cn.kycraft.lattice.shader.ShaderVariable;
import cn.kycraft.lattice.shader.StructExpr;
import cn.kycraft.lattice.shader.Vec2Expr;
import cn.kycraft.lattice.shader.Vec3Expr;
import cn.kycraft.lattice.shader.Vec4Expr;
import cn.kycraft.lattice.shader.VertexShaderBuilder;
import com.caoccao.javet.exceptions.JavetException;
import com.caoccao.javet.interop.V8Runtime;
import com.caoccao.javet.interop.V8Scope;
import com.caoccao.javet.interop.callback.IJavetDirectCallable;
import com.caoccao.javet.interop.callback.JavetCallbackContext;
import com.caoccao.javet.interop.callback.JavetCallbackType;
import com.caoccao.javet.values.V8Value;
import com.caoccao.javet.values.primitive.V8ValueBoolean;
import com.caoccao.javet.values.primitive.V8ValueNumber;
import com.caoccao.javet.values.primitive.V8ValueString;
import com.caoccao.javet.values.reference.V8ValueArray;
import com.caoccao.javet.values.reference.V8ValueFunction;
import com.caoccao.javet.values.reference.V8ValueObject;

import java.lang.reflect.Array;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

/** Per-compilation bindings. Never expose a Java class, reflection proxy or general object converter. */
final class ShaderDslBindings implements AutoCloseable {
    private static final String HANDLE = "lattice.shader";
    private static final Map<String, Class<?>> GLOBALS = Map.of(
            "Shader", ShaderProgram.class,
            "ShaderParameter", ShaderParameter.class,
            "ShaderParameterType", ShaderParameterType.class,
            "ShaderStructType", ShaderStructType.class,
            "ShaderType", ShaderType.class
    );
    private static final Set<Class<?>> DSL_TYPES = Set.of(
            ShaderProgram.class, ShaderProgram.Kind.class,
            ShaderParameter.class, ShaderParameter.Builder.class, ShaderParameterType.class,
            ShaderParameterRange.class, ShaderParameterSchema.class,
            ShaderStructType.class, ShaderStructType.Builder.class, ShaderStructField.class,
            ShaderSwitchBuilder.class, ShaderVariable.class, ShaderValueType.class, ShaderType.class,
            FragmentShaderBuilder.class, VertexShaderBuilder.class, ShaderExpression.class,
            FloatExpr.class, IntExpr.class, BoolExpr.class,
            Vec2Expr.class, Vec3Expr.class, Vec4Expr.class,
            Mat2Expr.class, Mat3Expr.class, Mat4Expr.class,
            StructExpr.class, FloatArrayExpr.class, Sampler2DExpr.class
    );

    private record Binding(V8ValueObject owner, String name) {}

    private final V8Runtime runtime;
    private final List<Binding> callbacks = new ArrayList<>();
    private final V8Scope scope;
    private final Map<Class<?>, V8ValueObject> prototypes = new HashMap<>();
    private final Map<Object, V8ValueObject> wrappers = new IdentityHashMap<>();
    private final List<Object> targets = new ArrayList<>();

    ShaderDslBindings(V8Runtime runtime) {
        this.runtime = runtime;
        this.scope = runtime.getV8Scope();
    }

    void install(Map<String, String> snippets) throws JavetException {
        V8ValueObject global = runtime.getGlobalObject();
        for (Map.Entry<String, Class<?>> entry : GLOBALS.entrySet()) {
            Class<?> type = entry.getValue();
            V8ValueObject api = scope.createV8ValueObject();
            bindMethods(api, type, true);
            if (type.isEnum()) {
                for (Object constant : type.getEnumConstants()) {
                    api.set(((Enum<?>) constant).name(), wrap(constant));
                }
            }
            global.set(entry.getKey(), api);
        }
        IJavetDirectCallable.NoThisAndResult<Exception> glsl = args -> {
            if (args == null || args.length != 1 || !(args[0] instanceof V8ValueString name)) {
                throw new IllegalArgumentException("glsl requires one source name");
            }
            String source = snippets.get(name.getValue());
            if (source == null) throw new IllegalArgumentException("Unknown GLSL source: " + name.getValue());
            return runtime.createV8ValueString(source);
        };
        bind(global, new JavetCallbackContext("glsl", JavetCallbackType.DirectCallNoThisAndResult, glsl));
    }

    private void bind(V8ValueObject owner, JavetCallbackContext callback) throws JavetException {
        owner.bindFunction(callback);
        callbacks.add(new Binding(owner, callback.getName()));
    }

    @Override
    public void close() throws JavetException {
        // Top-level JS variables can keep prototypes live. Unbind before releasing their JNI handles.
        try (scope) {
            for (Binding callback : callbacks) callback.owner().unbindFunction(callback.name());
        }
        runtime.lowMemoryNotification();
    }

    // Private V8 properties are inaccessible to JS. Ordinary objects cannot claim a builder or program ID.
    Object unwrap(V8Value value) throws JavetException {
        if (!(value instanceof V8ValueObject object)) return null;
        Integer index = object.getPrivatePropertyInteger(HANDLE);
        return index == null ? null : targets.get(index);
    }

    /** The scope owns the canonical handles; callback results must use separate JNI references. */
    private V8Value wrap(Object value) throws JavetException {
        if (value == null || value instanceof String || value instanceof Boolean || value instanceof Number) {
            return runtime.toV8Value(value);
        }
        if (value instanceof Object[] array) value = Arrays.asList(array);
        if (value instanceof List<?> list) {
            V8ValueArray array = scope.createV8ValueArray();
            for (int i = 0; i < list.size(); i++) array.set(i, wrap(list.get(i)));
            return array;
        }
        V8ValueObject wrapper = wrappers.get(value);
        if (wrapper != null) return wrapper;
        Class<?> type = value.getClass();
        wrapper = scope.createV8ValueObject();
        if (DSL_TYPES.contains(type)) {
            V8ValueObject prototype = prototypes.get(type);
            if (prototype == null) {
                prototype = scope.createV8ValueObject();
                bindMethods(prototype, type, false);
                prototypes.put(type, prototype);
            }
            // setPrototype() writes the JS property named "prototype", not the object's [[Prototype]].
            runtime.getV8Internal().objectSetPrototype(wrapper, prototype);
        }
        wrapper.setPrivateProperty(HANDLE, targets.size());
        targets.add(value);
        wrappers.put(value, wrapper);
        return wrapper;
    }

    private void bindMethods(V8ValueObject api, Class<?> type, boolean statics) throws JavetException {
        Map<String, List<Method>> methods = new HashMap<>();
        for (Method method : type.getMethods()) {
            // Include inherited stage/expr operations, but not Object, Enum or other Java APIs.
            if (!method.getDeclaringClass().getPackageName().equals(ShaderProgram.class.getPackageName())
                    || Modifier.isStatic(method.getModifiers()) != statics || method.isSynthetic()) continue;
            methods.computeIfAbsent(method.getName(), key -> new ArrayList<>()).add(method);
        }
        for (Map.Entry<String, List<Method>> entry : methods.entrySet()) {
            List<Method> overloads = entry.getValue();
            // uniformMatN(name) supplies the identity, unlike uniformMatN(name, float...).
            overloads.sort(Comparator.comparing(Method::isVarArgs));
            IJavetDirectCallable.ThisAndResult<Exception> callback = (receiver, args) -> {
                Object target = statics ? null : unwrap(receiver);
                if (!statics && !type.isInstance(target)) throw new IllegalArgumentException("Invalid DSL receiver");
                for (Method method : overloads) {
                    Object[] parameters = arguments(method, args == null ? new V8Value[0] : args);
                    if (parameters == null) continue;
                    Object result = method.invoke(target, parameters);
                    if (method.getReturnType() == void.class) return runtime.createV8ValueUndefined();
                    return wrap(result).toClone();
                }
                throw new IllegalArgumentException("No matching overload for " + type.getSimpleName() + "." + entry.getKey());
            };
            bind(api, new JavetCallbackContext(entry.getKey(), JavetCallbackType.DirectCallThisAndResult, callback));
        }
    }

    /** Returns null for a non-matching overload, before any builder or callback is invoked. */
    private Object[] arguments(Method method, V8Value[] args) throws JavetException {
        Class<?>[] types = method.getParameterTypes();
        int fixed = method.isVarArgs() ? types.length - 1 : types.length;
        if (args.length < fixed || (!method.isVarArgs() && args.length != fixed)) return null;
        Object[] converted = new Object[types.length];
        for (int i = 0; i < fixed; i++) {
            converted[i] = convert(types[i], args[i]);
            if (converted[i] == null) return null;
        }
        if (method.isVarArgs()) {
            Class<?> element = types[fixed].componentType();
            if (args.length == fixed + 1 && args[fixed] instanceof V8ValueArray array) {
                converted[fixed] = convertArray(element, array);
                return converted[fixed] == null ? null : converted;
            }
            Object tail = Array.newInstance(element, args.length - fixed);
            for (int i = fixed; i < args.length; i++) {
                Object item = convert(element, args[i]);
                if (item == null) return null;
                Array.set(tail, i - fixed, item);
            }
            converted[fixed] = tail;
        }
        return converted;
    }

    // Also accept a single JS array in place of spread arguments. Validate before allocating
    // the Java array: a sparse JS array's declared length can be much larger than its contents.
    private Object convertArray(Class<?> element, V8ValueArray array) throws JavetException {
        int length = array.getLength();
        if (length < 0) return null;
        List<Object> items = new ArrayList<>();
        for (int i = 0; i < length; i++) {
            try (V8Value value = array.get(i)) {
                Object item = convert(element, value);
                if (item == null) return null;
                items.add(item);
            }
        }
        Object result = Array.newInstance(element, length);
        for (int i = 0; i < length; i++) Array.set(result, i, items.get(i));
        return result;
    }

    private Object convert(Class<?> type, V8Value value) throws JavetException {
        if (value instanceof V8ValueString text && type == String.class) return text.getValue();
        if (value instanceof V8ValueBoolean flag && type == boolean.class) return flag.getValue();
        if (value instanceof V8ValueNumber<?> numeric && numeric.getValue() instanceof Number number) {
            if (type == Number.class) return number;
            if (type == float.class) return number.floatValue();
            if (type == double.class) return number.doubleValue();
            if (type == int.class && number.doubleValue() == number.intValue()) return number.intValue();
            return null;
        }
        if (value instanceof V8ValueFunction function) {
            if (type == Consumer.class) return (Consumer<Object>) arg -> call(function, arg);
            if (type == Runnable.class) return (Runnable) () -> call(function, null);
        }
        Object target = unwrap(value);
        return type.isInstance(target) ? target : null;
    }

    // All DSL callbacks are synchronous: Javet owns the function for the duration of this call.
    private void call(V8ValueFunction function, Object argument) {
        try {
            if (argument == null) function.callVoid(null);
            else function.callVoid(null, wrap(argument));
        } catch (JavetException error) {
            throw new IllegalArgumentException(error.getMessage(), error);
        }
    }
}
