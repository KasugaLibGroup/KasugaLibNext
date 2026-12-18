package cn.kycraft.lattice.test.scripting;

import cn.kycraft.lattice.scripting.ScriptEngineType;
import cn.kycraft.lattice.scripting.discovery.PackageSystem;
import cn.kycraft.lattice.scripting.module.PackageRegistry;
import cn.kycraft.lattice.scripting.module.ResolvedPackage;
import cn.kycraft.lattice.Lattice;
import cn.kycraft.lattice.scripting.ScriptEngineRegistry;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.neoforged.testframework.junit.EphemeralTestServerProvider;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import java.net.URISyntaxException;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

@ExtendWith(EphemeralTestServerProvider.class)
public class ScriptRuntimeTest {

    private PackageSystem packageSystem;
    private PackageRegistry packageRegistry;
    private ScriptEngineRegistry engineRegistry;

    @BeforeEach
    void setUp() {
        packageSystem = Lattice.getBean(PackageSystem.class);
        packageRegistry = Lattice.getBean(PackageRegistry.class);
        engineRegistry = Lattice.getBean(ScriptEngineRegistry.class);
        packageSystem.init();
        packageRegistry.clear();

        MockScriptEngine mockInstance = new MockScriptEngine();
        ScriptEngineType<MockScriptEngine> mockEngine = ScriptEngineType.<MockScriptEngine>builder(() -> mockInstance)
            .scriptType("mock")
            .resolver(new MockModuleResolver())
            .build();
        mockInstance.setType(mockEngine);

        engineRegistry.register(
            ResourceLocation.fromNamespaceAndPath("test", "mock"),
            List.of("mock"),
            mockEngine,
            0
        );
    }

    private TestScopedPackResources loadTestPack(String packName) throws URISyntaxException {
        Path packPath = Path.of(getClass().getResource("/packs/" + packName).toURI());
        return new TestScopedPackResources(packPath, packName);
    }

    @Test
    public void shouldScanAndRegisterPackages(MinecraftServer server) throws URISyntaxException {
        TestScopedPackResources pack = loadTestPack("mock_pack");
        List<ResolvedPackage> discovered = packageSystem.scan(pack);

        assertFalse(discovered.isEmpty());
        assertNotNull(packageRegistry.lookup("@test/mock-pack"));
        assertNotNull(packageRegistry.lookup("@test/math"));
    }

    @Test
    public void shouldSkipPackWithoutToml(MinecraftServer server) throws URISyntaxException {
        TestScopedPackResources pack = loadTestPack("no_toml_pack");
        List<ResolvedPackage> discovered = packageSystem.scan(pack);
        assertTrue(discovered.isEmpty());
    }

    @Test
    public void shouldHandleScopedPackages(MinecraftServer server) throws URISyntaxException {
        TestScopedPackResources pack = loadTestPack("scoped_pack");
        List<ResolvedPackage> discovered = packageSystem.scan(pack);

        assertNotNull(packageRegistry.lookup("@scope/alpha"));
        assertNotNull(packageRegistry.lookup("@scope/beta"));
    }

    @Test
    public void shouldResolveEngine(MinecraftServer server) throws URISyntaxException {
        TestScopedPackResources pack = loadTestPack("mock_pack");
        List<ResolvedPackage> discovered = packageSystem.scan(pack);

        for (ResolvedPackage pkg : discovered) {
            assertNotNull(pkg.engine());
            assertEquals("mock", pkg.engine().scriptType);
        }
    }
}
