package cn.kycraft.lattice.scripting.module;

import cn.kycraft.lattice.scripting.ScriptEngine;

public interface ScriptModuleFactory<M extends ScriptModule> {
    String name();
    M create(ScriptEngine engine);
}
