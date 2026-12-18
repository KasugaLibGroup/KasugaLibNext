package cn.kycraft.lattice.registration.factory;

import com.google.gson.JsonObject;
import cn.kycraft.lattice.registration.Reg;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;

import javax.annotation.Nullable;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

/**
 * Static factory catalog used by data-driven content to turn JSON {@code type} keys into
 * registration nodes.
 *
 * <p>Factories are registered once during mod initialization and looked up by the JSON
 * {@code type} string. Separate namespaces exist for blocks, items, block entities and generic
 * registrations. The mappings are concurrent because resource reloads may inspect them from
 * worker threads.</p>
 */
public class FactoryRegistry {

    /** Creates a block registration from its id and optional JSON parameters. */
    @FunctionalInterface
    public interface BlockFactory {
        Reg<?, Block> create(String id, @Nullable JsonObject params);
    }

    /** Creates an item registration from its id and optional JSON parameters. */
    @FunctionalInterface
    public interface ItemFactory {
        Reg<?, Item> create(String id, @Nullable JsonObject params);
    }

    /** Creates a block-entity registration bound to one or more valid blocks. */
    @FunctionalInterface
    public interface BlockEntityFactory {
        Reg<?, ?> create(String id, Supplier<Block[]> validBlocks, @Nullable JsonObject params);
    }

    /** Creates an arbitrary registration node for custom data-driven content types. */
    @FunctionalInterface
    public interface GenericFactory {
        Reg<?, ?> create(String id, JsonObject params);
    }

    private static final Map<String, BlockFactory> BLOCK_REGISTRY = new ConcurrentHashMap<>();
    private static final Set<String> BLOCK_ITEM_FACTORIES = ConcurrentHashMap.newKeySet();
    private static final Map<String, ItemFactory> ITEM_REGISTRY = new ConcurrentHashMap<>();
    private static final Map<String, BlockEntityFactory> BLOCK_ENTITY_REGISTRY = new ConcurrentHashMap<>();
    private static final Map<String, GenericFactory> GENERIC_REGISTRY = new ConcurrentHashMap<>();

    // --- Block ---

    /** Registers a block factory that does not create a same-id block item. */
    public static void register(String type, BlockFactory factory) {
        register(type, factory, false);
    }

    /**
     * Registers a block factory and records whether it creates a same-id block item.
     *
     * @param type the JSON {@code type} key
     * @param factory the block factory
     * @param createsBlockItem whether data-driven registration should also place the block in a tab
     */
    public static void register(
            String type,
            BlockFactory factory,
            boolean createsBlockItem
    ) {
        BLOCK_REGISTRY.put(type, factory);
        if (createsBlockItem) {
            BLOCK_ITEM_FACTORIES.add(type);
        } else {
            BLOCK_ITEM_FACTORIES.remove(type);
        }
    }

    /** Returns the block factory registered for {@code type}, or {@code null}. */
    public static BlockFactory get(String type) {
        return BLOCK_REGISTRY.get(type);
    }

    /** Returns whether a block factory is registered for {@code type}. */
    public static boolean contains(String type) {
        return BLOCK_REGISTRY.containsKey(type);
    }

    /** Returns whether the block factory for {@code type} creates a matching block item. */
    public static boolean createsBlockItem(String type) {
        return BLOCK_ITEM_FACTORIES.contains(type);
    }

    // --- Item ---

    /** Registers an item factory under its JSON {@code type} key. */
    public static void registerItem(String type, ItemFactory factory) {
        ITEM_REGISTRY.put(type, factory);
    }

    /** Returns the item factory registered for {@code type}, or {@code null}. */
    public static ItemFactory getItemFactory(String type) {
        return ITEM_REGISTRY.get(type);
    }

    /** Returns whether an item factory is registered for {@code type}. */
    public static boolean containsItem(String type) {
        return ITEM_REGISTRY.containsKey(type);
    }

    // --- Block Entity ---

    private static final org.slf4j.Logger LOGGER = org.slf4j.LoggerFactory.getLogger("FactoryRegistry");

    /** Registers a block-entity factory under its JSON {@code type} key. */
    public static void registerBlockEntity(String type, BlockEntityFactory factory) {
        LOGGER.info("[registerBlockEntity] type='{}', factory={}", type, factory);
        BLOCK_ENTITY_REGISTRY.put(type, factory);
    }

    /** Returns the block-entity factory registered for {@code type}, or {@code null}. */
    public static BlockEntityFactory getBlockEntityFactory(String type) {
        return BLOCK_ENTITY_REGISTRY.get(type);
    }

    /** Returns whether a block-entity factory is registered for {@code type}. */
    public static boolean containsBlockEntity(String type) {
        return BLOCK_ENTITY_REGISTRY.containsKey(type);
    }

    /** Returns the live set of registered block-entity type keys. */
    public static Set<String> getBlockEntityTypes() {
        return BLOCK_ENTITY_REGISTRY.keySet();
    }

    // --- Generic ---

    /** Registers a generic factory under its JSON {@code type} key. */
    public static void registerGeneric(String type, GenericFactory factory) { GENERIC_REGISTRY.put(type, factory); }

    /** Returns the generic factory registered for {@code type}, or {@code null}. */
    public static GenericFactory getGeneric(String type) { return GENERIC_REGISTRY.get(type); }

    /** Returns whether a generic factory is registered for {@code type}. */
    public static boolean containsGeneric(String type) { return GENERIC_REGISTRY.containsKey(type); }

    private FactoryRegistry() {}
}
