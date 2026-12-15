package cn.kycraft.lattice.slp.javet.converter;

import com.caoccao.javet.exceptions.JavetException;
import com.caoccao.javet.interop.V8Runtime;
import com.caoccao.javet.interop.callback.IJavetDirectCallable;
import com.caoccao.javet.interop.callback.JavetCallbackContext;
import com.caoccao.javet.interop.callback.JavetCallbackType;
import com.caoccao.javet.interop.converters.JavetObjectConverter;
import com.caoccao.javet.utils.JavetResourceUtils;
import com.caoccao.javet.values.V8Value;
import com.caoccao.javet.values.reference.V8ValueFunction;
import com.caoccao.javet.values.reference.V8ValueObject;
import cn.kycraft.lattice.scripting.ScriptEngine;
import cn.kycraft.lattice.scripting.security.SecurityEngineFeature;
import cn.kycraft.lattice.scripting.value.ReusableScriptHandle;
import cn.kycraft.lattice.scripting.value.ScriptValue;
import cn.kycraft.lattice.slp.javet.value.JavetValue;
import cn.kycraft.lattice.slp.javet.value.JavetValueBridge;
import lombok.Setter;

import java.lang.ref.ReferenceQueue;
import java.lang.ref.WeakReference;
import java.math.BigInteger;
import java.util.LinkedHashMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

public class FastJavetClassConverter extends JavetObjectConverter {
    private final V8Runtime v8Runtime;
    private final ScriptConverter scriptConverter;
    private final LinkedHashMap<ReusableScriptHandle, V8ValueObject> reusableHandles = new LinkedHashMap<>(16, 0.75f, true);
    @Setter
    private SecurityEngineFeature securityFeature;
    @Setter
    private ScriptEngine engine;

    public FastJavetClassConverter(V8Runtime v8Runtime){
        this.v8Runtime = v8Runtime;
        scriptConverter = new ScriptConverter(this);
    }
    public ConcurrentHashMap<Class<?>, V8ValueObject> classTypeCache = new ConcurrentHashMap<>();

    public ConcurrentHashMap<Class<?>, ClassAccessor> accessors = new ConcurrentHashMap<>();


    public V8ValueObject getClassPrototype(Class<?> prototype) throws JavetException {
        if(classTypeCache.containsKey(prototype))
            return classTypeCache.get(prototype);
        V8ValueObject prototypeObject = v8Runtime.createV8ValueObject();

        ClassAccessor accessor = ClassAccessor.collect(v8Runtime, this, prototype);
        accessor.setSecurityFeature(securityFeature);
        accessor.setEngine(engine);
        accessors.put(prototype, accessor);

        accessor.bindPrototypeTo(v8Runtime, this, prototypeObject);

        classTypeCache.put(prototype, prototypeObject);

        return prototypeObject;
    }


    private final AtomicInteger nextObjectId = new AtomicInteger();
    private final ReferenceQueue<Object> retiredObjects = new ReferenceQueue<>();
    private final ConcurrentHashMap<Integer, ObjectReference> cachedObjects = new ConcurrentHashMap<>();

    @SuppressWarnings("unchecked")
    @Override
    protected <T extends V8Value> T toV8Value(V8Runtime v8Runtime, Object object, int depth) throws JavetException {
        switch (object) {
            case null -> {
                return (T) v8Runtime.createV8ValueNull();
            }
            case JavetValue<?> value -> {
                return value.getDelegate().toClone();
            }
            case ScriptValue scriptValue -> {
                return this.scriptConverter.toV8Value(v8Runtime, scriptValue, depth);
            }
            case V8Value value -> {
                return value.toClone();
            }
            default -> {
            }
        }

        if (object instanceof ReusableScriptHandle handle) return (T) exposeReusableHandle(handle);

        if(
                object instanceof int[] ||
                        object instanceof float[] ||
                        object instanceof double[] ||
                        object instanceof long[] ||
                        object instanceof short[] ||
                        object instanceof byte[] ||
                        object instanceof String ||
                        object instanceof Boolean ||
                        object instanceof Byte ||
                        object instanceof Short ||
                        object instanceof Integer ||
                        object instanceof Long ||
                        object instanceof Float ||
                        object instanceof Double ||
                        object instanceof Character ||
                        object instanceof BigInteger
        ){
            // Directly convert to V8Value, no need to process
            return super.toV8Value(v8Runtime, object, depth);
        }
        T v8Value = super.toV8Value(v8Runtime, object, depth);

        if (v8Value != null && !(v8Value.isUndefined())) {
            if(v8Value instanceof V8ValueObject v8ValueObject){
                attachGcTracker(v8ValueObject, object, true);
            }
            return v8Value;
        }

        return (T) exposeHostObject(object);
    }

