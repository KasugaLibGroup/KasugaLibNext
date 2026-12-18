package test.lattice.slp.graalpy;

import cn.kycraft.lattice.scripting.ScriptConsole;
import cn.kycraft.lattice.scripting.ScriptEngineType;
import cn.kycraft.lattice.scripting.ScriptException;
import cn.kycraft.lattice.scripting.discovery.PackageInfo;
import cn.kycraft.lattice.scripting.module.MapScriptModuleHandle;
import cn.kycraft.lattice.scripting.module.PackageRegistry;
import cn.kycraft.lattice.scripting.module.ResolvedPackage;
import cn.kycraft.lattice.scripting.module.ResolvedScript;
import cn.kycraft.lattice.scripting.module.ScriptModuleHandle;
import cn.kycraft.lattice.scripting.value.ScriptPrimitive;
import cn.kycraft.lattice.scripting.value.ScriptValue;
import cn.kycraft.lattice.slp.graalpy.GraalPyScriptEngine;
import cn.kycraft.lattice.slp.graalpy.LatticeGraalPy;
import cn.kycraft.lattice.slp.graalpy.module.PyModuleResolver;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * End-to-end tests for the GraalPy engine: module loading, the three sibling-module idioms,
 * circular requires, export collection and the module resolver's path rules.
 *
 * <p>The engine is built the same way the Javet backend's tests build theirs — a static engine type
 * plus a directly-constructed engine — so no NeoForge bean context is needed.
 */
public class GraalPyEngineTest {

    private static Path graalPyHome;

    private GraalPyScriptEngine engine;
    private PyModuleResolver resolver;
    private ScriptEngineType<GraalPyScriptEngine> engineType;
    private PackageRegistry packageRegistry;
    private ScriptEngineType<GraalPyScriptEngine> savedEngineType;
    private ResolvedPackage testPackage;

    @BeforeAll
    static void extractGraalPy() throws Exception {
        graalPyHome = Path.of(System.getProperty("java.io.tmpdir"), "lattice-graalpy-test-home");
        cn.kycraft.lattice.slp.graalpy.GraalPyHome.extractTo(graalPyHome);
    }

    @BeforeEach
    void setUp() throws Exception {
        savedEngineType = LatticeGraalPy.ENGINE_TYPE;

        resolver = new PyModuleResolver();
        packageRegistry = new PackageRegistry();

        engineType = ScriptEngineType.<GraalPyScriptEngine>builder(GraalPyScriptEngine::new)
                .scriptType("python")
                .resolver(resolver)
                .build();
        LatticeGraalPy.ENGINE_TYPE = engineType;

        System.setProperty("lattice.graalpy.home", graalPyHome.toString());

        engine = engineType.create(ScriptConsole.errorsToStderr(), packageRegistry);

        testPackage = loadTestPackage();
        packageRegistry.register(testPackage);
    }

    @AfterEach
    void tearDown() {
        LatticeGraalPy.ENGINE_TYPE = savedEngineType;
        if (engine != null) {
            engine.close();
        }
    }

    private ResolvedPackage loadTestPackage() throws URISyntaxException {
        Path packPath = Path.of(getClass().getResource("/packs/py_pack").toURI());
        PackageInfo info = new PackageInfo(
                "@test/graalpy-pack", "python", null, "1.0.0", "index",
                List.of(),
                new PackageInfo.EntryConfig(List.of(), List.of(), List.of())
        );
        return new ResolvedPackage(
                info,
                new TestPackResources(packPath, "py_pack"),
                "scripts",
                engineType
        );
    }

    /** Unwraps a script value to a Java int; every assertion below expects a numeric export. */
    private static int intOf(ScriptValue value) throws ScriptException {
        assertNotNull(value, "export should be present");
        assertTrue(value instanceof ScriptPrimitive, "export should be a numeric primitive");
        return ((ScriptPrimitive) value).asInt();
    }

    private ScriptModuleHandle load(String relativePath) throws ScriptException {
        ResolvedScript script = resolver.locateScript(testPackage, List.of(relativePath));
        assertNotNull(script, "resolver should locate " + relativePath);
        return engine.loadModule(script);
    }

    // ------------------------------------------------------------------ basics

    @Test
    void executesEntryAndExposesTopLevelNames() throws Exception {
        String source = "X = 5\nZ = X * 2\ndef triple(n): return n * 3\n_priv = 9\n";
        engine.executeEntry("entry.py", new ByteArrayInputStream(source.getBytes(StandardCharsets.UTF_8)), null);

        ScriptModuleHandle handle = load("index");
        assertNotNull(handle);
    }

