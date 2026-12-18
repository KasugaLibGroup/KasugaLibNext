package cn.kycraft.lattice.slp.javet.value;

import com.caoccao.javet.exceptions.JavetException;
import com.caoccao.javet.utils.JavetResourceUtils;
import com.caoccao.javet.values.V8Value;
import com.caoccao.javet.values.reference.V8ValueArray;
import cn.kycraft.lattice.scripting.ScriptException;
import cn.kycraft.lattice.scripting.value.ScriptArray;
import cn.kycraft.lattice.scripting.value.ScriptValue;

public class JavetValueArray extends JavetValueObject<V8ValueArray> implements ScriptArray {
    public JavetValueArray(V8ValueArray array) {
        super(array);
    }

    @Override
    public ScriptValue[] asArray() throws ScriptException {
        return asArray(Integer.MAX_VALUE);
    }

    @Override
    public ScriptValue[] asArray(int maximumLength) throws ScriptException {
        V8Value[] unwrappedValues = null;
        try{
            int length = delegate.getLength();
            if (length > maximumLength) throw new IllegalArgumentException("Script array exceeds " + maximumLength + " elements");
            ScriptValue[] values = new ScriptValue[length];
            unwrappedValues = new V8Value[values.length];
            for (int i = 0; i < values.length; i++) {
                V8Value value = delegate.get(i);
                unwrappedValues[i] = value;
                values[i] = JavetValueBridge.wrap(value);
            }
            return values;
        } catch (JavetException t) {
            JavetResourceUtils.safeClose((Object) unwrappedValues);
            throw new ScriptException(t);
        } catch (RuntimeException failure) {
            JavetResourceUtils.safeClose((Object) unwrappedValues);
            throw failure;
        }
    }

    @Override
    public JavetValueArray cloneValue() throws ScriptException {
        return new JavetValueArray(cloneReference());
    }
}