    private V8ValueObject exposeReusableHandle(ReusableScriptHandle handle) throws JavetException {
        V8ValueObject cached = reusableHandles.get(handle);
        if (cached != null) return cached.toClone();
        V8ValueObject exposed = exposeHostObject(handle);
        reusableHandles.put(handle, exposed.toClone());
        // Scripts can retain an evicted wrapper. Closing this reference only releases the cache's hold.
        if (reusableHandles.size() > 1024) JavetResourceUtils.safeClose(reusableHandles.pollFirstEntry().getValue());
        return exposed;
    }

    private V8ValueObject exposeHostObject(Object object) throws JavetException {
        Class<?> type = object.getClass();
        V8ValueObject prototype = getClassPrototype(type);
        V8ValueObject exposed = accessors.get(type).createObject(object, this, v8Runtime);
        attachGcTracker(exposed, object, false);
        exposed.set("__proto__", prototype);
        return exposed;
    }

    public void releaseCachedReferences() {
        for (V8ValueObject handle : reusableHandles.values()) JavetResourceUtils.safeClose(handle);
        reusableHandles.clear();
        for (V8ValueObject prototype : classTypeCache.values()) JavetResourceUtils.safeClose(prototype);
        classTypeCache.clear();
        accessors.clear();
    }

    private void attachGcTracker(V8ValueObject v8ValueObject, Object object, boolean snapshot) throws JavetException {
        // Javet buffers child handles until the parent is populated. Those handles must remain strong
        // through the conversion, including between allocations that can trigger a V8 collection.
        collectRetiredObjects();
        int id;
        do {
            id = nextObjectId.incrementAndGet();
        } while (cachedObjects.putIfAbsent(id, new ObjectReference(id, object, retiredObjects)) != null);
        v8ValueObject.setPrivateProperty("Lattice#Address", id);
        JavetCallbackContext tracker = new JavetCallbackContext(
                "__nGCTracker__",
                JavetCallbackType.DirectCallNoThisAndResult,
                (IJavetDirectCallable.NoThisAndResult<?>) (V8Value ...value) -> {
                    return toV8Value(v8Runtime, object);
                }
        );
        if (snapshot) {
            // Native collections are ordinary script data, including when a snapshot is passed back into the game API.
            try (V8ValueFunction function = v8Runtime.createV8ValueFunction(tracker)) {
                v8ValueObject.setPrivateProperty("Lattice#KeepAlive", function);
            }
        } else {
            v8ValueObject.bindFunction(tracker);
        }
    }

    private void collectRetiredObjects() {
        ObjectReference reference;
        while ((reference = (ObjectReference) retiredObjects.poll()) != null) {
            cachedObjects.remove(reference.id, reference);
        }
    }

    @SuppressWarnings("unchecked")
    @Override
    protected <T> T toObject(V8Value v8Value, int depth) throws JavetException {
        if(v8Value instanceof V8ValueObject object){
            if(object.hasPrivateProperty("Lattice#Address")){
                int address = object.getPrivatePropertyInteger("Lattice#Address");
                ObjectReference reference = cachedObjects.get(address);
                if (reference != null) return (T) reference.get();
            }
            // A plain JS object (no Java-proxy address): preserve it as a live ScriptValue reference
            // (a fresh strong handle to the SAME underlying V8 object) rather than snapshot-copying it to
            // a Map. This keeps object identity across the boundary, so JS-side mutations stay visible to
            // Java holders (e.g. an FSM owner passed from JS) and writes made through the round-tripped
            // reference propagate back. Arrays/primitives/functions are distinct V8Value types and take
            // their own paths; only plain objects are affected.
            return (T) JavetValueBridge.wrap(object.toClone());
        }
        T parentConvertResult = super.toObject(v8Value, depth);
        if(parentConvertResult instanceof V8Value){
            return (T) JavetValueBridge.wrap(v8Value);
        }
        return parentConvertResult;
    }

    public Object getNativeObject(V8ValueObject object) throws JavetException {
        Object idObj = object.getPrivatePropertyPrimitive("Lattice#Address");
        if(!(idObj instanceof Integer id)){
            throw new RuntimeException("Invalid Innvocation");
        }
        ObjectReference reference = cachedObjects.get(id);
        return reference == null ? null : reference.get();
    }

    public int getObjectCount() {
        collectRetiredObjects();
        int size = 0;
        for (WeakReference<Object> value : cachedObjects.values()) {
            if(value.get() != null)
                size ++;
        }
        return size;
    }

    private static final class ObjectReference extends WeakReference<Object> {
        private final int id;

        private ObjectReference(int id, Object value, ReferenceQueue<Object> queue) {
            super(value, queue);
            this.id = id;
        }
    }
}
