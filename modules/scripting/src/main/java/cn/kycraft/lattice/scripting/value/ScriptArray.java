package cn.kycraft.lattice.scripting.value;

import cn.kycraft.lattice.scripting.ScriptException;

public interface ScriptArray extends ScriptValue {
    public ScriptValue[] asArray() throws ScriptException;

    /** Materializes at most the requested number of elements. */
    default ScriptValue[] asArray(int maximumLength) throws ScriptException {
        ScriptValue[] values = asArray();
        if (values.length <= maximumLength) return values;
        IllegalArgumentException failure = new IllegalArgumentException("Script array exceeds " + maximumLength + " elements");
        for (ScriptValue value : values) {
            if (value == null) continue;
            try { value.close(); }
            catch (ScriptException cleanup) { failure.addSuppressed(cleanup); }
        }
        throw failure;
    }

    @Override
    ScriptArray cloneValue() throws ScriptException;
}
