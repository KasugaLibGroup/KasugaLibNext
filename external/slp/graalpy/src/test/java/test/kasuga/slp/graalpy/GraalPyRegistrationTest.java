package test.kasuga.slp.graalpy;

import lib.kasuga.KasugaLib;
import lib.kasuga.scripting.ScriptConsole;
import lib.kasuga.scripting.ScriptEngineRegistry;
import lib.kasuga.scripting.ScriptEngineType;
import lib.kasuga.slp.graalpy.GraalPyScriptEngine;
import lib.kasuga.slp.graalpy.KasugaLibGraalPy;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;

class GraalPyRegistrationTest {
    @Test
    void createsTheRegisteredEngineAndImportsTheStandardLibrary() throws Exception {
        ScriptEngineType<?> type = KasugaLib.getBean(ScriptEngineRegistry.class).resolve("python", false);
        assertNotNull(type, () -> KasugaLibGraalPy.ENGINE_RUNTIME_ISSUES.toString());
        GraalPyScriptEngine engine = assertInstanceOf(GraalPyScriptEngine.class, type.create(ScriptConsole.errorsToStderr()));
        try {
            assertEquals("42", engine.execute("str(__import__('json').loads('42'))").asString());
        } finally {
            engine.close();
        }
    }
}
