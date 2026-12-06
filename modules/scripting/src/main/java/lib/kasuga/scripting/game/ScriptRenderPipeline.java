package lib.kasuga.scripting.game;

import com.google.gson.JsonElement;
import lib.kasuga.scripting.ScriptException;
import lib.kasuga.scripting.security.Api;
import lib.kasuga.scripting.value.ReusableScriptHandle;
import lib.kasuga.scripting.value.ScriptFunction;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

public final class ScriptRenderPipeline implements ReusableScriptHandle, ScriptHostResources.Resource {
    public record Stage(ResourceLocation shader, String colorSampler, @Nullable String depthSampler, float scale) {}
    public record Definition(List<Stage> passes, int priority, @Nullable String view) {
        static Definition parse(com.google.gson.JsonObject json) {
            ScriptContentDefinitions.Options options = new ScriptContentDefinitions.Options(json);
            JsonElement passes = json.remove("passes");
            if (passes == null || !passes.isJsonArray() || passes.getAsJsonArray().isEmpty()
                    || passes.getAsJsonArray().size() > 8) {
                throw new IllegalArgumentException("Expected between 1 and 8 post-process passes");
            }
            List<Stage> stages = new ArrayList<>();
            for (JsonElement pass : passes.getAsJsonArray()) {
                if (!pass.isJsonObject()) throw new IllegalArgumentException("Expected a post-process pass object");
                ScriptContentDefinitions.Options fields = new ScriptContentDefinitions.Options(pass.getAsJsonObject());
                String shader = fields.string("shader", "");
                if (shader.isEmpty()) throw new IllegalArgumentException("Post-process pass requires a shader resource");
                String color = sampler(fields.string("colorSampler", "SceneSampler"));
                String depth = fields.string("depthSampler", "");
                if (color.equals(depth)) throw new IllegalArgumentException("Color and depth samplers must have different names");
                stages.add(new Stage(GameData.id(shader), color, depth.isEmpty() ? null : sampler(depth),
                        fields.number("scale", 1, .125F, 1)));
                fields.finish();
            }
            int priority = options.integer("priority", 0, -1000, 1000);
            String view = options.string("view", "");
            if (view.length() > 160) throw new IllegalArgumentException("Camera view ID is too long");
            options.finish();
            if (stages.getLast().scale() != 1) throw new IllegalArgumentException("The final pass uses the view size");
            return new Definition(List.copyOf(stages), priority, view.isEmpty() ? null : view);
        }

        private static String sampler(String name) {
            if (!name.matches("[A-Za-z_][A-Za-z_0-9]{0,63}")) throw new IllegalArgumentException("Invalid sampler name");
            return name;
        }
    }

    public interface Pipeline {
        boolean isClosed();
        Map<String, Object> snapshot();
        void enabled(boolean enabled);
        void close();
    }

    private final ScriptGame game;
    private final Pipeline pipeline;

    ScriptRenderPipeline(ScriptGame game, Pipeline pipeline) {
        this.game = game;
        this.pipeline = pipeline;
    }

    @Api public void get(ScriptFunction done) throws ScriptException { game.call(done, pipeline::snapshot); }
    @Api public void enabled(boolean enabled, ScriptFunction done) throws ScriptException {
        game.call(done, () -> {
            if (isClosed()) return false;
            pipeline.enabled(enabled);
            return true;
        });
    }

    @Api public void remove(ScriptFunction done) throws ScriptException {
        game.call(done, () -> {
            if (isClosed()) return false;
            close();
            return true;
        });
    }

    @Override public boolean isClosed() { return pipeline.isClosed(); }
    @Override public void close() { pipeline.close(); }
}
