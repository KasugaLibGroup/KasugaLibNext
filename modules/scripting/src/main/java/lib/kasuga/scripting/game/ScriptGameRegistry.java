package lib.kasuga.scripting.game;

import com.google.gson.JsonObject;
import lib.kasuga.core.vfs.VfsPath;
import lib.kasuga.content.device.DeviceRegistries;
import lib.kasuga.scripting.ScriptException;
import lib.kasuga.scripting.security.Api;
import lib.kasuga.scripting.value.ScriptValue;
import net.minecraft.core.registries.Registries;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;

import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

/** Collects static declarations in entry.register before NeoForge populates the registries. */
public final class ScriptGameRegistry {
    final Map<ResourceLocation, ScriptMenuDefinition> menus = new LinkedHashMap<>();
    private final String namespace;
    private final Set<ScriptContentKind.Key> keys;
    private final Set<String> commandRoots;
    private final Thread owner = Thread.currentThread();
    private boolean open = true;
    final Map<ResourceLocation, ScriptContentDefinitions.Block> blocks = new LinkedHashMap<>();
    final Map<ResourceLocation, ScriptContentDefinitions.Entity> entities = new LinkedHashMap<>();
    final Map<ResourceLocation, ScriptContentDefinitions.ItemType> items = new LinkedHashMap<>();
    final Map<ResourceLocation, ScriptContentDefinitions.Effect> effects = new LinkedHashMap<>();
    final Map<ResourceLocation, Float> sounds = new LinkedHashMap<>();
    final Map<String, String> dataFiles = new LinkedHashMap<>();
    record TrainDevice(String initialData, int interval) {}
    final Map<ResourceLocation, TrainDevice> trainDevices = new LinkedHashMap<>();
    final Map<ResourceLocation, String> devices = new LinkedHashMap<>();
    final Map<ResourceLocation, ScriptDeviceAttributeDefinition> deviceAttributes = new LinkedHashMap<>();
    final Map<ResourceLocation, ScriptDocumentText> documentComponents = new LinkedHashMap<>();
    final Set<ResourceLocation> components = new LinkedHashSet<>();
    final Map<ResourceLocation, ScriptCommandDefinition> commands = new LinkedHashMap<>();
    final Map<ResourceLocation, ScriptFluidDefinition> fluids = new LinkedHashMap<>();
    final Map<ResourceLocation, ScriptCreativeTabDefinition> creativeTabs = new LinkedHashMap<>();

    ScriptGameRegistry(String namespace, Set<ScriptContentKind.Key> keys, Set<String> commandRoots) {
        if (!ResourceLocation.isValidNamespace(namespace) || namespace.isEmpty() || namespace.equals("minecraft")) {
            throw new IllegalArgumentException("Content package name must be a non-Minecraft namespace: " + namespace);
        }
        VfsPath.validateSegment(namespace);
        this.namespace = namespace;
        this.keys = keys;
        this.commandRoots = commandRoots;
    }

    @Api
    public String block(String path, ScriptValue options) throws ScriptException {
        ScriptContentDefinitions.Block definition = ScriptContentDefinitions.Block.parse(GameData.object(options));
        ResourceLocation id = check(ScriptContentKind.BLOCK, path);
        if (BuiltInRegistries.BLOCK_ENTITY_TYPE.containsKey(id)) {
            throw new IllegalArgumentException("Block entity type already exists: " + id);
        }
        if (definition.item()) check(ScriptContentKind.ITEM, id.toString());
        blocks.put(id, definition);
        keys.add(new ScriptContentKind.Key(ScriptContentKind.BLOCK, id));
        if (definition.item()) keys.add(new ScriptContentKind.Key(ScriptContentKind.ITEM, id));
        return id.toString();
    }

    @Api
    public String entity(String path, ScriptValue options) throws ScriptException {
        ScriptContentDefinitions.Entity definition = ScriptContentDefinitions.Entity.parse(GameData.object(options));
        ResourceLocation id = check(ScriptContentKind.ENTITY, path);
        entities.put(id, definition);
        keys.add(new ScriptContentKind.Key(ScriptContentKind.ENTITY, id));
        return id.toString();
    }

    @Api
    public String item(String path, ScriptValue options) throws ScriptException {
        ScriptContentDefinitions.ItemType definition = ScriptContentDefinitions.ItemType.parse(GameData.object(options));
        ResourceLocation id = check(ScriptContentKind.ITEM, path);
        items.put(id, definition);
        keys.add(new ScriptContentKind.Key(ScriptContentKind.ITEM, id));
        return id.toString();
    }

    @Api public String component(String path) {
        ResourceLocation id = check(ScriptContentKind.ITEM_COMPONENT, path);
        components.add(id);
        keys.add(new ScriptContentKind.Key(ScriptContentKind.ITEM_COMPONENT, id));
        return id.toString();
    }