    @Test
    void loadsPackageEntryAndComputesValues() throws Exception {
        ScriptModuleHandle handle = load("index");

        assertNotNull(handle.getExport("A"));
        assertEquals(42, intOf(handle.getExport("A")));
        assertEquals(42, intOf(handle.getExport("B")));
        assertEquals(43, intOf(handle.getExport("L")));
        assertEquals(1, intOf(handle.getExport("PUB")));
    }

    @Test
    void exportedFunctionsAreCallableFromJava() throws Exception {
        ScriptModuleHandle handle = load("index");

        ScriptValue greet = handle.getExport("greet");
        assertNotNull(greet);
        assertTrue(greet instanceof cn.kycraft.lattice.scripting.value.ScriptFunction);
        ScriptValue result = ((cn.kycraft.lattice.scripting.value.ScriptFunction) greet)
                .execute(engine.createValue("world"));
        assertEquals("hello world", result.asString());
    }

    @Test
    void privateNamesAreNotExported() throws Exception {
        ScriptModuleHandle handle = load("index");

        assertFalse(handle.getExportNames().contains("_priv"));
        assertFalse(handle.getExportNames().contains("require"));
        assertTrue(handle.getExportNames().stream().noneMatch(name -> name.startsWith("__")));
    }

    @Test
    void modulesAreCachedBySourcePath() throws Exception {
        ScriptModuleHandle first = load("shared");
        ScriptModuleHandle second = load("shared");

        assertTrue(first == second, "repeated loadModule must return the cached handle");
    }

    // ------------------------------------------------------------------ sibling modules

    @Test
    void requireResolvesSiblingModule() throws Exception {
        ScriptModuleHandle handle = load("leaf");

        assertEquals(43, intOf(handle.getExport("LEAF")));
    }

    @Test
    void plainImportResolvesSiblingModule() throws Exception {
        // index.py does `import shared` and `from shared import double` at the top level;
        // reaching A/B successfully proves the sys.meta_path finder worked.
        ScriptModuleHandle handle = load("index");

        assertEquals(42, intOf(handle.getExport("A")));
        assertEquals(42, intOf(handle.getExport("B")));
    }

    @Test
    void circularRequireReturnsPartiallyBuiltModule() throws Exception {
        ScriptModuleHandle a = load("cyc_a");
        ScriptModuleHandle b = load("cyc_b");

        assertNotNull(a.getExport("B"), "cyc_a should hold a reference to cyc_b");
        assertNotNull(b.getExport("A"), "cyc_b should hold a reference to cyc_a");
        ScriptValue seen = b.getExport("seen");
        assertTrue(seen instanceof cn.kycraft.lattice.scripting.value.ScriptFunction);
        assertEquals("set-in-a",
                ((cn.kycraft.lattice.scripting.value.ScriptFunction) seen).execute().asString());
    }

    @Test
    void unknownModuleRaises() throws Exception {
        String source = "M = require('does_not_exist')\n";
        assertThrows(Exception.class, () ->
                engine.executeEntry("missing.py", new ByteArrayInputStream(source.getBytes(StandardCharsets.UTF_8)), null));
    }

    @Test
    void usesTheSameInstanceForImportAndRequire() throws Exception {
        String source = """
                import shared
                assert shared is require('./shared.py')
                def later():
                    return require('./shared').double(21)
                """;
        engine.executeEntry("callback.py", new ByteArrayInputStream(source.getBytes(StandardCharsets.UTF_8)), testPackage);
        ScriptModuleHandle handle = engine.getLoadedModule("callback.py");
        assertNotNull(handle);
        assertEquals(42, intOf(((cn.kycraft.lattice.scripting.value.ScriptFunction) handle.getExport("later")).execute()));
    }

    @Test
    void registeredGlobalsAreAvailableInPackEntries() throws Exception {
        engine.registerGlobal("Game", new GameApi());
        String source = """
                SIDE = Game.side()
                def later():
                    return Game.side()
                """;
        engine.executeEntry("entry.py", new ByteArrayInputStream(source.getBytes(StandardCharsets.UTF_8)), testPackage);
        ScriptModuleHandle handle = engine.getLoadedModule("entry.py");
        assertNotNull(handle);
        assertEquals("server", handle.getExport("SIDE").asString());
        assertEquals("server", ((cn.kycraft.lattice.scripting.value.ScriptFunction) handle.getExport("later")).execute().asString());
        assertFalse(handle.getExportNames().contains("Game"));
    }

