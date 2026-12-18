package cn.kycraft.lattice.library;

import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LibraryModMetadataTest {

    @Test
    void aggregateMetadataDeclaresLibraryIdentity() throws IOException {
        var entries = resource("META-INF/neoforge.mods.toml").lines()
                .map(line -> line.split("#", 2)[0].strip())
                .toList();

        assertTrue(entries.contains("modId=\"lattice\""));
        assertTrue(entries.contains("displayName=\"Lattice\""));
        assertTrue(entries.contains("[[dependencies.lattice]]"));
    }

    @Test
    void aggregateMetadataLoadsAllMixinConfigs() throws IOException {
        String metadata = resource("META-INF/neoforge.mods.toml");
        for (String suffix : new String[]{"", "_scripting", "_iris", "_create"}) {
            String path = "lattice" + suffix + ".mixins.json";
            assertTrue(metadata.lines().anyMatch(line -> line.strip().equals("config=\"" + path + "\"")), path);
            var config = JsonParser.parseString(resource(path)).getAsJsonObject();
            assertTrue(config.get("package").getAsString().startsWith("cn.kycraft.lattice."), path);
        }
    }

    @Test
    void mainShadersResolveInTheLibraryNamespace() throws IOException {
        String folder = "assets/lattice/shaders/core/";
        for (String name : new String[]{"lattice_main", "lattice_global_batch"}) {
            var shader = JsonParser.parseString(resource(folder + name + ".json")).getAsJsonObject();
            assertEquals("lattice:" + name, shader.get("vertex").getAsString());
            assertEquals("lattice:lattice_main", shader.get("fragment").getAsString());
            assertTrue(resource(folder + name + ".vsh").contains("void main"));
        }
        assertTrue(resource(folder + "lattice_main.fsh").contains("void main"));
    }

    @Test
    void createMixinConfigDeclaresBezierConnectionMixinOnClient() throws IOException {
        String config = resource("lattice_create.mixins.json");

        assertTrue(config.contains("client.BezierConnectionMixin"));
    }

    @Test
    void createPluginControlsOptionalTrainMixins() throws IOException {
        String config = resource("lattice_create.mixins.json");
        assertTrue(config.contains("cn.kycraft.lattice.create.compat.CreateMixinPlugin"));
        assertTrue(config.contains("drive.LoconauticsGhostMixin"));
        assertTrue(config.contains("drive.SimurailBogeyMixin"));
        String metadata = resource("META-INF/neoforge.mods.toml").replace("\r\n", "\n");
        assertTrue(metadata.contains("config=\"lattice_create.mixins.json\"\nrequiredMods=[\"create\"]"));
    }

    private static String resource(String path) throws IOException {
        try (InputStream stream = LibraryModMetadataTest.class.getClassLoader().getResourceAsStream(path)) {
            if (stream == null) {
                throw new IOException("Missing resource " + path);
            }
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
