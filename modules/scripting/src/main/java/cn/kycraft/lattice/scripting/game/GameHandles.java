package cn.kycraft.lattice.scripting.game;

import java.util.LinkedHashMap;
import java.util.function.Function;

/** Package-owned cache shared by the script and host threads. Eviction does not invalidate a handle the script is still using. */
final class GameHandles<K, V> {
    private final LinkedHashMap<K, V> handles = new LinkedHashMap<>(16, 0.75f, true);

    synchronized V get(K key, Function<K, V> create) {
        V handle = handles.computeIfAbsent(key, create);
        if (handles.size() > 256) handles.pollFirstEntry();
        return handle;
    }
}
