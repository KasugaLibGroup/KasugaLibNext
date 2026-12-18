package cn.kycraft.lattice.rendering.models.mc.java_and_bedrock.loader.be;

import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.JsonParser;

import cn.kycraft.lattice.rendering.models.uml.loaders.structural.Context;
import cn.kycraft.lattice.rendering.models.uml.math.Transform;
import cn.kycraft.lattice.structure.Pair;

import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import java.util.HashMap;

class BEBoneLayerTest {
    @Test
    void siblingPivotsDoNotMoveTheRootOrEarlierSiblings() {
        var context = new Context(new BEModelLoader("be", "test"));
        var transforms = new HashMap<String, Pair<Transform, Transform>>();
        context.setData("pivot_map", new HashMap<String, Vector3f>());
        context.setData("transform_map", transforms);
        var layer = new BEBoneLayer();
        layer.process(
                JsonParser.parseString("{\"name\":\"root\",\"pivot\":[0,0,0]}").getAsJsonObject(),
                context);
        layer.process(
                JsonParser.parseString(
                                "{\"name\":\"left\",\"parent\":\"root\",\"pivot\":[16,16,0]}")
                        .getAsJsonObject(),
                context);
        var leftBefore = transforms.get("left").getSecond().copy();
        layer.process(
                JsonParser.parseString(
                                "{\"name\":\"right\",\"parent\":\"root\",\"pivot\":[-32,16,0]}")
                        .getAsJsonObject(),
                context);
        assertEquals(0, transforms.get("root").getFirst().getPosition().length(), 1e-6);
        assertEquals(0, transforms.get("root").getSecond().getPosition().length(), 1e-6);
        assertEquals(leftBefore.getPosition(), transforms.get("left").getSecond().getPosition());
        assertEquals(new Vector3f(-1, 1, 0), transforms.get("left").getSecond().getPosition());
        assertEquals(new Vector3f(2, 1, 0), transforms.get("right").getSecond().getPosition());
        layer.process(
                JsonParser.parseString(
                                "{\"name\":\"child\",\"parent\":\"right\",\"pivot\":[-32,32,0]}")
                        .getAsJsonObject(),
                context);
        assertEquals(new Vector3f(2, 1, 0), transforms.get("right").getSecond().getPosition());
        assertEquals(new Vector3f(2, 2, 0), transforms.get("child").getSecond().getPosition());
    }
}
