package lib.kasuga.slp.graalpy.value;

import lib.kasuga.scripting.ScriptException;
import lib.kasuga.scripting.value.ScriptArray;
import lib.kasuga.scripting.value.ScriptValue;
import lib.kasuga.slp.graalpy.GraalPyHost;
import org.graalvm.polyglot.Value;

/**
 * A Python sequence: {@code list}, {@code tuple} or any other array-like value.
 *
 * <p>Graal reports both {@code list} and {@code tuple} through {@code hasArrayElements()}, so one
 * wrapper covers both; the distinction is not part of the {@link ScriptArray} contract.
 */
public class PyValueArray extends PyValue implements ScriptArray {

    public PyValueArray(GraalPyHost host, Value delegate) {
        super(host, delegate);
    }

    @Override
    public ScriptValue[] asArray() throws ScriptException {
        return asArray(Integer.MAX_VALUE);
    }

    @Override
    public ScriptValue[] asArray(int maximumLength) throws ScriptException {
        long size;
        try {
            size = delegate.getArraySize();
        } catch (RuntimeException failure) {
            throw new ScriptException(failure);
        }
        if (size > maximumLength) throw new IllegalArgumentException("Script array exceeds " + maximumLength + " elements");
        try {
            ScriptValue[] values = new ScriptValue[(int) size];
            for (int i = 0; i < values.length; i++) {
                values[i] = PyValueBridge.wrap(host, delegate.getArrayElement(i));
            }
            return values;
        } catch (RuntimeException e) {
            throw new ScriptException(e);
        }
    }

    @Override
    public PyValueArray cloneValue() {
        return this;
    }
}
