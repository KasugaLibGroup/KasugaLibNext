package cn.kycraft.lattice.scripting.security;

import cn.kycraft.lattice.scripting.ScriptEngine;

public interface SecurityCheckCondition {
    boolean test(ScriptEngine engine, Api.Parameters[] parameters);
}
