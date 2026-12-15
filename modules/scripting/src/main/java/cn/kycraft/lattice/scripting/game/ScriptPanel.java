package cn.kycraft.lattice.scripting.game;

import com.google.gson.JsonObject;
import cn.kycraft.lattice.scripting.ScriptException;
import cn.kycraft.lattice.scripting.security.Api;
import cn.kycraft.lattice.scripting.value.ReusableScriptHandle;
import cn.kycraft.lattice.scripting.value.ScriptFunction;
import cn.kycraft.lattice.scripting.value.ScriptValue;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.Locale;
import java.util.Map;

public final class ScriptPanel implements ReusableScriptHandle, ScriptHostResources.Resource {
    enum Mode { SCREEN, HUD, WORLD }

    record Placement(Vec3 position, float yaw, float pitch, float roll, float scale) {
        static Placement parse(ScriptContentDefinitions.Options options) {
            return new Placement(new Vec3(options.numberInRange("x", 0, -30_000_000, 30_000_000),
                    options.numberInRange("y", 0, -30_000_000, 30_000_000),
                    options.numberInRange("z", 0, -30_000_000, 30_000_000)),
                    options.number("yaw", 0, -360, 360), options.number("pitch", 0, -90, 90),
                    options.number("roll", 0, -360, 360), options.number("scale", .01f, .001f, .25f));
        }
    }

    record Definition(Mode mode, ScriptMenuDefinition tree, int left, int top, @Nullable Placement placement) {
        static Definition parse(JsonObject json) {
            ScriptContentDefinitions.Options options = new ScriptContentDefinitions.Options(json);
            Mode mode = switch (options.string("mode", "screen")) {
                case "screen" -> Mode.SCREEN;
                case "hud" -> Mode.HUD;
                case "world" -> Mode.WORLD;
                default -> throw new IllegalArgumentException("Unknown script panel mode");
            };
            int left = mode == Mode.HUD ? options.integer("left", 8, 0, 2048) : 0;
            int top = mode == Mode.HUD ? options.integer("top", 8, 0, 2048) : 0;
            Placement placement = mode == Mode.WORLD ? Placement.parse(options) : null;
            if (json.has("backend")) throw new IllegalArgumentException("Panel definitions use native widgets");
            json.addProperty("backend", "vanilla");
            ScriptMenuDefinition tree = ScriptMenuDefinition.parse(json);
            ScriptNativeMenuLayout layout = ScriptNativeMenuLayout.of(tree);
            if (layout.height() > 512) throw new IllegalArgumentException("Panel height exceeds 512 pixels");
            for (ScriptNativeMenuLayout.Cell cell : layout.cells()) {
                if (cell.node() instanceof ScriptMenuDefinition.ItemSlot) {
                    throw new IllegalArgumentException("Inventory slots require a server menu");
                }
                if (mode == Mode.HUD && (cell.node() instanceof ScriptMenuDefinition.Button
                        || cell.node() instanceof ScriptMenuDefinition.Control)) {
                    throw new IllegalArgumentException("Interactive controls require a screen or world panel");
                }
            }
            return new Definition(mode, tree, left, top, placement);
        }
    }

    interface View {
        boolean isClosed();
        void setProgress(String id, float value);
        void placement(Placement placement);
        boolean openPointer();
        void close();
    }

    private final ScriptGame game;
    private final ResourceLocation id;
    private final Definition definition;
    private final View view;

    ScriptPanel(ScriptGame game, ResourceLocation id, Definition definition, View view) {
        this.game = game;
        this.id = id;
        this.definition = definition;
        this.view = view;
    }

    @Api public String id() { return id.toString(); }

    @Api public void get(ScriptFunction done) throws ScriptException {
        game.call(done, () -> Map.of("id", id(), "mode", definition.mode().name().toLowerCase(Locale.ROOT),
                "closed", isClosed()));
    }

    @Api public void setProgress(String id, Number value, ScriptFunction done) throws ScriptException {
        double next = GameData.coordinate(value);
        if (next < 0 || next > 1) throw new IllegalArgumentException("Panel progress must be between 0 and 1");
        if (!definition.tree().progress().containsKey(id)) throw new IllegalArgumentException("Unknown panel progress id: " + id);
        game.call(done, () -> {
            if (isClosed()) return false;
            view.setProgress(id, (float) next);
            return true;
        });
    }

    @Api public void placement(ScriptValue definition, ScriptFunction done) throws ScriptException {
        if (this.definition.mode() != Mode.WORLD) throw new IllegalStateException("This panel has no world placement");
        ScriptContentDefinitions.Options options = new ScriptContentDefinitions.Options(GameData.object(definition));
        Placement placement = Placement.parse(options);
        options.finish();
        game.call(done, () -> {
            if (isClosed()) return false;
            view.placement(placement);
            return true;
        });
    }

    @Api public void openPointer(ScriptFunction done) throws ScriptException {
        if (definition.mode() != Mode.WORLD) throw new IllegalStateException("This panel has no world placement");
        game.call(done, () -> !isClosed() && view.openPointer());
    }

    @Api public void remove(ScriptFunction done) throws ScriptException {
        game.call(done, () -> {
            if (isClosed()) return false;
            close();
            return true;
        });
    }

    @Override public boolean isClosed() { return view.isClosed(); }
    @Override public void close() { view.close(); }
}
