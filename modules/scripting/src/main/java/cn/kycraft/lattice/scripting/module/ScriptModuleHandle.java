package cn.kycraft.lattice.scripting.module;

import cn.kycraft.lattice.scripting.ScriptEngineType;
import cn.kycraft.lattice.scripting.value.ScriptValue;

import java.util.Set;

public interface ScriptModuleHandle {

    ScriptValue getExport(String name);

    Set<String> getExportNames();

    ScriptEngineType<?> getEngine();

    String getSourcePath();
}
