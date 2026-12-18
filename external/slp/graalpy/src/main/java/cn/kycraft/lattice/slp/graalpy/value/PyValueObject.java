package cn.kycraft.lattice.slp.graalpy.value;

import cn.kycraft.lattice.scripting.ScriptException;
import cn.kycraft.lattice.scripting.value.ScriptObject;
import cn.kycraft.lattice.scripting.value.ScriptValue;
import cn.kycraft.lattice.slp.graalpy.GraalPyHost;
import org.graalvm.polyglot.Value;

import java.util.ArrayList;
import java.util.List;

/**
 * A Python object with attribute-style members: a module, a class instance, or a {@code dict}.
 *
 * <p>The two carrier kinds are read differently, because Graal exposes a Python {@code dict}'s
 * <em>methods</em> as its members rather than its items. {@code getMemberKeys()} on a dict returns
 * {@code [pop, fromkeys, setdefault, keys, ...]}, not the keys, and {@code getMember("someKey")}
 * returns null for a key that is really there. So {@link #getObjectKeys()} and {@link #getMember}
 * branch on {@code hasHashEntries()} and use the hash API for dicts, falling back to the member API
 * for modules and instances.
 */
public class PyValueObject extends PyValue implements ScriptObject {

    public PyValueObject(GraalPyHost host, Value delegate) {
        super(host, delegate);
    }

    /** True when this wrapper is backed by a Python {@code dict} rather than an object/module. */
    public boolean isDict() {
        return delegate.hasHashEntries();
    }

    @Override
    public ScriptValue getMember(ScriptValue key) throws ScriptException {
        try {
            Value found = isDict()
                    ? delegate.getHashValue(PyValueBridge.payload(host, key))
                    : delegate.getMember(requireKeyName(key));
            return PyValueBridge.wrap(host, found);
        } catch (RuntimeException e) {
            throw new ScriptException(e);
        }
    }

    @Override
    public ScriptValue setMember(ScriptValue key, ScriptValue member) throws ScriptException {
        Object payload = PyValueBridge.payload(host, member);
        try {
            if (isDict()) {
                delegate.putHashEntry(PyValueBridge.payload(host, key), payload);
            } else {
                delegate.putMember(requireKeyName(key), payload);
            }
        } catch (RuntimeException e) {
            throw new ScriptException(e);
        }
        return this;
    }

    @Override
    public ScriptValue[] getObjectKeys() throws ScriptException {
        List<ScriptValue> names = new ArrayList<>();
        try {
            if (isDict()) {
                Value keys = delegate.getHashKeysIterator();
                while (keys.hasIteratorNextElement()) {
                    names.add(PyValueBridge.wrap(host, keys.getIteratorNextElement()));
                }
            } else {
                for (String name : delegate.getMemberKeys()) names.add(new PyValuePrimitive(host, host.string(name)));
            }
        } catch (RuntimeException e) {
            throw new ScriptException(e);
        }
        return names.toArray(ScriptValue[]::new);
    }

    @Override
    public void remove(ScriptValue key) throws ScriptException {
        try {
            if (isDict()) {
                delegate.removeHashEntry(PyValueBridge.payload(host, key));
            } else {
                delegate.removeMember(requireKeyName(key));
            }
        } catch (RuntimeException e) {
            throw new ScriptException(e);
        }
    }

    private String requireKeyName(ScriptValue key) throws ScriptException {
        if (key == null) throw new ScriptException(new IllegalArgumentException("null member key"));
        if (key instanceof PyValue py && py.delegate().isString()) return py.delegate().asString();
        return key.asString();
    }

    @Override
    public PyValueObject cloneValue() {
        return this;
    }
}