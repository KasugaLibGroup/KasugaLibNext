package cn.kycraft.lattice.testkit;

import java.util.LinkedHashMap;
import java.util.Map;

/** Immutable snapshot of the optional Iris shader state for one client. */
public record ShaderState(boolean available, boolean enabled, String packName) {
    /** Result returned when Iris is not present in this test runtime. */
    public static ShaderState unavailable() {
        return new ShaderState(false, false, null);
    }

    /** Names the JSON-safe representation used in step expected/actual values. */
    public Object toJsonValue() {
        Map<String, Object> value = new LinkedHashMap<>();
        value.put("available", available);
        value.put("enabled", enabled);
        value.put("packName", packName);
        return value;
    }
}