    @Api public String fluid(String path, ScriptValue options) throws ScriptException {
        ScriptFluidDefinition definition = ScriptFluidDefinition.parse(namespace, GameData.object(options));
        ResourceLocation id = check(ScriptContentKind.FLUID, path);
        ResourceLocation flowing = check(ScriptContentKind.FLUID, id + "_flowing");
        check(ScriptContentKind.FLUID_TYPE, id.toString());
        check(ScriptContentKind.BLOCK, id.toString());
        ResourceLocation bucket = definition.bucket() ? check(ScriptContentKind.ITEM, id + "_bucket") : null;
        fluids.put(id, definition);
        keys.add(new ScriptContentKind.Key(ScriptContentKind.FLUID, id));
        keys.add(new ScriptContentKind.Key(ScriptContentKind.FLUID, flowing));
        keys.add(new ScriptContentKind.Key(ScriptContentKind.FLUID_TYPE, id));
        keys.add(new ScriptContentKind.Key(ScriptContentKind.BLOCK, id));
        if (bucket != null) keys.add(new ScriptContentKind.Key(ScriptContentKind.ITEM, bucket));
        return id.toString();
    }

    @Api public String creativeTab(String path, ScriptValue options) throws ScriptException {
        ScriptCreativeTabDefinition definition = ScriptCreativeTabDefinition.parse(GameData.object(options));
        ResourceLocation id = check(ScriptContentKind.CREATIVE_TAB, path);
        creativeTabs.put(id, definition);
        keys.add(new ScriptContentKind.Key(ScriptContentKind.CREATIVE_TAB, id));
        return id.toString();
    }

    @Api
    public String effect(String path, ScriptValue options) throws ScriptException {
        ScriptContentDefinitions.Effect definition = ScriptContentDefinitions.Effect.parse(GameData.object(options));
        ResourceLocation id = check(ScriptContentKind.EFFECT, path);
        effects.put(id, definition);
        keys.add(new ScriptContentKind.Key(ScriptContentKind.EFFECT, id));
        return id.toString();
    }

    void seal() { open = false; }

    @Api
    public String sound(String path, ScriptValue options) throws ScriptException {
        ScriptContentDefinitions.Options fields = new ScriptContentDefinitions.Options(GameData.object(options));
        float range = fields.number("range", 0, Float.MIN_NORMAL, Float.MAX_VALUE);
        fields.finish();
        ResourceLocation id = check(ScriptContentKind.SOUND, path);
        sounds.put(id, range);
        keys.add(new ScriptContentKind.Key(ScriptContentKind.SOUND, id));
        return id.toString();
    }

    @Api public String documentComponent(String path, ScriptValue options) throws ScriptException {
        ScriptDocumentText definition = ScriptDocumentText.parse(GameData.object(options));
        ResourceLocation id = check(ScriptContentKind.DOCUMENT_COMPONENT, path);
        documentComponents.put(id, definition);
        keys.add(new ScriptContentKind.Key(ScriptContentKind.DOCUMENT_COMPONENT, id));
        return id.toString();
    }

    @Api public String menu(String path, ScriptValue options) throws ScriptException {
        requireOwner();
        if (menus.size() >= 128) throw new IllegalStateException("Too many script menu types");
        ResourceLocation id = ScriptContentKind.BLOCK.id(namespace, path);
        ScriptMenuDefinition definition = ScriptMenuDefinition.parse(GameData.object(options));
        if (menus.putIfAbsent(id, definition) != null) throw new IllegalArgumentException("Duplicate script menu: " + id);
        return id.toString();
    }

    @Api public String recipe(String path, ScriptValue definition) throws ScriptException {
        return dataFile(Registries.elementsDirPath(Registries.RECIPE), path, definition);
    }

    @Api public String lootTable(String path, ScriptValue definition) throws ScriptException {
        return dataFile(Registries.elementsDirPath(Registries.LOOT_TABLE), path, definition);
    }

    @Api public String tag(String registry, String path, ScriptValue definition) throws ScriptException {
        return dataFile(Registries.tagsDirPath(net.minecraft.resources.ResourceKey.createRegistryKey(GameData.id(registry))),
                path, definition);
    }

    @Api public String worldgen(String registry, String path, ScriptValue definition) throws ScriptException {
        ResourceLocation key = GameData.id(registry);
        if (!key.getNamespace().equals("minecraft") || !key.getPath().startsWith("worldgen/")) {
            throw new IllegalArgumentException("Expected a vanilla worldgen registry ID");
        }
        return dataFile(Registries.elementsDirPath(net.minecraft.resources.ResourceKey.createRegistryKey(key)), path, definition);
    }

