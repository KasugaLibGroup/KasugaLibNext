package cn.kycraft.lattice.slp.graalpy.converter;

import org.graalvm.polyglot.Value;
import org.graalvm.polyglot.proxy.ProxyArray;
import org.graalvm.polyglot.proxy.ProxyExecutable;
import org.graalvm.polyglot.proxy.ProxyObject;

/**
 * Exposes one Java host object to Python as a {@link ProxyObject}.
 *
 * <p>Graal calls {@code getMember} for every attribute access, so exposure is decided here rather
 * than by {@code HostAccess} — which is why the engine can run with {@code HostAccess.NONE} and
 * still hand scripts a working {@code Game} object. Only members {@link PyClassAccessor} collected
 * from {@code @Api(export = true)} are visible; everything else reports {@code hasMember == false},
 * which Python surfaces as {@code AttributeError}.
 *
 * <p>Methods come back as {@link ProxyExecutable} values so Python can call them; fields come back
 * as converted values and are written back through {@code putMember}. The original Java instance is
 * reachable via {@link #target()}, which is how {@link PyClassConverter} recovers a host object when
 * a script passes one back into a Java API.
 */
public class PyHostObject implements ProxyObject {

    private final Object target;
    private final PyClassAccessor accessor;
    private final PyClassConverter converter;

    PyHostObject(Object target, PyClassAccessor accessor, PyClassConverter converter) {
        this.target = target;
        this.accessor = accessor;
        this.converter = converter;
    }

    /** The Java instance this proxy wraps. */
    public Object target() {
        return target;
    }

    @Override
    public Object getMember(String name) {
        if (accessor.isField(name)) {
            return converter.toPython(accessor.get(target, name, converter));
        }
        if (accessor.isMethod(name)) {
            return (ProxyExecutable) arguments -> converter.toPython(accessor.invoke(target, name, arguments, converter));
        }
        return null;
    }

    @Override
    public Object getMemberKeys() {
        return ProxyArray.fromArray(accessor.exportedNames().toArray());
    }

    @Override
    public boolean hasMember(String name) {
        return accessor.isField(name) || accessor.isMethod(name);
    }

    @Override
    public void putMember(String name, Value value) {
        if (!accessor.isField(name)) {
            throw new RuntimeException("Cannot assign to non-field member: " + name);
        }
        accessor.set(target, name, value, converter);
    }

    @Override
    public boolean removeMember(String name) {
        // Host objects keep their shape; removing a member would not survive the next getMember.
        return false;
    }

    @Override
    public String toString() {
        return target.getClass().getName() + "@" + Integer.toHexString(System.identityHashCode(target));
    }
}
