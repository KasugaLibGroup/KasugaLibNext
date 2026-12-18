package cn.kycraft.lattice.scripting.game;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import cn.kycraft.lattice.core.resource.routing.StrictResourceJson;
import cn.kycraft.lattice.core.resource.script.ScriptContract;
import cn.kycraft.lattice.scripting.ScriptException;
import cn.kycraft.lattice.scripting.value.ScriptValue;
import cn.kycraft.lattice.scripting.value.ScriptValues;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;

import java.util.List;
import java.util.LinkedHashMap;
import java.util.Map;

final class GameData {
    private static final Gson GSON = new GsonBuilder().serializeNulls().create();
    private static final ScriptContract OBJECT = new ScriptContract(List.of(), ScriptContract.Type.OBJECT);

    private GameData() {}

    static ResourceLocation id(String value) {
        return ResourceLocation.parse(value);
    }

    static String name(String value) {
        if (value.isEmpty() || value.length() > 96 || !value.matches("[a-z0-9_.:/-]+")) {
            throw new IllegalArgumentException("Invalid game API identifier: " + value);
        }
        return value;
    }

    static double coordinate(Number value) {
        double number = value.doubleValue();
        if (!Double.isFinite(number)) throw new IllegalArgumentException("Expected a finite number");
        return number;
    }

    static Vec3 vector(Number x, Number y, Number z) {
        return new Vec3(coordinate(x), coordinate(y), coordinate(z));
    }

    static JsonObject object(ScriptValue value) throws ScriptException {
        return parse(encode(value, 16_384));
    }

    static JsonElement json(ScriptValue value, int maximumLength) throws ScriptException {
        return json(encode(value, maximumLength));
    }

    static String encode(ScriptValue value, int maximumLength) throws ScriptException {
        Object data = ScriptValues.toData(value);
        // Wrap to validate primitive and array values with the same contract as object payloads.
        Map<String, Object> root = new LinkedHashMap<>();
        root.put("value", data);
        return bounded(GSON.toJson(OBJECT.freezeResult(root)), maximumLength);
    }

    static String encodeJson(JsonElement value, int maximumLength) {
        JsonObject root = new JsonObject();
        root.add("value", value);
        return bounded(GSON.toJson(root), maximumLength);
    }

    private static String bounded(String json, int maximumLength) {
        if (json.length() > maximumLength) throw new IllegalArgumentException("Game API data is too large");
        return json;
    }

    static JsonObject parse(String encoded) {
        return StrictResourceJson.object(json(encoded));
    }

    static Object decode(String encoded) {
        return GSON.fromJson(json(encoded), Object.class);
    }

    static JsonElement json(String encoded) {
        return root(encoded).get("value");
    }

    private static JsonObject root(String encoded) {
        JsonObject root = StrictResourceJson.parse(encoded, 33);
        if (root.size() != 1 || !root.has("value")) throw new IllegalArgumentException("Invalid encoded script data");
        return root;
    }
}
