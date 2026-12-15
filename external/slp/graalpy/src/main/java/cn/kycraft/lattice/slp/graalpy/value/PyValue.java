package cn.kycraft.lattice.slp.graalpy.value;

import cn.kycraft.lattice.scripting.ScriptException;
import cn.kycraft.lattice.scripting.value.ScriptReference;
import cn.kycraft.lattice.scripting.value.ScriptValue;
import cn.kycraft.lattice.slp.graalpy.GraalPyHost;
import org.graalvm.polyglot.Value;

import java.util.concurrent.atomic.AtomicInteger;

/**
 * Base wrapper around a GraalPy {@link Value}.
 *
 * <p>Unlike the Javet/V8 backend, a Graal value needs no manual reference lifecycle: it is a
 * lightweight handle into the context and Truffle's garbage collector reclaims the underlying
 * object. {@link #close()} is therefore a no-op and {@link #cloneValue()} returns the same wrapper
 * for values that cannot be mutated in place. {@link ScriptReference} pinning is kept because the
 * shared Timer and FSM APIs call {@code pinFor}/{@code removePinFor} on callbacks it holds; here it
 * only tracks a count, since nothing has to be released for the collector.
 */
public class PyValue implements ScriptValue, ScriptReference {

    protected final GraalPyHost host;
    protected final Value delegate;
    private final AtomicInteger pins = new AtomicInteger();

    public PyValue(GraalPyHost host, Value delegate) {
        this.host = host;
        this.delegate = delegate;
    }

    public Value delegate() {
        return delegate;
    }

    public GraalPyHost host() {
        return host;
    }

    @Override
    public String asString() throws ScriptException {
        try {
            return delegate.asString();
        } catch (RuntimeException e) {
            throw new ScriptException(e);
        }
    }

    /** No-op: Truffle owns the value's lifetime. */
    @Override
    public void close() {
        // Nothing to release — see the class comment.
    }

    @Override
    public PyValue cloneValue() {
        return this;
    }

    @Override
    public boolean isTrue() throws ScriptException {
        try {
            return host.isTrue(delegate);
        } catch (RuntimeException failure) {
            throw new ScriptException(failure);
        }
    }

    @Override
    public void pin() {
        pins.incrementAndGet();
    }

    @Override
    public void removePin() {
        pins.decrementAndGet();
    }

    /** How many times this wrapper has been pinned; used by tests and diagnostics. */
    public int pinCount() {
        return pins.get();
    }
}