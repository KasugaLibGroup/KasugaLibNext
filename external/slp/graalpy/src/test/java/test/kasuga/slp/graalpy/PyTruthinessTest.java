package test.kasuga.slp.graalpy;

import lib.kasuga.scripting.ScriptConsole;
import lib.kasuga.scripting.ScriptEngineType;
import lib.kasuga.scripting.value.ScriptPrimitive;
import lib.kasuga.scripting.value.ScriptValue;
import lib.kasuga.scripting.module.PackageRegistry;
import lib.kasuga.scripting.value.ScriptValues;
import lib.kasuga.slp.graalpy.GraalPyScriptEngine;
import lib.kasuga.slp.graalpy.KasugaLibGraalPy;
import lib.kasuga.slp.graalpy.module.PyModuleResolver;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Truthiness under Python's rules, exercised through the shared {@link ScriptValues#isTrue} entry
 * point that the FSM guard path uses.
 *
 * <p>These cases are the ones the old shared implementation got wrong. It unpacked a primitive and
 * applied {@code Boolean.parseString} to strings, so Python's {@code "false"} and {@code "0"} — both
 * truthy in Python — came back false; and it returned true for every non-primitive, so Python's
 * empty {@code []}, {@code {}}, {@code set()} and {@code ()} came back true. The fix moves the rule
 * onto {@link ScriptValue#isTrue()} so each engine states its own language's semantics.
 */
public class PyTruthinessTest {

    private static Path graalPyHome;

    private GraalPyScriptEngine engine;
    private ScriptEngineType<GraalPyScriptEngine> engineType;
    private ScriptEngineType<GraalPyScriptEngine> savedEngineType;

    @BeforeAll
    static void extractGraalPy() throws Exception {
        graalPyHome = Path.of(System.getProperty("java.io.tmpdir"), "kasuga-graalpy-test-home");
        lib.kasuga.slp.graalpy.GraalPyHome.extractTo(graalPyHome);
    }

    @BeforeEach
    void setUp() throws Exception {
        savedEngineType = KasugaLibGraalPy.ENGINE_TYPE;
        engineType = ScriptEngineType.<GraalPyScriptEngine>builder(GraalPyScriptEngine::new)
                .scriptType("python")
                .resolver(new PyModuleResolver())
                .build();
        KasugaLibGraalPy.ENGINE_TYPE = engineType;
        System.setProperty("kasuga.graalpy.home", graalPyHome.toString());
        engine = engineType.create(ScriptConsole.errorsToStderr(), new PackageRegistry());
    }

    @AfterEach
    void tearDown() {
        KasugaLibGraalPy.ENGINE_TYPE = savedEngineType;
        if (engine != null) engine.close();
    }

    private boolean truthy(String expression) throws Exception {
        ScriptValue value = engine.execute(expression);
        return ScriptValues.isTrue(value);
    }

    @Test
    void noneAndBooleans() throws Exception {
        // None cannot be obtained through Context.eval — GraalPy returns the __main__ module for any
        // eval whose result is None — so it comes from createValue(null), which the converter routes
        // to the host's cached real None value.
        assertFalse(ScriptValues.isTrue(engine.createValue(null)));
        assertFalse(truthy("False"));
        assertTrue(truthy("True"));
    }

    @Test
    void numbers() throws Exception {
        assertFalse(truthy("0"));
        assertFalse(truthy("0.0"));
        assertFalse(truthy("-0.0"));
        assertTrue(truthy("1"));
        assertTrue(truthy("-1"));
        assertTrue(truthy("0.1"));
        // Python's NaN is truthy; only zero is falsy.
        assertTrue(truthy("float('nan')"));
        assertTrue(truthy("float('inf')"));
        // Unbounded integers must not saturate into a falsy zero.
        assertTrue(truthy("2 ** 70"));
        assertFalse(truthy("0 * 2 ** 70"));
    }

    @Test
    void strings() throws Exception {
        assertFalse(truthy("''"));
        assertTrue(truthy("'false'"));
        assertTrue(truthy("'0'"));
        assertTrue(truthy("' '"));
        assertTrue(truthy("'None'"));
    }

    @Test
    void containers() throws Exception {
        assertFalse(truthy("[]"));
        assertTrue(truthy("[0]"));
        assertTrue(truthy("['']"));
        assertFalse(truthy("()"));
        assertTrue(truthy("(0,)"));
        assertFalse(truthy("{}"));
        assertTrue(truthy("{'a': 1}"));
        assertFalse(truthy("set()"));
        assertTrue(truthy("{1}"));
        assertFalse(truthy("frozenset()"));
        assertTrue(truthy("frozenset({1})"));
    }

    @Test
    void primitivesExposeTheirUnwrappedValue() throws Exception {
        ScriptValue value = engine.execute("42");
        assertTrue(value instanceof ScriptPrimitive);
        assertFalse(((ScriptPrimitive) value).asInt() != 42);
    }
}