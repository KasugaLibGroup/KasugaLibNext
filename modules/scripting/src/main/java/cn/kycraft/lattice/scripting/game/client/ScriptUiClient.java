package cn.kycraft.lattice.scripting.game.client;

import cn.kycraft.lattice.scene.SceneOverlay;
import cn.kycraft.lattice.scripting.game.ScriptFormDefinition;
import cn.kycraft.lattice.scripting.game.ScriptOverlay;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.phys.Vec3;

import java.util.UUID;
import java.util.function.BiConsumer;

public final class ScriptUiClient {
    private ScriptUiClient() {}

    public static LocalForm open(ScriptFormDefinition definition, BiConsumer<Boolean, String> reply) {
        Minecraft client = Minecraft.getInstance();
        ClientLevel level = ScriptGameClient.level();
        Screen previous = client.screen instanceof ScriptFormScreen form ? form.previous() : client.screen;
        UUID id = UUID.randomUUID();
        ScriptFormScreen screen = new ScriptFormScreen(id, previous, definition, reply);
        client.setScreen(screen);
        return new LocalForm(level, id, screen);
    }

    public record LocalForm(ClientLevel level, UUID id, ScriptFormScreen screen) {
        public boolean isClosed() {
            if (level != ScriptGameClient.currentLevel()) close();
            return Minecraft.getInstance().screen != screen;
        }
        public void close() {
            if (Minecraft.getInstance().screen == screen) screen.onClose();
        }
    }

    public static ScriptOverlay.View overlay() { return new Overlay(ScriptGameClient.level(), SceneOverlay.open()); }

    private static final class Overlay implements ScriptOverlay.View {
        private final ClientLevel level;
        private final SceneOverlay overlay;
        private SceneOverlay.Track track;
        private boolean closed;
        private int prompts;

        private Overlay(ClientLevel level, SceneOverlay overlay) {
            this.level = level;
            this.overlay = overlay;
        }

        @Override public boolean isClosed() {
            if (level != ScriptGameClient.currentLevel()) close();
            return closed;
        }

        @Override public void prompt(Vec3 pos, String key, String label) {
            if (prompts >= 32) throw new IllegalStateException("Too many world prompts");
            overlay.prompt(pos, key, label).visible(true);
            prompts++;
        }

        @Override public void track(String title, String artist, String album, float duration) {
            track = overlay.track(title, artist, album, duration).visible(true);
        }

        @Override public void progress(float seconds, boolean visible) {
            if (track == null) throw new IllegalStateException("Overlay has no track");
            track.seconds(seconds).visible(visible);
        }

        @Override public void fade(float seconds) { overlay.fadeFromBlack(seconds); }

        @Override public void close() {
            if (closed) return;
            closed = true;
            overlay.close();
        }
    }
}
