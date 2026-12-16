package cn.kycraft.lattice.testkit;

import cn.kycraft.lattice.testkit.internal.TestLaunchConfig;
import cn.kycraft.lattice.testkit.report.ReportCodec;
import cn.kycraft.lattice.testkit.report.ReportModels;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

final class TestRunnerDiscoveryTest {
    private static final String RESOURCE = "META-INF/lattice/test-manifest-v1.json";
    @TempDir Path temporary;

    @Test
    void discoverAcceptsGeneratedManifestAndPreservesDeclarationOrder() throws Exception {
        TestRunner.Discovery discovery = TestRunner.discover(config());
        assertNotNull(discovery);
        LatticeTest declaration = TestRunnerDiscoverySample.class.getAnnotation(LatticeTest.class);
        assertEquals(List.of(ExecutionEnvironment.HEADLESS_CLIENT, ExecutionEnvironment.WINDOWED_CLIENT), List.of(declaration.backends()));
        assertEquals(List.of("second", "first"), List.of(declaration.tags()));
        assertEquals(List.of(TestCapability.SERVER_READ), List.of(declaration.requires()));
    }

    @Test
    void discoverRejectsTagDriftAndUnknownManifestMembers() throws Exception {
        String generated = resourceText();
        String badTags = generated.replace("[\"second\", \"first\"]", "[\"first\"]");
        assertNotEquals(generated, badTags);
        assertThrows(IllegalStateException.class, () -> withManifest(badTags, () -> TestRunner.discover(config())));

        String unknown = generated.replace("\"requires\": [\"SERVER_READ\"]",
                "\"requires\": [\"SERVER_READ\"], \"extra\": true");
        assertNotEquals(generated, unknown);
        assertThrows(IllegalStateException.class, () -> withManifest(unknown, () -> TestRunner.discover(config())));
    }

    @Test
    void discoverRequiresFrozenClassKey() throws Exception {
        String classAlias = resourceText().replace("\"class\":", "\"className\":");
        assertThrows(IllegalStateException.class, () -> withManifest(classAlias, () -> TestRunner.discover(config())));
    }

    @Test
    void startupExecutionNoteReportsLoadedSodiumVersionAndUnvalidatedRendererCoverage() throws Exception {
        ReportModels.Execution execution = startupExecution(temporary.resolve("renderer-enabled"), List.of(
                new ReportModels.ModInfo("sodium", "0.6.5+mc1.21.1", null)));

        assertEquals(1, execution.notes().size());
        ReportModels.Note note = execution.notes().getFirst();
        assertEquals("RENDERER_MODS_ENABLED", note.code(), "one loaded renderer mod is enough to mark configuration enabled");
        assertTrue(note.message().contains("Iris: not loaded (id=iris, version=unavailable)"));
        assertTrue(note.message().contains("Sodium: loaded (id=sodium, version=0.6.5+mc1.21.1)"));
        assertTrue(note.message().contains("this MVP has not validated the production Sodium/Iris rendering chain"));
        assertEquals(List.of("Sodium/Iris 渲染链路未覆盖"), note.omittedCoverage());
    }

    @Test
    void startupExecutionNoteIncludesBothLoadedRendererVersions() throws Exception {
        ReportModels.Execution execution = startupExecution(temporary.resolve("both-renderers-enabled"), List.of(
                new ReportModels.ModInfo("iris", "1.8.8+mc1.21.1", null),
                new ReportModels.ModInfo("sodium", "0.6.5+mc1.21.1", null)));

        ReportModels.Note note = execution.notes().getFirst();
        assertEquals("RENDERER_MODS_ENABLED", note.code());
        assertTrue(note.message().contains("Iris: loaded (id=iris, version=1.8.8+mc1.21.1)"));
        assertTrue(note.message().contains("Sodium: loaded (id=sodium, version=0.6.5+mc1.21.1)"));
        assertTrue(note.message().contains("production Sodium/Iris rendering chain"));
    }

