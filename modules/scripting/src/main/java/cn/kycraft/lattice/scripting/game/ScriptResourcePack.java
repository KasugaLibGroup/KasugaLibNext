package cn.kycraft.lattice.scripting.game;

import cn.kycraft.lattice.core.vfs.VfsPath;
import cn.kycraft.lattice.scripting.ScriptException;
import cn.kycraft.lattice.scripting.value.ScriptValue;
import cn.kycraft.lattice.scripting.value.ScriptValues;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.PackType;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** A package-owned VFS source materialized on the registration thread. */
record ScriptResourcePack(PackType type, Map<VfsPath, byte[]> files, int bytes) {
    static final int PACKAGE_BYTES = 8 * 1_048_576;
    static final int MAX_FILE_BYTES = 1_048_576;

    static ScriptResourcePack parse(String side, String namespace, ScriptValue value, int remaining)
            throws ScriptException {
        PackType type = switch (side) {
            case "assets" -> PackType.CLIENT_RESOURCES;
            case "data" -> PackType.SERVER_DATA;
            default -> throw new IllegalArgumentException("Expected resource pack type assets or data");
        };
        if (!(ScriptValues.toData(value) instanceof List<?> entries) || entries.isEmpty() || entries.size() > 256) {
            throw new IllegalArgumentException("Expected 1–256 virtual pack files");
        }

        VfsPath root = VfsPath.of(type.getDirectory()).resolve(namespace);
        Map<VfsPath, byte[]> files = new LinkedHashMap<>();
        int bytes = 0;
        for (Object entry : entries) {
            if (!(entry instanceof Map<?, ?> fields) || !(fields.get("path") instanceof String path)) {
                throw new IllegalArgumentException("A virtual pack file requires a resource path");
            }
            if (path.isEmpty() || path.length() > 240 || !ResourceLocation.isValidPath(path)) {
                throw new IllegalArgumentException("Invalid virtual pack path: " + path);
            }
            VfsPath relativePath = VfsPath.of(path).requirePortable();
            if (!relativePath.asString().equals(path)) throw new IllegalArgumentException("Invalid virtual pack path: " + path);
            VfsPath target = root.resolve(relativePath);
            if (files.containsKey(target)) throw new IllegalArgumentException("Duplicate virtual pack path: " + path);
            byte[] contents = contents(fields);
            bytes += contents.length;
            if (bytes > remaining) throw new IllegalArgumentException("Virtual pack files exceed the package byte limit");
            files.put(target, contents);
        }
        for (VfsPath path : files.keySet()) {
            for (VfsPath parent = path.parent(); !root.equals(parent); parent = parent.parent()) {
                if (files.containsKey(parent)) throw new IllegalArgumentException("Virtual pack file used as directory: " + parent);
            }
        }
        return new ScriptResourcePack(type, Map.copyOf(files), bytes);
    }

    private static byte[] contents(Map<?, ?> fields) {
        byte[] result;
        if (fields.keySet().equals(Set.of("path", "text")) && fields.get("text") instanceof String text) {
            if (text.length() > MAX_FILE_BYTES) throw new IllegalArgumentException("Virtual pack file exceeds the byte limit");
            result = text.getBytes(StandardCharsets.UTF_8);
        } else if (fields.keySet().equals(Set.of("path", "base64")) && fields.get("base64") instanceof String base64) {
            if (base64.length() > ((MAX_FILE_BYTES + 2) / 3) * 4) {
                throw new IllegalArgumentException("Virtual pack file exceeds the byte limit");
            }
            result = Base64.getDecoder().decode(base64);
        } else {
            throw new IllegalArgumentException("A virtual pack file requires either text or base64 contents");
        }
        if (result.length > MAX_FILE_BYTES) throw new IllegalArgumentException("Virtual pack file exceeds the byte limit");
        return result;
    }
}
