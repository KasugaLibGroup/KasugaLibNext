package cn.kycraft.lattice.test.scripting.discovery;

import cn.kycraft.lattice.core.resource.lifecycle.LogicalSide;
import cn.kycraft.lattice.scripting.ScriptEngineType;
import cn.kycraft.lattice.scripting.ScriptException;
import cn.kycraft.lattice.scripting.discovery.PackageInfo;
import cn.kycraft.lattice.scripting.discovery.ScriptPackage;
import cn.kycraft.lattice.scripting.discovery.ScriptThreadGroup;
import cn.kycraft.lattice.scripting.module.PackageRegistry;
import cn.kycraft.lattice.scripting.module.ResolvedPackage;
import cn.kycraft.lattice.test.scripting.MockModuleResolver;
import cn.kycraft.lattice.test.scripting.MockScriptEngine;
import cn.kycraft.lattice.test.scripting.TestScopedPackResources;
import net.neoforged.testframework.junit.EphemeralTestServerProvider;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import java.io.InputStream;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

@ExtendWith(EphemeralTestServerProvider.class)
public class ScriptPackageTest {

    private ScriptEngineType<MockScriptEngine> createMockEngineType() {
        MockScriptEngine mockInstance = new MockScriptEngine();
        ScriptEngineType<MockScriptEngine> type = ScriptEngineType.<MockScriptEngine>builder(() -> mockInstance)
            .scriptType("mock")
            .resolver(new MockModuleResolver())
            .build();
        mockInstance.setType(type);
        return type;
    }

    private ResolvedPackage createResolved(String name, String packRelativeRoot, List<String> commonEntries) {
        PackageInfo info = new PackageInfo(
            name, "mock", null, "1.0.0", "index",
            List.of(),
            new PackageInfo.EntryConfig(List.of(), List.of(), commonEntries)
        );
        TestScopedPackResources pack = new TestScopedPackResources(Path.of("."), "test-pack");
        return new ResolvedPackage(info, pack, packRelativeRoot, createMockEngineType());
    }

    @Test
    public void shouldBuildTreeWithCorrectStructure() {
        ScriptPackage root = new ScriptPackage();
        ScriptPackage child1 = new ScriptPackage(createResolved("@test/a", "scripts/a", List.of()));
        ScriptPackage child2 = new ScriptPackage(createResolved("@test/b", "scripts/b", List.of()));

        root.addChild(child1);
        root.addChild(child2);

        assertEquals(2, root.children().size());
        assertSame(child1, root.children().get(0));
        assertSame(child2, root.children().get(1));

        // Root is anonymous
        assertNull(root.info());
        assertNull(root.getResolved());
        assertNull(root.engine());

        // Children have correct names
        assertEquals("@test/a", root.children().get(0).info().name());
        assertEquals("@test/b", root.children().get(1).info().name());
    }

    @Test
    public void shouldExposeInfoWithCorrectValues() {
        ResolvedPackage resolved = createResolved("@test/math", "scripts", List.of("index"));
        ScriptPackage pkg = new ScriptPackage(resolved);

        assertEquals("@test/math", pkg.info().name());
        assertEquals("mock", pkg.info().engine());
        assertEquals("1.0.0", pkg.info().version());
        assertEquals("index", pkg.info().main());
        assertEquals("mock", pkg.engine().scriptType);
        assertEquals("scripts", pkg.getResolved().packRelativeRoot());
    }

    @Test
    public void shouldHandleAnonymousPackageWithNullFields() {
        ScriptPackage pkg = new ScriptPackage();
        assertNull(pkg.getResolved());
        assertNull(pkg.info());
        assertNull(pkg.engine());
        assertTrue(pkg.children().isEmpty());
    }

    @Test
    public void shouldHaveAllEntryTypesWithCorrectNames() {
        PackageInfo info = new PackageInfo(
            "@test/entries", "mock", null, "1.0.0", "index",
            List.of(),
            new PackageInfo.EntryConfig(
                List.of("server-init"),
                List.of("client-init"),
                List.of("common-init", "common-second")
            )
        );
        TestScopedPackResources pack = new TestScopedPackResources(Path.of("."), "test-pack");
        ResolvedPackage resolved = new ResolvedPackage(info, pack, "scripts", createMockEngineType());

        ScriptPackage pkg = new ScriptPackage(resolved);
        assertEquals(List.of("server-init"), pkg.info().entry().server());
        assertEquals(List.of("client-init"), pkg.info().entry().client());
        assertEquals(List.of("common-init", "common-second"), pkg.info().entry().common());
        assertEquals(4, pkg.info().entry().server().size()
            + pkg.info().entry().client().size()
            + pkg.info().entry().common().size());
    }

    @Test
    void failedGameEntryIsNeverActivated() throws Exception {
        AtomicInteger entries = new AtomicInteger();
        MockScriptEngine engine = new MockScriptEngine() {
            @Override
            public void executeEntry(String name, InputStream source) throws ScriptException {
                entries.incrementAndGet();
                throw new ScriptException("Intentional script startup failure");
            }
        };
        ScriptEngineType<MockScriptEngine> type = ScriptEngineType.builder(() -> engine)
                .scriptType("mock").resolver(new MockModuleResolver()).build();
        engine.setType(type);
        PackageInfo info = new PackageInfo("@test/broken-game", "mock", null, null, null, List.of(),
                new PackageInfo.EntryConfig(List.of(), List.of(), List.of("index", "index")));
        Path fixture = Path.of(getClass().getResource("/packs/mock_pack").toURI());
        ResolvedPackage resolved = new ResolvedPackage(info, new TestScopedPackResources(fixture, "test"), "scripts", type);

        AtomicBoolean activated = new AtomicBoolean();
        CompletableFuture<Void> terminated = new CompletableFuture<>();
        PackageRegistry packages = new PackageRegistry();
        ScriptThreadGroup group = new ScriptThreadGroup("failedGameEntry", null);
        try {
            new ScriptPackage(resolved).startInGame(group, LogicalSide.SERVER, owner -> packages, (owner, thread, script) -> {
                thread.onTermination(() -> terminated.complete(null));
                return () -> activated.set(true);
            });
            terminated.get(5, TimeUnit.SECONDS);
            assertEquals(1, entries.get());
            assertFalse(activated.get());
        } finally {
            group.shutdown().get(5, TimeUnit.SECONDS);
        }
    }
}