    @Test
    void startupExecutionNoteMarksRendererModsDisabledWhenNeitherIsLoaded() throws Exception {
        ReportModels.Execution execution = startupExecution(temporary.resolve("renderer-disabled"), List.of(
                new ReportModels.ModInfo("sodium-extra", "0.6.0", null),
                new ReportModels.ModInfo("iris-compat", "1.2.0", null)));

        assertEquals(1, execution.notes().size());
        ReportModels.Note note = execution.notes().getFirst();
        assertEquals("RENDERER_MODS_DISABLED", note.code());
        assertTrue(note.message().contains("Iris: not loaded (id=iris, version=unavailable)"));
        assertTrue(note.message().contains("Sodium: not loaded (id=sodium, version=unavailable)"));
        assertEquals(List.of("Sodium/Iris 渲染链路未覆盖"), note.omittedCoverage());
    }

    @Test
    void completedExecutionAssemblyAlsoIncludesCapturedRendererState() {
        TestRunner runner = new TestRunner(config(temporary.resolve("normal-execution")),
                new ReportModels.Environment("linux", "x86_64", "21", "1.21.1", null,
                        List.of(new ReportModels.ModInfo("iris", "1.8.8+mc1.21.1", null)), List.of()));
        ReportModels.Execution execution = runner.buildExecution("runner-discovery-sample", TestRunnerDiscoverySample.class.getName(),
                List.of("second", "first"), List.of(ExecutionEnvironment.HEADLESS_CLIENT), List.of(TestCapability.SERVER_READ),
                List.of(), new ReportModels.Failure(ReportModels.FailurePhase.EXECUTE, "TEST_FAILURE", "sample failure", null, null, null),
                0, ReportModels.CleanupStatus.COMPLETED, ReportModels.TerminalState.COMPLETED, "2026-12-14T00:00:00Z", 1,
                ReportModels.FixtureStatus.NOT_USED, List.of(), List.of(), ReportModels.Status.FAIL);

        assertEquals(1, execution.notes().size());
        assertEquals("RENDERER_MODS_ENABLED", execution.notes().getFirst().code());
        assertTrue(execution.notes().getFirst().message().contains("Iris: loaded (id=iris, version=1.8.8+mc1.21.1)"));
    }

    private ReportModels.Execution startupExecution(Path reportDir, List<ReportModels.ModInfo> mods) throws Exception {
        ReportModels.Environment environment = new ReportModels.Environment("linux", "x86_64", "21", "1.21.1", null, mods, List.of());
        TestRunner runner = new TestRunner(config(reportDir), environment);
        assertEquals(1, runner.failStartup(ReportModels.FailurePhase.LAUNCH, new IllegalStateException("test startup failure")));
        return new ReportCodec().readExecution(reportDir.resolve("report.json"));
    }

    private static TestLaunchConfig config() {
        return config(Path.of("build/testkit-api-tests"));
    }

    private static TestLaunchConfig config(Path reportDir) {
        return new TestLaunchConfig("run-1", "runner-discovery-sample", "runner-discovery-sample",
                ExecutionEnvironment.HEADLESS_CLIENT, reportDir, null,
                ReportModels.SelectionReason.CAPABILITY_MATCH, List.of(ExecutionEnvironment.WINDOWED_CLIENT),
                null, null, null, null, null, Set.of());
    }

    private static String resourceText() throws Exception {
        try (InputStream stream = Thread.currentThread().getContextClassLoader().getResourceAsStream(RESOURCE)) {
            assertNotNull(stream, "test manifest resource should be available");
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private static <T> T withManifest(String manifest, ThrowingSupplier<T> action) throws Exception {
        ClassLoader original = Thread.currentThread().getContextClassLoader();
        byte[] bytes = manifest.getBytes(StandardCharsets.UTF_8);
        ClassLoader replacement = new ClassLoader(original) {
            @Override public InputStream getResourceAsStream(String name) {
                if (RESOURCE.equals(name)) return new ByteArrayInputStream(bytes);
                return super.getResourceAsStream(name);
            }
        };
        Thread.currentThread().setContextClassLoader(replacement);
        try { return action.get(); }
        finally { Thread.currentThread().setContextClassLoader(original); }
    }

    @FunctionalInterface private interface ThrowingSupplier<T> { T get() throws Exception; }
}
