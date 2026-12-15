package cn.kycraft.lattice.scripting.security;

import cn.kycraft.lattice.scripting.ScriptEngine;

public class AlwaysAllow implements SecurityCheckCondition {
    @Override
    public boolean test(ScriptEngine engine, Api.Parameters[] parameters) {
        return true;
    }
}
