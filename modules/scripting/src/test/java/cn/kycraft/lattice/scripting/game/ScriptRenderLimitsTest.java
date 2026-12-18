package cn.kycraft.lattice.scripting.game;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import cn.kycraft.lattice.scripting.value.ScriptArray;
import cn.kycraft.lattice.scripting.value.ScriptPrimitive;
import cn.kycraft.lattice.scripting.value.ScriptValue;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class ScriptRenderLimitsTest {
    @Test
    void acceptsFullBufferCapacity() throws Exception {
        float[] values = ScriptGpuBuffer.values(numbers(65_536));
        assertEquals(65_536, values.length);
        assertEquals(1.5f, values[65_535]);
        assertThrows(IllegalArgumentException.class, () -> ScriptGpuBuffer.values(numbers(65_540)));
        assertThrows(IllegalArgumentException.class, () -> ScriptGpuBuffer.values(numbers(5)));
    }

    @Test
    void countsTargetInputsAndExternalTexturesAgainstTheSameLimit() {
        assertEquals(4, ScriptRenderPipeline.Definition.graph(graph(4)).passes().getLast().textures().size());
        assertThrows(IllegalArgumentException.class, () -> ScriptRenderPipeline.Definition.graph(graph(5)));
    }

    private static JsonObject graph(int textureCount) {
        JsonObject target = new JsonObject();
        target.addProperty("id", "scene");
        JsonArray targets = new JsonArray();
        targets.add(target);
        JsonObject copy = new JsonObject();
        copy.addProperty("to", "scene");
        copy.addProperty("copy", "main");
        JsonObject pass = new JsonObject();
        pass.addProperty("to", "main");
        pass.addProperty("shader", "test:shader");
        JsonArray inputs = new JsonArray();
        for (int index = 0; index < 8; index++) {
            JsonObject input = new JsonObject();
            input.addProperty("target", "scene");
            input.addProperty("sampler", "Input" + index);
            inputs.add(input);
        }
        JsonArray textures = new JsonArray();
        for (int index = 0; index < textureCount; index++) {
            JsonObject texture = new JsonObject();
            texture.addProperty("texture", "test:texture");
            texture.addProperty("sampler", "Texture" + index);
            textures.add(texture);
        }
        pass.add("inputs", inputs);
        pass.add("textures", textures);
        JsonArray passes = new JsonArray();
        passes.add(copy);
        passes.add(pass);
        JsonObject graph = new JsonObject();
        graph.add("targets", targets);
        graph.add("passes", passes);
        return graph;
    }

    private static ScriptArray numbers(int count) {
        ScriptPrimitive number = (ScriptPrimitive) Proxy.newProxyInstance(ScriptPrimitive.class.getClassLoader(),
                new Class<?>[]{ScriptPrimitive.class}, (proxy, method, arguments) -> switch (method.getName()) {
                    case "getValue" -> 1.5;
                    case "close" -> null;
                    default -> throw new UnsupportedOperationException(method.getName());
                });
        return new ScriptArray() {
            @Override public ScriptValue[] asArray() {
                ScriptValue[] elements = new ScriptValue[count];
                Arrays.fill(elements, number);
                return elements;
            }
            @Override public ScriptArray cloneValue() { return this; }
            @Override public String asString() { throw new UnsupportedOperationException(); }
            @Override public void close() {}
        };
    }
}
