package test.lattice.slp.graalpy;

import cn.kycraft.lattice.scripting.ScriptConsole;
import cn.kycraft.lattice.scripting.ScriptEngineType;
import cn.kycraft.lattice.scripting.security.Api;
import cn.kycraft.lattice.scripting.security.SecurityEngineFeature;
import cn.kycraft.lattice.scripting.module.PackageRegistry;
import cn.kycraft.lattice.scripting.security.SecurityEngineFeatureType;
import cn.kycraft.lattice.scripting.ScriptException;
import cn.kycraft.lattice.scripting.value.ScriptPrimitive;
import cn.kycraft.lattice.scripting.value.ScriptValue;
import cn.kycraft.lattice.slp.graalpy.GraalPyScriptEngine;
import cn.kycraft.lattice.slp.graalpy.LatticeGraalPy;
import cn.kycraft.lattice.slp.graalpy.module.PyModuleResolver;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@code @Api} exposure and Java↔Python conversion through the GraalPy backend.
 *
 * <p>The engine runs with {@code HostAccess.NONE}, so everything a script can reach goes through a
 * {@code ProxyObject} whose member table the accessor builds from {@code @Api(export = true)}. These
 * tests pin that contract: exported members callable and readable, unexported members invisible,
 * fields writable back to the host instance, and the security feature able to deny a call.
 */
public class PyHostInteropTest {

    private static Path graalPyHome;

    private GraalPyScriptEngine engine;
    private ScriptEngineType<GraalPyScriptEngine> engineType;
    private ScriptEngineType<GraalPyScriptEngine> savedEngineType;

    @BeforeAll
    static void extractGraalPy() throws Exception {
        graalPyHome = Path.of(System.getProperty("java.io.tmpdir"), "lattice-graalpy-test-home");
        cn.kycraft.lattice.slp.graalpy.GraalPyHome.extractTo(graalPyHome);
    }

    @BeforeEach
    void setUp() throws Exception {
        savedEngineType = LatticeGraalPy.ENGINE_TYPE;
        engineType = ScriptEngineType.<GraalPyScriptEngine>builder(GraalPyScriptEngine::new)
                .scriptType("python")
                .resolver(new PyModuleResolver())
                .addFeature(SecurityEngineFeatureType.INSTANCE)
                .build();
        LatticeGraalPy.ENGINE_TYPE = engineType;
        System.setProperty("lattice.graalpy.home", graalPyHome.toString());
        // Go through ScriptEngineType.create so setFeatures runs and the security feature is bound;
        // constructing the engine directly would leave getFeature(...) returning null.
        engine = engineType.create(ScriptConsole.errorsToStderr(), new PackageRegistry());
    }

    @AfterEach
    void tearDown() {
        LatticeGraalPy.ENGINE_TYPE = savedEngineType;
        if (engine != null) engine.close();
    }

    private void registerGlobal(String name, Object api) {
        engine.registerGlobal(name, api);
    }

    /** Unwraps a script value to a Java boolean. */
    private static boolean boolOf(ScriptValue value) throws ScriptException {
        assertTrue(value instanceof ScriptPrimitive, "expected a primitive, got " + value);
        Object unwrapped = ((ScriptPrimitive) value).getValue();
        return unwrapped instanceof Boolean b && b;
    }

    /** Unwraps a script value to a Java int. */
    private static int intOf(ScriptValue value) throws ScriptException {
        assertTrue(value instanceof ScriptPrimitive, "expected a numeric primitive, got " + value);
        return ((ScriptPrimitive) value).asInt();
    }

    // ------------------------------------------------------------------ exposure

    @Test
    void exportedMethodIsCallable() throws Exception {
        registerGlobal("host", new HostApi());
        assertEquals("hi-from-java", engine.execute("host.greet()").asString());
    }

    @Test
    void unexportedMethodIsInvisible() throws Exception {
        registerGlobal("host", new HostApi());
        assertFalse(boolOf(engine.execute("hasattr(host, 'hidden')")));
        assertFalse(boolOf(engine.execute("'hidden' in dir(host)")));
    }

    @Test
    void unannotatedMethodIsInvisible() throws Exception {
        registerGlobal("host", new HostApi());
        assertFalse(boolOf(engine.execute("hasattr(host, 'plain')")));
    }

    @Test
    void exportedFieldIsReadable() throws Exception {
        registerGlobal("host", new HostApi());
        assertEquals(5, intOf(engine.execute("host.count")));
    }

    @Test
    void exportedFieldIsWritableBackToTheHostInstance() throws Exception {
        HostApi host = new HostApi();
        registerGlobal("host", host);
        engine.execute("host.count = 77");
        assertEquals(77, host.count);
    }

    @Test
    void memberKeysListOnlyExportedNames() throws Exception {
        registerGlobal("host", new HostApi());
        String keys = engine.execute("','.join(sorted(dir(host)))").asString();
        assertTrue(keys.contains("greet"), "greet should be listed: " + keys);
        assertTrue(keys.contains("count"), "count should be listed: " + keys);
        assertFalse(keys.contains("hidden"), "hidden should not be listed: " + keys);
        assertFalse(keys.contains("plain"), "plain should not be listed: " + keys);
    }

    // ------------------------------------------------------------------ conversion

    @Test
    void pythonArgumentsConvertToJavaTypes() throws Exception {
        registerGlobal("host", new HostApi());
        assertEquals("3", engine.execute("host.describe(1, 2, 3)").asString());
    }

    @Test
    void pythonListConvertsToJavaCollection() throws Exception {
        registerGlobal("host", new HostApi());
        assertEquals("6", engine.execute("host.sumAll([1, 2, 3])").asString());
    }

