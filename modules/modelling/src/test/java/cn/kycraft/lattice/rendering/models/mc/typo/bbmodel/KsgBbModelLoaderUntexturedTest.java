package cn.kycraft.lattice.rendering.models.mc.typo.bbmodel;

import cn.kycraft.lattice.rendering.models.uml.structure.Model;
import cn.kycraft.lattice.rendering.models.uml.structure.basic.Mesh;
import cn.kycraft.lattice.rendering.models.uml.structure.basic.Vertex;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Untextured and unreferenceable faces in .bbmodel files must still produce geometry. */
class KsgBbModelLoaderUntexturedTest {

    private static final String CUBE_FACES = """
            "faces":{
              "north":{"uv":[0,0,16,16]},
              "south":{"uv":[0,0,16,16]},
              "east":{"uv":[0,0,16,16]},
              "west":{"uv":[0,0,16,16]},
              "up":{"uv":[0,0,16,16]},
              "down":{"uv":[0,0,16,16]}
            }
            """;

    @Test
    void untexturedCubeProducesCompleteGeometryBoundToSkeleton() {
        String json = """
                {
                  "resolution": {"width": 16, "height": 16},
                  "textures": [],
                  "elements": [
                    {
                      "uuid": "cube", "type": "cube", "from": [0, 0, 0], "to": [16, 16, 16],
                      "origin": [8, 8, 8], %s
                    }
                  ],
                  "outliner": []
                }
                """.formatted(CUBE_FACES);

        Model model = KsgBbModelLoader.loadGeometry(
                ResourceLocation.fromNamespaceAndPath("lattice", "models/untextured_cube.bbmodel"), json);

        assertEquals(6, model.getMeshes().length);
        assertEquals(24, model.getVertices().length);
        assertEquals(1, model.getVertices()[0].getBinding().getWeights().length);
        for (Mesh mesh : model.getMeshes()) {
            assertEquals(4, mesh.getVertices().length);
            for (Vertex vertex : mesh.getVertices()) {
                assertNotNull(vertex.getBinding(), "fallback face vertex must bind to the skeleton");
            }
        }
    }

    @Test
    void outOfRangeFaceTextureFallsBackToDefaultMaterial() {
        String json = """
                {
                  "resolution": {"width": 16, "height": 16},
                  "textures": [
                    {"id": "0", "name": "missing.png", "source": "lattice:textures/missing.png",
                     "width": 16, "height": 16}
                  ],
                  "elements": [
                    {
                      "uuid": "cube", "type": "cube", "from": [0, 0, 0], "to": [16, 16, 16],
                      "origin": [8, 8, 8],
                      "faces": {
                        "north": {"uv": [0, 0, 16, 16], "texture": 7},
                        "south": {"uv": [0, 0, 16, 16], "texture": 7},
                        "east": {"uv": [0, 0, 16, 16], "texture": 7},
                        "west": {"uv": [0, 0, 16, 16], "texture": 7},
                        "up": {"uv": [0, 0, 16, 16], "texture": 7},
                        "down": {"uv": [0, 0, 16, 16], "texture": 7}
                      }
                    }
                  ],
                  "outliner": []
                }
                """;

        Model model = KsgBbModelLoader.loadGeometry(
                ResourceLocation.fromNamespaceAndPath("lattice", "models/bad_index.bbmodel"), json);

        assertEquals(6, model.getMeshes().length);
        assertEquals(24, model.getVertices().length);
        assertTrue(model.getMeshes()[0].getVertices().length == 4);
    }
}
