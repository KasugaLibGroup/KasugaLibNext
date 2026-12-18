package test.lattice.slp.graalpy;

import cn.kycraft.lattice.Lattice;
import cn.kycraft.lattice.scripting.ScriptConsole;
import cn.kycraft.lattice.scripting.ScriptEngine;
import cn.kycraft.lattice.scripting.ScriptEngineRegistry;
import cn.kycraft.lattice.scripting.ScriptEngineType;
import cn.kycraft.lattice.slp.graalpy.GraalPyScriptEngine;
import cn.kycraft.lattice.slp.graalpy.LatticeGraalPy;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GraalPyRegistrationTest {
    @Test
    void createsTheRegisteredEngineAndImportsTheStandardLibrary() throws Exception {
        ScriptEngineType<?> type = Lattice.getBean(ScriptEngineRegistry.class).resolve("python", false);
        assertNotNull(type, () -> LatticeGraalPy.ENGINE_RUNTIME_ISSUES.toString());
        ScriptEngine engine = type.create(ScriptConsole.errorsToStderr());
        try {
            assertTrue(engine instanceof GraalPyScriptEngine);
            GraalPyScriptEngine python = (GraalPyScriptEngine) engine;
            assertEquals("42", python.execute("str(__import__('json').loads('42'))").asString());
        } finally {
            engine.close();
        }
    }
}
