package cn.kycraft.lattice.scripting.game;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.serialization.Codec;
import cn.kycraft.lattice.content.document.DocumentComponentType;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

record ScriptDocumentText(List<Layer> layers) {
    private static final int SIZE = 128;
    private static final int MAX_TEXT_LENGTH = 256;

    sealed interface Layer permits Text, Quad {}
    record Text(int x, int y, int color, @Nullable String value, String prefix, String suffix) implements Layer {
        String resolve(String data) { return prefix + (value == null ? data : value) + suffix; }
    }
    record Quad(int x, int y, int width, int height, int color, @Nullable ResourceLocation texture) implements Layer {}

    static ScriptDocumentText parse(JsonObject json) {
        ScriptContentDefinitions.Options options = new ScriptContentDefinitions.Options(json);
        JsonElement layers = json.remove("layers");
        if (layers == null) {
            Text text = new Text(position(options, "x"), position(options, "y"), color(options), null, "", "");
            options.finish();
            return new ScriptDocumentText(List.of(text));
        }
        options.finish();
        if (!layers.isJsonArray() || layers.getAsJsonArray().isEmpty() || layers.getAsJsonArray().size() > 32) {
            throw new IllegalArgumentException("Expected 1–32 document layers");
        }
        List<Layer> parsed = new ArrayList<>();
        for (JsonElement entry : layers.getAsJsonArray()) parsed.add(layer(entry));
        return new ScriptDocumentText(List.copyOf(parsed));
    }

    private static Layer layer(JsonElement entry) {
        if (!entry.isJsonObject()) throw new IllegalArgumentException("Expected document layer object");
        ScriptContentDefinitions.Options options = new ScriptContentDefinitions.Options(entry.getAsJsonObject());
        String kind = options.string("type", "");
        int x = position(options, "x"), y = position(options, "y");
        int color = color(options);
        Layer layer = switch (kind) {
            case "text" -> new Text(x, y, color, text(options, "text", null),
                    text(options, "prefix", ""), text(options, "suffix", ""));
            case "rectangle", "texture" -> {
                int width = options.integer("width", Math.min(16, SIZE - x), 1, SIZE - x);
                int height = options.integer("height", Math.min(16, SIZE - y), 1, SIZE - y);
                ResourceLocation texture = kind.equals("texture") ? GameData.id(options.string("texture", "")) : null;
                yield new Quad(x, y, width, height, color, texture);
            }
            default -> throw new IllegalArgumentException("Unknown document layer type " + kind);
        };
        options.finish();
        return layer;
    }

    private static int position(ScriptContentDefinitions.Options options, String key) {
        return options.integer(key, 4, 0, SIZE - 1);
    }

    private static int color(ScriptContentDefinitions.Options options) {
        return options.integer("color", 0xffffff, 0, 0xffffff) | 0xff000000;
    }

    private static @Nullable String text(ScriptContentDefinitions.Options options, String key, @Nullable String fallback) {
        String text = options.string(key, fallback);
        if (text != null && text.length() > MAX_TEXT_LENGTH) throw new IllegalArgumentException("Document text exceeds 256 characters");
        return text;
    }

    static final class Type extends DocumentComponentType<String> {
        private static final Codec<String> CODEC = Codec.string(0, MAX_TEXT_LENGTH);
        private static final StreamCodec<? super FriendlyByteBuf, String> NETWORK_CODEC = ByteBufCodecs.stringUtf8(MAX_TEXT_LENGTH);

        @Override public Codec<String> codec() { return CODEC; }
        @Override public StreamCodec<? super FriendlyByteBuf, String> networkCodec() { return NETWORK_CODEC; }
        @Override public boolean readable() { return true; }

        @Override public String convert(Object value) {
            if (value instanceof String text && text.length() <= MAX_TEXT_LENGTH) return text;
            throw new IllegalArgumentException("Document text must be at most 256 characters");
        }

        @Override public String convertBack(String value) { return value; }
    }
}
