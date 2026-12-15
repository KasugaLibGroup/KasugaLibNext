package cn.kycraft.lattice.testkit;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;

/** Captures a block identifier, sorted state properties, and optional persistent data. */
public record BlockDataSnapshot(String blockId, Map<String, String> properties, TestValue blockEntityData)
        implements TestValue {
    /** Creates a snapshot with a sorted immutable copy of its properties. */
    public BlockDataSnapshot {
        Objects.requireNonNull(blockId, "blockId");
        properties = Collections.unmodifiableMap(new TreeMap<>(Objects.requireNonNull(properties, "properties")));
        if (blockEntityData != null) blockEntityData = TestValue.of(blockEntityData.toJsonValue());
    }

    /** Returns the block registry identifier. */
    @Override
    public String blockId() {
        return blockId;
    }

    /** Returns the properties in an immutable key-sorted map. */
    @Override
    public Map<String, String> properties() {
        return properties;
    }

    /** Returns the optional persistent block entity data. */
    @Override
    public TestValue blockEntityData() {
        return blockEntityData;
    }

    /** Returns the strict JSON object representation of this snapshot. */
    @Override
    public Object toJsonValue() {
        Map<String, Object> value = new LinkedHashMap<>();
        value.put("blockId", blockId);
        value.put("properties", properties);
        value.put("blockEntityData", blockEntityData == null ? null : blockEntityData.toJsonValue());
        return Collections.unmodifiableMap(value);
    }
}