    @Api public String blockFeature(String path, ScriptValue configuration) throws ScriptException {
        JsonObject wrapper = new JsonObject();
        wrapper.addProperty("type", ScriptBlockFeature.ID.toString());
        wrapper.add("config", GameData.object(configuration));
        return dataFile(Registries.elementsDirPath(Registries.CONFIGURED_FEATURE), path, wrapper);
    }

    @Api public String biomeModifier(String path, ScriptValue definition) throws ScriptException {
        return dataFile("neoforge/biome_modifier", path, definition);
    }

    @Api public String dimension(String path, ScriptValue definition) throws ScriptException {
        return dataFile(Registries.elementsDirPath(Registries.LEVEL_STEM), path, definition);
    }

    @Api public String dimensionType(String path, ScriptValue definition) throws ScriptException {
        return dataFile(Registries.elementsDirPath(Registries.DIMENSION_TYPE), path, definition);
    }

    @Api public String command(String path, ScriptValue options) throws ScriptException {
        requireOwner();
        ResourceLocation id = ScriptContentKind.BLOCK.id(namespace, path);
        if (commands.containsKey(id)) throw new IllegalArgumentException("Duplicate script command ID: " + id);
        ScriptCommandDefinition definition = ScriptCommandDefinition.parse(id, GameData.object(options));
        if (commandRoots.contains(definition.root()) || definition.aliases().stream().anyMatch(commandRoots::contains)) {
            throw new IllegalArgumentException("A script command root or alias has already been declared: " + id);
        }
        commandRoots.add(definition.root());
        commandRoots.addAll(definition.aliases());
        commands.put(id, definition);
        return id.toString();
    }

    @Api public String device(String path, ScriptValue initialData) throws ScriptException {
        String data = GameData.encode(initialData, ScriptWorldData.MAX_VALUE_LENGTH);
        ResourceLocation id = check(ScriptContentKind.DEVICE, path);
        devices.put(id, data);
        keys.add(new ScriptContentKind.Key(ScriptContentKind.DEVICE, id));
        return id.toString();
    }

    @Api public String trainDevice(String path, ScriptValue initialData, int interval) throws ScriptException {
        requireOwner();
        if (interval < 0 || interval > 72_000) throw new IllegalArgumentException("Train device interval must be 0–72000 ticks");
        if (trainDevices.size() >= 128) throw new IllegalStateException("Too many train device types");
        ResourceLocation id = ScriptContentKind.BLOCK.id(namespace, path);
        TrainDevice definition = new TrainDevice(GameData.encode(initialData, ScriptWorldData.MAX_VALUE_LENGTH), interval);
        if (trainDevices.putIfAbsent(id, definition) != null) throw new IllegalArgumentException("Duplicate train device: " + id);
        return id.toString();
    }

    @Api public String deviceAttribute(String path, ScriptValue options) throws ScriptException {
        ScriptContentDefinitions.Options fields = new ScriptContentDefinitions.Options(GameData.object(options));
        boolean unique = fields.flag("unique", false);
        boolean indexable = fields.flag("indexable", false);
        boolean persistent = fields.flag("persistent", true);
        fields.finish();
        ResourceLocation id = check(ScriptContentKind.DEVICE_ATTRIBUTE, path);
        deviceAttributes.put(id, new ScriptDeviceAttributeDefinition(unique, indexable, persistent));
        keys.add(new ScriptContentKind.Key(ScriptContentKind.DEVICE_ATTRIBUTE, id));
        return id.toString();
    }

    private String dataFile(String directory, String path, ScriptValue definition) throws ScriptException {
        requireOwner();
        return dataFile(directory, path, GameData.object(definition));
    }

    private String dataFile(String directory, String path, JsonObject definition) {
        requireOwner();
        if (dataFiles.size() >= 256) throw new IllegalStateException("Too many generated data files in this script package");
        ResourceLocation id = ScriptContentKind.BLOCK.id(namespace, path);
        String file = "data/" + namespace + "/" + directory + "/" + id.getPath() + ".json";
        String json = definition.toString();
        if (dataFiles.putIfAbsent(file, json) != null) throw new IllegalArgumentException("Duplicate generated data file: " + file);
        return id.toString();
    }

    private ResourceLocation check(ScriptContentKind kind, String path) {
        requireOwner();
        ResourceLocation id = kind.id(namespace, path);
        if (keys.contains(new ScriptContentKind.Key(kind, id)) || kind.registry.containsKey(id)) {
            throw new IllegalArgumentException("Duplicate " + kind.registry.key().location() + " ID: " + id);
        }
        return id;
    }

    private void requireOwner() {
        if (!open || owner != Thread.currentThread()) {
            throw new IllegalStateException("GameRegistry requires the active registration entry");
        }
    }
}
