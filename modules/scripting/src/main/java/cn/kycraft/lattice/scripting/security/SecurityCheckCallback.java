package cn.kycraft.lattice.scripting.security;

import cn.kycraft.lattice.scripting.ScriptEngine;

@FunctionalInterface
public interface SecurityCheckCallback {
    boolean check(ScriptEngine engine, Api.Parameters[] parameters);
}
