package cn.kycraft.lattice.slp.javet.converter;

import cn.kycraft.lattice.scripting.ScriptException;
import cn.kycraft.lattice.scripting.security.Api;
import cn.kycraft.lattice.scripting.value.ScriptFunction;
import cn.kycraft.lattice.scripting.value.ScriptValue;

@FunctionalInterface
public interface V8ScriptFunctionProxy {
    @Api
    ScriptValue apply(ScriptValue... args) throws ScriptException;
}
