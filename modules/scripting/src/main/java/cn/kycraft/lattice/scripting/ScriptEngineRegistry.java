package cn.kycraft.lattice.scripting;

import jakarta.inject.Singleton;
import net.minecraft.resources.ResourceLocation;

import java.util.*;
import java.util.function.Supplier;

/** Registry that selects script engines by id or supported language name. */
@Singleton()
public class ScriptEngineRegistry {

    protected record EngineNameWithPriority(ResourceLocation name, int priority) implements Comparable<EngineNameWithPriority> {
        @Override
        public int compareTo(EngineNameWithPriority o) {
            return Integer.compare(o.priority, this.priority);
        }
    }

    /**
     * Engine and identifier selected by a registry lookup.
     *
     * @param engineType selected engine configuration
     * @param engineName registered identifier of the selected engine
     */
    public record EngineResolveResult(
            ScriptEngineType<?> engineType,
            ResourceLocation engineName
    ) { }

    protected Map<ResourceLocation, ScriptEngineType<?>> scriptEngines = new HashMap<>();

    protected Map<String, PriorityQueue<EngineNameWithPriority>> engineLanguages = new HashMap<>();

    /**
     * Resolves an engine by registered id or language name.
     *
     * @param requiredEngine engine id or language name from package metadata
     * @param allowLoadingIssueWhenNoEnginePresent whether to return a matching engine that has loading issues
     * @return matching engine, or {@code null} when no eligible engine is registered
     */
    public ScriptEngineType<?> resolve(String requiredEngine, boolean allowLoadingIssueWhenNoEnginePresent) {
        ResourceLocation location = ResourceLocation.tryParse(requiredEngine);
        if(location != null && scriptEngines.containsKey(location)) {
            if(!allowLoadingIssueWhenNoEnginePresent) {
                ScriptEngineType<?> engineType = scriptEngines.get(location);
                if(!engineType.loadingIssues.isEmpty()) {
                    return null;
                }
            }
            return scriptEngines.get(location);
        }
        PriorityQueue<EngineNameWithPriority> queue = engineLanguages.get(requiredEngine);
        ScriptEngineType<?> firstWithIssue = null;
        if(queue != null && !queue.isEmpty()) {
            for (EngineNameWithPriority engineNameWithPriority : queue) {
                ScriptEngineType<?> engineType = scriptEngines.get(engineNameWithPriority.name);
                if(firstWithIssue == null) {
                    firstWithIssue = engineType;
                }
                if(!engineType.loadingIssues.isEmpty()) {
                    continue;
                }
                return engineType;
            }
        }
        if(allowLoadingIssueWhenNoEnginePresent && firstWithIssue != null) {
            return firstWithIssue;
        }
        return null;
    }

    /**
     * Registers an engine under its id and the language names it supports.
     *
     * @param location registered engine id
     * @param types language names accepted by this engine
     * @param engineType engine configuration to return from lookups
     * @param priority precedence when multiple engines support the same language
     */
    public void register(ResourceLocation location, List<String> types, ScriptEngineType<?> engineType, int priority) {
        scriptEngines.put(location, engineType);
        for(String type : types) {
            engineLanguages.computeIfAbsent(type, (i) -> new PriorityQueue<>()).add(new EngineNameWithPriority(
                    location,
                    priority
            ));
        }
    }
}
