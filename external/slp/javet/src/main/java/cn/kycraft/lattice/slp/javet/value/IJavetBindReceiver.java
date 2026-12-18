package cn.kycraft.lattice.slp.javet.value;

import com.caoccao.javet.values.V8Value;
import cn.kycraft.lattice.scripting.ScriptException;

public interface IJavetBindReceiver {
    public void bind(JavetValueObject<? extends V8Value> caller);

    void close() throws ScriptException;
}
