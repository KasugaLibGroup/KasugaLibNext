package cn.kycraft.lattice.rendering.models.mc.source.model;

import com.google.gson.JsonObject;
import com.google.gson.reflect.TypeToken;
import cn.kycraft.lattice.utils.json.GsonBindings;
import net.minecraft.resources.ResourceLocation;

import java.util.*;

/**
 * Selects proxied model resources by exact namespace and path patterns.
 * A matching exclusion (prefixed with {@code !}) wins over any inclusion, regardless of order.
 */
public class ModelProxyConfig {
    
    private final Map<String, List<String>> namespaces;
    
    /**
     * Creates an empty, mutable configuration.
     */
    public ModelProxyConfig() {
        this.namespaces = new HashMap<>();
    }
    
    /**
     * Wraps the supplied mapping without copying it or its lists.
     * @param namespaces namespace-to-pattern mapping; must support writes to use {@link #addNamespace}
     */
    public ModelProxyConfig(Map<String, List<String>> namespaces) {
        this.namespaces = namespaces;
    }
    
    /**
     * Reads array-valued namespace entries; ignores entries with other JSON value types.
     * @param json object containing namespace pattern arrays and optional metadata
     * @return configuration decoded from the arrays
     */
    public static ModelProxyConfig fromJson(JsonObject json) {
        // Namespace metadata is allowed alongside pattern arrays.
        JsonObject patterns = new JsonObject();
        json.entrySet().stream().filter(entry -> entry.getValue().isJsonArray())
                .forEach(entry -> patterns.add(entry.getKey(), entry.getValue()));
        return new ModelProxyConfig(GsonBindings.GSON.fromJson(patterns,
                new TypeToken<Map<String, List<String>>>() {}.getType()));
    }

    /**
     * Tests the whole resource path against the configured patterns for its namespace.
     * {@code *} does not cross a slash, {@code **} can cross slashes, and {@code ?} matches one character.
     * A leading slash on a pattern is ignored. Patterns are translated into regular expressions.
     * @param resource resource key to test
     * @return true if an inclusion matches and no exclusion matches
     */
    public boolean matches(ResourceLocation resource) {
        String namespace = resource.getNamespace();
        String path = resource.getPath();
        
        List<String> patterns = namespaces.get(namespace);
        if (patterns == null) {
            return false;
        }
        
        boolean included = false;
        for (String pattern : patterns) {
            if (pattern.startsWith("!")) {
                // '!' stand for exclude this element.
                if (matchesPattern(path, pattern.substring(1))) {
                    return false;
                }
            } else {
                if (matchesPattern(path, pattern)) {
                    included = true;
                }
            }
        }
        
        return included;
    }
    
    private boolean matchesPattern(String path, String pattern) {
        if (pattern.startsWith("/")) {
            pattern = pattern.substring(1);
        }
        if (path.startsWith("/")) {
            path = path.substring(1);
        }
        
        String regex = pattern
            .replace(".", "\\.")
            .replace("**", "§§")
            .replace("*", "[^/]*")
            .replace("§§", ".*")
            .replace("?", ".");
        
        return path.matches(regex);
    }
    
    /**
     * Returns the backing map's live key view, not a snapshot.
     * @return configured namespace names
     */
    public Set<String> getNamespaces() {
        return namespaces.keySet();
    }
    
    /**
     * Returns the stored list by reference, or an unattached empty list for an absent namespace.
     * @param namespace exact resource namespace
     * @return pattern list; edits to an unattached list do not change the configuration
     */
    public List<String> getPatterns(String namespace) {
        return namespaces.getOrDefault(namespace, new ArrayList<>());
    }
    
    /**
     * Sets the pattern list for a namespace, replacing any previous entry.
     * @param namespace exact resource namespace
     * @param patterns pattern list retained by reference
     */
    public void addNamespace(String namespace, List<String> patterns) {
        this.namespaces.put(namespace, patterns);
    }

}
