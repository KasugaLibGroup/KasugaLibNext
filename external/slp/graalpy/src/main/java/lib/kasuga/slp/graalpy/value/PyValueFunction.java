package lib.kasuga.slp.graalpy.value;

import lib.kasuga.scripting.ScriptException;
import lib.kasuga.scripting.value.ScriptFunction;
import lib.kasuga.scripting.value.ScriptValue;
import lib.kasuga.slp.graalpy.GraalPyHost;
import org.graalvm.polyglot.Value;

/**
 * A callable Python value: a function, lambda, class, or any object exposing {@code __call__}.
 *
 * Arguments pass through the value bridge, preserving their type and Python object identity.
 */
public class PyValueFunction extends PyValue implements ScriptFunction {

    public PyValueFunction(GraalPyHost host, Value delegate) {
        super(host, delegate);
    }

    @Override
    public ScriptValue execute(ScriptValue... arguments) throws ScriptException {
        try {
            Value result = delegate.execute(payloads(arguments));
            return PyValueBridge.wrap(host, result);
        } catch (RuntimeException e) {
            throw new ScriptException(e);
        }
    }

    @Override
    public void executeVoid(ScriptValue... arguments) throws ScriptException {
        try {
            delegate.executeVoid(payloads(arguments));
        } catch (RuntimeException e) {
            throw new ScriptException(e);
        }
    }

    private Object[] payloads(ScriptValue... arguments) throws ScriptException {
        if (arguments == null || arguments.length == 0) return new Object[0];
        Object[] result = new Object[arguments.length];
        for (int i = 0; i < arguments.length; i++) {
            result[i] = PyValueBridge.payload(host, arguments[i]);
        }
        return result;
    }

    @Override
    public PyValueFunction cloneValue() {
        return this;
    }
}