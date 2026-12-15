package cn.kycraft.lattice.slp.graalpy.value;

import cn.kycraft.lattice.scripting.ScriptException;
import cn.kycraft.lattice.scripting.value.ScriptPrimitive;
import cn.kycraft.lattice.slp.graalpy.GraalPyHost;
import org.graalvm.polyglot.Value;

import java.math.BigInteger;

/**
 * A Python scalar: {@code None}, {@code bool}, {@code int}, {@code float}, {@code str}, {@code bytes}
 * or any other non-container value.
 *
 * <p>Python integers are unbounded, so {@link #getValue()} returns a {@link BigInteger} when the
 * value does not fit a {@code long} rather than saturating or throwing.
 */
public class PyValuePrimitive extends PyValue implements ScriptPrimitive {

    public PyValuePrimitive(GraalPyHost host, Value delegate) {
        super(host, delegate);
    }

    @Override
    public double asDouble() throws ScriptException {
        try {
            return delegate.fitsInDouble() ? delegate.asDouble() : delegate.asBigInteger().doubleValue();
        } catch (RuntimeException e) {
            throw new ScriptException(e);
        }
    }

    @Override
    public int asInt() throws ScriptException {
        try {
            return delegate.asInt();
        } catch (RuntimeException e) {
            throw new ScriptException(e);
        }
    }

    @Override
    public long asLong() throws ScriptException {
        try {
            return delegate.asLong();
        } catch (RuntimeException e) {
            throw new ScriptException(e);
        }
    }

    @Override
    public short asShort() throws ScriptException {
        try {
            return delegate.asShort();
        } catch (RuntimeException failure) {
            throw new ScriptException(failure);
        }
    }

    @Override
    public byte asByte() throws ScriptException {
        try {
            return delegate.asByte();
        } catch (RuntimeException failure) {
            throw new ScriptException(failure);
        }
    }

    @Override
    public Object getValue() throws ScriptException {
        try {
            if (host.isNone(delegate)) return null;
            if (delegate.isBoolean()) return delegate.asBoolean();
            if (delegate.isNumber()) return host.number(delegate);
            return delegate.asString();
        } catch (RuntimeException e) {
            throw new ScriptException(e);
        }
    }

    @Override
    public PyValuePrimitive cloneValue() {
        return this;
    }
}