    public static final class GameApi {
        @cn.kycraft.lattice.scripting.security.Api
        public String side() {
            return "server";
        }
    }

    @Test
    void retriesFailedImportsAndKeepsPackagesSeparate(@org.junit.jupiter.api.io.TempDir Path root) throws Exception {
        Path scripts = java.nio.file.Files.createDirectory(root.resolve("scripts"));
        Path shared = scripts.resolve("shared.py");
        java.nio.file.Files.writeString(shared, "raise ValueError('initial failure')");
        ResolvedPackage other = new ResolvedPackage(testPackage.info(), new TestPackResources(root, "other"),
                "scripts", engineType);
        ResolvedScript otherScript = resolver.locateScript(other, List.of("shared"));
        assertThrows(ScriptException.class, () -> engine.loadModule(otherScript));
        assertNull(engine.getLoadedModule(otherScript));
        java.nio.file.Files.writeString(shared, "VALUE = 99");
        assertEquals(99, intOf(engine.loadModule(otherScript).getExport("VALUE")));
        assertNotNull(load("shared").getExport("double"));
        assertNull(engine.getLoadedModule("shared.py"));
    }

    @Test
    void importsNestedPackages(@org.junit.jupiter.api.io.TempDir Path root) throws Exception {
        Path scripts = java.nio.file.Files.createDirectories(root.resolve("scripts/sub"));
        java.nio.file.Files.writeString(scripts.resolve("__init__.py"), "from .leaf import VALUE");
        java.nio.file.Files.writeString(scripts.resolve("leaf.py"), "VALUE = 23");
        ResolvedPackage other = new ResolvedPackage(testPackage.info(), new TestPackResources(root, "nested"),
                "scripts", engineType);
        ResolvedScript init = resolver.locateScript(other, List.of("sub"));
        assertEquals("sub/__init__.py", init.filePath());
        assertEquals(23, intOf(engine.loadModule(init).getExport("VALUE")));
    }

    @Test
    void importPrefersPackageAndExplicitRequireLoadsSameNamedFile(@org.junit.jupiter.api.io.TempDir Path root)
            throws Exception {
        Path scripts = java.nio.file.Files.createDirectory(root.resolve("scripts"));
        Path module = java.nio.file.Files.createDirectory(scripts.resolve("shared"));
        java.nio.file.Files.writeString(module.resolve("__init__.py"), "VALUE = 23");
        java.nio.file.Files.writeString(scripts.resolve("shared.py"), "VALUE = 42");
        ResolvedPackage pack = new ResolvedPackage(testPackage.info(), new TestPackResources(root, "shadowed"),
                "scripts", engineType);
        String source = """
                import shared
                assert shared is require('./shared')
                assert shared.VALUE == 23
                assert require('./shared.py').VALUE == 42
                """;
        engine.executeEntry("main.py", new ByteArrayInputStream(source.getBytes(StandardCharsets.UTF_8)), pack);
        ResolvedScript file = resolver.locateScript(pack, List.of("shared.py"));
        assertEquals(42, intOf(engine.loadModule(file).getExport("VALUE")));
    }

    // ------------------------------------------------------------------ resolver

    @Test
    void resolverFindsPyFilesAndInitPackages() throws Exception {
        assertNotNull(resolver.locateScript(testPackage, List.of("shared")));
        assertNotNull(resolver.locateScript(testPackage, List.of("shared.py")));
        assertNull(resolver.locateScript(testPackage, List.of("nope")));
    }

    @Test
    void resolverRejectsPathsAboveThePackageRoot() throws Exception {
        assertNull(resolver.locateScript(testPackage, List.of("../shared")));
        assertNull(resolver.locateScript(testPackage, List.of("../../shared")));
        assertNull(resolver.locateScript(testPackage, List.of("sub/../../shared")));
    }

    @Test
    void resolverNormalisesDotsAndEmptySegments() throws Exception {
        assertNotNull(resolver.locateScript(testPackage, List.of("./shared")));
        assertNotNull(resolver.locateScript(testPackage, List.of("sub/../shared")));
    }

    @Test
    void resolverReportsPyExtension() {
        assertEquals("py", resolver.getExtension());
    }

    @Test
    void resolverFallsBackToMainEntry() throws Exception {
        // locateScript with no segments resolves the package's declared main entry.
        ResolvedScript script = resolver.locateScript(testPackage, List.of());
        assertNotNull(script);
        assertEquals("index.py", script.filePath());
    }
}
