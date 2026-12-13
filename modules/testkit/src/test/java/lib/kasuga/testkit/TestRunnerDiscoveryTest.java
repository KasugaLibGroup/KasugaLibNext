package lib.kasuga.testkit;

import lib.kasuga.testkit.internal.TestLaunchConfig;
import lib.kasuga.testkit.report.ReportModels;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

final class TestRunnerDiscoveryTest {
    private static final String RESOURCE = "META-INF/kasuga/test-manifest-v1.json";

    @Test
    void discoverAcceptsGeneratedManifestAndPreservesDeclarationOrder() throws Exception {
        TestRunner.Discovery discovery = TestRunner.discover(config());
        assertNotNull(discovery);
        KasugaTest declaration = TestRunnerDiscoverySample.class.getAnnotation(KasugaTest.class);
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

    private static TestLaunchConfig config() {
        return new TestLaunchConfig("run-1", "runner-discovery-sample", "runner-discovery-sample",
                ExecutionEnvironment.HEADLESS_CLIENT, Path.of("build/testkit-api-tests"), null,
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
