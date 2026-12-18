package cn.kycraft.lattice.rendering.models.mc.proxies;

import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.Property;
import org.jetbrains.annotations.Nullable;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Selects a compiled model group for a Minecraft block state without rebuilding its model.
 * Rules are evaluated in list order; a nonmatching value falls through to the next rule,
 * and no match selects the default group. Use {@link #validate} when registering a block.
 */
public final class ProxyModelSelection {

    /**
     * Maps the serialized values of one block-state property to compiled groups.
     *
     * @param property exact Minecraft property name
     * @param groups nonempty map keyed by the property's serialized value; copied on construction
     */
    public record Rule(String property, Map<String, CompiledModelGroup> groups) {
        /**
         * Copies a rule's value mapping without checking it against a block's possible states.
         *
         * @throws IllegalArgumentException if there are no value mappings
         * @throws NullPointerException if the property, map, or any map key or value is null
         */
        public Rule {
            Objects.requireNonNull(property, "property");
            groups = Map.copyOf(Objects.requireNonNull(groups, "groups"));
            if (groups.isEmpty()) {
                throw new IllegalArgumentException("model_by_state rule must not be empty");
            }
        }
    }

    private final CompiledModelGroup defaultGroup;
    private final Map<String, CompiledModelGroup> groups;
    private final List<Rule> rules;
    private final List<String> partIds;

    /**
     * Creates a selection with one ordered part layout shared by its registered groups.
     *
     * <p>The default is added to the group map if its ID is absent. The ordered part IDs
     * of each registered group must match the default. Rules are retained in supplied order;
     * their property names and values are validated separately against a block state.
     *
     * @param defaultGroup group selected when no rule matches
     * @param groups registered groups keyed by ID
     * @param rules selectors in priority order, first match wins
     * @throws IllegalArgumentException if registered groups disagree on ordered part IDs
     * @throws NullPointerException if a required argument or rule is null
     */
    public ProxyModelSelection(
            CompiledModelGroup defaultGroup,
            Map<String, CompiledModelGroup> groups,
            List<Rule> rules
    ) {
        this.defaultGroup = Objects.requireNonNull(defaultGroup, "defaultGroup");
        Map<String, CompiledModelGroup> copied =
                new LinkedHashMap<>(Objects.requireNonNull(groups, "groups"));
        copied.putIfAbsent(defaultGroup.id(), defaultGroup);
        this.groups = java.util.Collections.unmodifiableMap(copied);
        this.rules = List.copyOf(Objects.requireNonNull(rules, "rules"));
        partIds = defaultGroup.partIds();
        for (CompiledModelGroup group : this.groups.values()) {
            if (!partIds.equals(group.partIds())) {
                throw new IllegalArgumentException(
                        "all proxy model groups must declare the same ordered part ids: "
                                + defaultGroup.id() + " vs " + group.id());
            }
        }
    }

    /**
     * Returns the group used when no rule matches.
     *
     * @return fallback model group
     */
    public CompiledModelGroup defaultGroup() {
        return defaultGroup;
    }

    /**
     * Returns the registered groups, including a default entry if its ID was not supplied.
     *
     * @return unmodifiable map retaining the input map's iteration order
     */
    public Map<String, CompiledModelGroup> groups() {
        return groups;
    }

    /**
     * Returns the ordered part layout shared by the registered groups.
     *
     * @return IDs in the default group's part order
     */
    public List<String> partIds() {
        return partIds;
    }

    /**
     * Selects the first rule whose serialized property value has a mapped group.
     *
     * @param state block state whose property values drive selection
     * @return matching group, or the default if no mapping matches
     * @throws IllegalStateException if an evaluated rule refers to an absent property
     * @throws NullPointerException if the state is null
     */
    public CompiledModelGroup resolve(BlockState state) {
        Objects.requireNonNull(state, "state");
        for (Rule rule : rules) {
            Property<?> property = findProperty(state, rule.property());
            if (property == null) {
                throw new IllegalStateException(
                        "proxy model selection references missing block-state property '" + rule.property() + "'");
            }
            CompiledModelGroup selected = rule.groups().get(serializedName(state, property));
            if (selected != null) {
                return selected;
            }
        }
        return defaultGroup;
    }

    /**
     * Checks every rule against the block's property definitions and allowed values,
     * not merely the values on the supplied state.
     *
     * @param state representative state of the block that will use this selection
     * @throws IllegalArgumentException if a referenced property or serialized value does not exist
     * @throws NullPointerException if the state is null
     */
    public void validate(BlockState state) {
        Objects.requireNonNull(state, "state");
        for (Rule rule : rules) {
            Property<?> property = findProperty(state, rule.property());
            if (property == null) {
                throw new IllegalArgumentException("model_by_state references missing property '" + rule.property() + "'");
            }
            Map<String, Boolean> known = new LinkedHashMap<>();
            validateValues(property, known);
            for (String value : rule.groups().keySet()) {
                if (!known.containsKey(value)) {
                    throw new IllegalArgumentException(
                            "model_by_state." + rule.property()
                                    + " references unknown state value '" + value + "'");
                }
            }
        }
    }

    private static @Nullable Property<?> findProperty(BlockState state, String name) {
        for (Property<?> property : state.getProperties()) {
            if (property.getName().equals(name)) return property;
        }
        return null;
    }

    private static <T extends Comparable<T>> String serializedName(
            BlockState state,
            Property<T> property
    ) {
        return property.getName(state.getValue(property));
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    private static void validateValues(
            Property<?> property,
            Map<String, Boolean> known
    ) {
        Property raw = property;
        for (Object value : property.getPossibleValues()) {
            known.put(raw.getName((Comparable) value), true);
        }
    }
}