    @Test
    void pythonDictConvertsToJavaMap() throws Exception {
        registerGlobal("host", new HostApi());
        assertEquals("2", engine.execute("host.sizeOf({'a': 1, 'b': 2})").asString());
    }

    @Test
    void pythonCallableIsInvokableFromJava() throws Exception {
        registerGlobal("host", new HostApi());
        // The script hands a lambda to Java; Java calls it back twice and reports the result.
        // applyTwice(f, 20) computes f(20) = 21, then f(21) = 22.
        assertEquals("22", engine.execute("host.applyTwice(lambda x: x + 1, 20)").asString());
    }

    @Test
    void hostObjectRoundTripsBackToTheSameInstance() throws Exception {
        HostApi host = new HostApi();
        registerGlobal("host", host);
        // Java receives the proxy, unwraps it, and reports identity through the host itself.
        assertEquals("true", engine.execute("host.isSame(host)").asString());
        assertEquals(System.identityHashCode(host), host.lastSeenIdentity);
    }

    @Test
    void bigPythonIntegersSurviveTheBoundary() throws Exception {
        registerGlobal("host", new HostApi());
        assertEquals("1180591620717411303424", engine.execute("host.bigOf(2 ** 70)").asString());
    }

    @Test
    void convertsNullPrimitiveVarargsAndChecksTheSelectedOverload() throws Exception {
        registerGlobal("host", new HostApi());
        assertEquals(6, intOf(engine.execute("host.sum(1, 2, 3)")));
        assertEquals("none", engine.execute("host.nullable(None)").asString());
        assertEquals("public", engine.execute("host.overloaded('x')").asString());
        assertThrows(ScriptException.class, () -> engine.execute("host.overloaded(1)"));
    }

    @Test
    void keepsDictionaryKeyTypesAndPassesPythonNoneToCallbacks() throws Exception {
        var dict = (cn.kycraft.lattice.scripting.value.ScriptObject) engine.execute("{7: 'seven'}");
        assertEquals("seven", dict.getMember(dict.getObjectKeys()[0]).asString());
        ScriptValue key = engine.createValue(7);
        dict.setMember(key, null);
        var verify = (cn.kycraft.lattice.scripting.value.ScriptFunction) engine.execute(
                "lambda mapping, value: 7 in mapping and mapping[7] is None and value is None");
        assertTrue(boolOf(verify.execute(dict, null)));
        dict.remove(key);
        assertEquals(0, dict.getObjectKeys().length);
    }

    // ------------------------------------------------------------------ security

    @Test
    void securityFeatureCanDenyACall() throws Exception {
        registerGlobal("host", new HostApi());
        SecurityEngineFeature feature = engine.getFeature(SecurityEngineFeatureType.INSTANCE);
        assertTrue(feature != null, "the engine should carry the security feature");
        // No condition registered for GuardedApi's condition, so the fail-closed path denies it.
        assertThrows(Exception.class, () -> engine.execute("host.guarded()"));
        // An unguarded member on the same object still works.
        assertEquals("hi-from-java", engine.execute("host.greet()").asString());
    }

    // ------------------------------------------------------------------ fixtures

    /** A host object exercising every exposure rule the accessor implements. */
    public static class HostApi {

        @Api(export = true)
        public int count = 5;

        @Api(export = true)
        public int lastSeenIdentity = 0;

        private final List<String> calls = new ArrayList<>();

        @Api(export = true)
        public String greet() {
            return "hi-from-java";
        }

        @Api(export = false)
        public String hidden() {
            return "nope";
        }

        /** No {@code @Api} at all, so it must stay invisible. */
        public String plain() {
            return "also-nope";
        }

        @Api(conditions = UnregisteredCondition.class)
        public String guarded() {
            return "should-not-reach";
        }

        @Api
        public String describe(int a, int b, int c) {
            calls.add("describe");
            return (a + b + c) == 6 ? "3" : "other";
        }

        @Api
        public String sumAll(List<?> values) {
            int total = 0;
            for (Object value : values) {
                total += ((Number) value).intValue();
            }
            return String.valueOf(total);
        }

        @Api
        public String sizeOf(Map<?, ?> mapping) {
            return String.valueOf(mapping.size());
        }

        @Api
        public String applyTwice(ScriptFunctionLike function, int seed) {
            Object once = function.apply(seed);
            Object twice = function.apply(((Number) once).intValue());
            return String.valueOf(twice);
        }

        @Api
        public String bigOf(java.math.BigInteger value) {
            return value.toString();
        }

        @Api
        public int sum(int... values) {
            int total = 0;
            for (int value : values) total += value;
            return total;
        }

        @Api
        public String nullable(String value) {
            return value == null ? "none" : value;
        }

        @Api
        public String overloaded(String value) {
            return "public";
        }

        @Api(conditions = UnregisteredCondition.class)
        public String overloaded(int value) {
            return "guarded";
        }

        @Api
        public String isSame(Object other) {
            lastSeenIdentity = System.identityHashCode(other);
            return String.valueOf(other == this);
        }
    }

    /**
     * The callable parameter type. A {@code @FunctionalInterface} whose single abstract method the
     * accessor registers, so a Python lambda passed in stays invokable from Java.
     */
    @FunctionalInterface
    public interface ScriptFunctionLike {
        @Api
        Object apply(Object value);
    }

    /**
     * A condition that is never registered with the feature's registry. {@code SecurityEngineFeature.check}
     * returns false when a declared condition class has no registered instance, so this is the
     * fail-closed path: the call is denied before the condition is ever consulted.
     */
    public static class UnregisteredCondition
            implements cn.kycraft.lattice.scripting.security.SecurityCheckCondition {
        @Override
        public boolean test(cn.kycraft.lattice.scripting.ScriptEngine engine, Api.Parameters[] parameters) {
            return true; // never reached — the registry lookup already denied the call
        }
    }
}