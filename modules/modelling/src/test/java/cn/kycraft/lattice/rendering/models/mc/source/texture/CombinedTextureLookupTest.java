package cn.kycraft.lattice.rendering.models.mc.source.texture;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/** Pure lookup snapshot assembly: unresolved registered identifiers fall back to the current missing entry. */
class CombinedTextureLookupTest {

    @Test
    void registeredIdentifiersWithoutContentMapToTheCurrentMissingSprites() {
        Map<Object, String> resolved = new HashMap<>();
        resolved.put("ok", "sprite");
        List<Object> warned = new ArrayList<>();
        Map<Object, String> next = CombinedTextureManager.withMissingFallback(
                resolved, Set.of("ok", "failed"), "missing", warned::add);

        assertEquals("sprite", next.get("ok"));
        assertEquals("missing", next.get("failed"));
        assertNull(next.get("unregistered"));
        assertEquals(List.of("failed"), warned);
    }

    @Test
    void withoutAnInitializedMissingSpriteOnlyResolvedEntriesRemain() {
        Map<Object, String> resolved = Map.of("ok", "sprite");
        List<Object> warned = new ArrayList<>();
        Map<Object, String> next = CombinedTextureManager.withMissingFallback(
                resolved, Set.of("ok", "failed"), null, warned::add);
        assertEquals(resolved, next);
        assertTrue(warned.isEmpty());
    }
}
