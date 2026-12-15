package cn.kycraft.lattice.scripting.module;

import cn.kycraft.lattice.scripting.ScriptException;
import cn.kycraft.lattice.scripting.Tickable;

public interface ScriptModule extends Tickable {
    void init() throws ScriptException;
    void close();
}
