package test.kasuga.slp.graalpy;

import lib.kasuga.KasugaLib;
import lib.kasuga.scripting.ScriptConsole;
import lib.kasuga.scripting.ScriptEngine;
import lib.kasuga.scripting.ScriptEngineRegistry;
import lib.kasuga.scripting.ScriptEngineType;
import lib.kasuga.slp.graalpy.GraalPyScriptEngine;
import lib.kasuga.slp.graalpy.KasugaLibGraalPy;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GraalPyRegistrationTest {
    @Test
    void createsTheRegisteredEngineAndImportsTheStandardLibrary() throws Exception {
        ScriptEngineType<?> type = KasugaLib.getBean(ScriptEngineRegistry.class).resolve("python", false);
        assertNotNull(type, () -> KasugaLibGraalPy.ENGINE_RUNTIME_ISSUES.toString());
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
