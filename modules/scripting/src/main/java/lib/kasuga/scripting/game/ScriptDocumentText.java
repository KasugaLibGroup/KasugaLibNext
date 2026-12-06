package lib.kasuga.scripting.game;

import com.google.gson.JsonObject;
import com.mojang.serialization.Codec;
import lib.kasuga.content.document.DocumentComponentType;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;

record ScriptDocumentText(int x, int y, int color) {
    static ScriptDocumentText parse(JsonObject json) {
        ScriptContentDefinitions.Options options = new ScriptContentDefinitions.Options(json);
        ScriptDocumentText result = new ScriptDocumentText(options.integer("x", 4, 0, 127),
                options.integer("y", 4, 0, 127), options.integer("color", 0xffffff, 0, 0xffffff) | 0xff000000);
        options.finish();
        return result;
    }

    static final class Type extends DocumentComponentType<String> {
        private static final int MAX_LENGTH = 256;
        private static final Codec<String> CODEC = Codec.string(0, MAX_LENGTH);
        private static final StreamCodec<? super FriendlyByteBuf, String> NETWORK_CODEC = ByteBufCodecs.stringUtf8(MAX_LENGTH);

        @Override public Codec<String> codec() { return CODEC; }
        @Override public StreamCodec<? super FriendlyByteBuf, String> networkCodec() { return NETWORK_CODEC; }
        @Override public boolean readable() { return true; }

        @Override public String convert(Object value) {
            if (value instanceof String text && text.length() <= MAX_LENGTH) return text;
            throw new IllegalArgumentException("Document text must be at most 256 characters");
        }

        @Override public String convertBack(String value) { return value; }
    }
}
