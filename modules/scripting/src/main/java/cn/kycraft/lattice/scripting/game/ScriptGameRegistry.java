package cn.kycraft.lattice.scripting.game;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import cn.kycraft.lattice.core.vfs.VfsPath;
import cn.kycraft.lattice.content.device.DeviceRegistries;
import cn.kycraft.lattice.rendering.models.uml.dynamic.fsm.Id;
import cn.kycraft.lattice.rendering.models.uml.dynamic.fsm.state.ParameterSpec;
import cn.kycraft.lattice.scripting.ScriptException;
import cn.kycraft.lattice.scripting.module.ResolvedPackage;
import cn.kycraft.lattice.scripting.security.Api;
import cn.kycraft.lattice.scripting.value.ScriptValue;
import net.minecraft.core.registries.Registries;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.fml.config.ModConfig;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Collects static declarations in {@code entry.register} before NeoForge populates registries.
 *
 * <p>Relative IDs are namespaced with the owning script package. Declarations are sealed after
 * registration, then published as game registries or generated data resources.
 */
public final class ScriptGameRegistry {
    final Map<ResourceLocation, ScriptMenuDefinition> menus = new LinkedHashMap<>();
    final Map<ModConfig.Type, ScriptNativeConfig> configurations = new EnumMap<>(ModConfig.Type.class);
    private final ResolvedPackage source;
    private final String namespace;
    private final Set<ScriptContentKind.Key> keys;
    private final Set<String> commandRoots;
    private final Thread owner = Thread.currentThread();
    private boolean open = true;
    final Map<ResourceLocation, ScriptContentDefinitions.Block> blocks = new LinkedHashMap<>();
    final Map<ResourceLocation, ScriptContentDefinitions.Entity> entities = new LinkedHashMap<>();
    final Map<ResourceLocation, ScriptContentProjectile.Definition> projectiles = new LinkedHashMap<>();
    final Map<ResourceLocation, ScriptContentProp.Definition> props = new LinkedHashMap<>();
    private final Map<ResourceLocation, ScriptEntityVisual> entityRenderers = new LinkedHashMap<>();
    final Map<ResourceLocation, ScriptContentDefinitions.ItemType> items = new LinkedHashMap<>();
    final Map<ResourceLocation, ScriptContentDefinitions.Effect> effects = new LinkedHashMap<>();
    final Map<ResourceLocation, Float> sounds = new LinkedHashMap<>();
    final Map<String, String> dataFiles = new LinkedHashMap<>();
    final Map<ResourceLocation, ScriptResourcePack> resourcePacks = new LinkedHashMap<>();
    final Set<ResourceLocation> modelResources = new LinkedHashSet<>();
    private int resourcePackBytes;
    record TrainDevice(String initialData, int interval) {}
    final Map<ResourceLocation, TrainDevice> trainDevices = new LinkedHashMap<>();
    final Map<ResourceLocation, String> devices = new LinkedHashMap<>();
    final Map<ResourceLocation, ScriptDeviceAttributeDefinition> deviceAttributes = new LinkedHashMap<>();
    final Map<Id, ParameterSpec<?>> animationParameters = new LinkedHashMap<>();
    final Map<ResourceLocation, ScriptDocumentText> documentComponents = new LinkedHashMap<>();
    final Set<ResourceLocation> components = new LinkedHashSet<>();
    final Map<ResourceLocation, ScriptCommandDefinition> commands = new LinkedHashMap<>();
    private final Map<ResourceLocation, ScriptCommandArgument> commandArguments = new LinkedHashMap<>();
    final Map<ResourceLocation, ScriptFluidDefinition> fluids = new LinkedHashMap<>();
    final Map<ResourceLocation, ScriptCreativeTabDefinition> creativeTabs = new LinkedHashMap<>();
    record NativeRegistry(boolean sync, Map<ResourceLocation, ScriptRegistryEntry.Value> entries) {}
    final Map<ResourceLocation, NativeRegistry> nativeRegistries = new LinkedHashMap<>();

    ScriptGameRegistry(ResolvedPackage source, Set<ScriptContentKind.Key> keys, Set<String> commandRoots) {
        String namespace = Objects.requireNonNull(source.info().name(), "Content package requires a name");
        if (!ResourceLocation.isValidNamespace(namespace) || namespace.isEmpty() || namespace.equals("minecraft")) {
            throw new IllegalArgumentException("Content package name must be a non-Minecraft namespace: " + namespace);
        }
        VfsPath.validateSegment(namespace);
        this.source = source;
        this.namespace = namespace;
        this.keys = keys;
        this.commandRoots = commandRoots;
    }

    /** Declares a native NeoForge configuration scope and its defaults. */
    @Api public void config(String scope, ScriptValue definition) throws ScriptException {
        requireOwner();
        ModConfig.Type type = ScriptNativeConfig.type(scope);
        if (configurations.containsKey(type)) throw new IllegalArgumentException("Duplicate NeoForge config scope: " + scope);
        configurations.put(type, ScriptNativeConfig.parse(GameData.object(definition)));
    }

    String namespace() { return namespace; }

    /** Registers a block and, when requested by its options, its matching item. */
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

    /** Registers a living or otherwise configured Minecraft entity type. */
    @Api
    public String entity(String path, ScriptValue options) throws ScriptException {
        ScriptContentDefinitions.Entity definition = ScriptContentDefinitions.Entity.parse(GameData.object(options), this::renderer);
        ResourceLocation id = check(ScriptContentKind.ENTITY, path);
        entities.put(id, definition);
        keys.add(new ScriptContentKind.Key(ScriptContentKind.ENTITY, id));
        return id.toString();
    }

    /** Registers a projectile entity from its script options. */
    @Api public String projectile(String path, ScriptValue options) throws ScriptException {
        ResourceLocation id = check(ScriptContentKind.ENTITY, path);
        ScriptContentProjectile.Definition definition = ScriptContentProjectile.Definition.parse(GameData.object(options), this::renderer);
        projectiles.put(id, definition);
        keys.add(new ScriptContentKind.Key(ScriptContentKind.ENTITY, id));
        return id.toString();
    }

    /** Registers a simple prop entity. */
    @Api public String prop(String path, ScriptValue options) throws ScriptException {
        ResourceLocation id = check(ScriptContentKind.ENTITY, path);
        ScriptContentProp.Definition definition = ScriptContentProp.Definition.parse(GameData.object(options), this::renderer);
        props.put(id, definition);
        keys.add(new ScriptContentKind.Key(ScriptContentKind.ENTITY, id));
        return id.toString();
    }

    /** Declares a client entity renderer referenced by entity, projectile, or prop definitions. */
    @Api public String entityRenderer(String path, ScriptValue definition) throws ScriptException {
        requireOwner();
        if (entityRenderers.size() >= 128) throw new IllegalStateException("Too many script entity renderers");
        ResourceLocation id = ScriptContentKind.BLOCK.id(namespace, path);
        ScriptContentDefinitions.Options options = new ScriptContentDefinitions.Options(GameData.object(definition));
        ScriptEntityVisual visual = ScriptEntityVisual.parse(options);
        options.finish();
        if (entityRenderers.putIfAbsent(id, visual) != null) throw new IllegalArgumentException("Duplicate entity renderer: " + id);
        return id.toString();
    }

    private ScriptEntityVisual renderer(String name) {
        ResourceLocation id = ScriptContentKind.BLOCK.id(namespace, name);
        ScriptEntityVisual visual = entityRenderers.get(id);
        if (visual == null) throw new IllegalArgumentException("Unknown script entity renderer: " + id);
        return visual;
    }

    /** Registers an item from its script options. */
    @Api
    public String item(String path, ScriptValue options) throws ScriptException {
        ScriptContentDefinitions.ItemType definition = ScriptContentDefinitions.ItemType.parse(GameData.object(options));
        ResourceLocation id = check(ScriptContentKind.ITEM, path);
        items.put(id, definition);
        keys.add(new ScriptContentKind.Key(ScriptContentKind.ITEM, id));
        return id.toString();
    }

    /** Declares an item data component with the package namespace. */
    @Api public String component(String path) {
        ResourceLocation id = check(ScriptContentKind.ITEM_COMPONENT, path);
        components.add(id);
        keys.add(new ScriptContentKind.Key(ScriptContentKind.ITEM_COMPONENT, id));
        return id.toString();
    }

    /** Registers a fluid family and the associated fluid type, block, and optional bucket. */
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

    /** Registers a creative tab and its display configuration. */
    @Api public String creativeTab(String path, ScriptValue options) throws ScriptException {
        ScriptCreativeTabDefinition definition = ScriptCreativeTabDefinition.parse(GameData.object(options));
        ResourceLocation id = check(ScriptContentKind.CREATIVE_TAB, path);
        creativeTabs.put(id, definition);
        keys.add(new ScriptContentKind.Key(ScriptContentKind.CREATIVE_TAB, id));
        return id.toString();
    }

    /** Registers a custom status effect. */
    @Api
    public String effect(String path, ScriptValue options) throws ScriptException {
        ScriptContentDefinitions.Effect definition = ScriptContentDefinitions.Effect.parse(GameData.object(options));
        ResourceLocation id = check(ScriptContentKind.EFFECT, path);
        effects.put(id, definition);
        keys.add(new ScriptContentKind.Key(ScriptContentKind.EFFECT, id));
        return id.toString();
    }

    void seal() { open = false; }

    /** Registers a sound event and its playback range. */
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

    /** Registers a document component used by Lattice document content. */
    @Api public String documentComponent(String path, ScriptValue options) throws ScriptException {
        ScriptDocumentText definition = ScriptDocumentText.parse(GameData.object(options));
        ResourceLocation id = check(ScriptContentKind.DOCUMENT_COMPONENT, path);
        documentComponents.put(id, definition);
        keys.add(new ScriptContentKind.Key(ScriptContentKind.DOCUMENT_COMPONENT, id));
        return id.toString();
    }

    /** Registers a script menu definition for player interfaces. */
    @Api public String menu(String path, ScriptValue options) throws ScriptException {
        requireOwner();
        if (menus.size() >= 128) throw new IllegalStateException("Too many script menu types");
        ResourceLocation id = ScriptContentKind.BLOCK.id(namespace, path);
        ScriptMenuDefinition definition = ScriptMenuDefinition.parse(GameData.object(options));
        if (menus.putIfAbsent(id, definition) != null) throw new IllegalArgumentException("Duplicate script menu: " + id);
        return id.toString();
    }

    /** Writes a recipe JSON resource under the package namespace. */
    @Api public String recipe(String path, ScriptValue definition) throws ScriptException {
        return dataFile(Registries.elementsDirPath(Registries.RECIPE), path, definition);
    }

    /** Reads a package resource as UTF-8 text. */
    @Api public String readText(String path) {
        requireOwner();
        return new String(ScriptResources.read(source, path), StandardCharsets.UTF_8);
    }

    /** Reads a package resource and returns its bytes as Base64 text. */
    @Api public String readBase64(String path) {
        requireOwner();
        return Base64.getEncoder().encodeToString(ScriptResources.read(source, path));
    }

    /** Adds a bounded virtual resource pack assembled from package files. */
    @Api public String resourcePack(String path, String type, ScriptValue files) throws ScriptException {
        requireOwner();
        if (resourcePacks.size() >= 16) throw new IllegalStateException("Too many virtual resource packs");
        ResourceLocation id = ScriptContentKind.BLOCK.id(namespace, path);
        if (resourcePacks.containsKey(id)) throw new IllegalArgumentException("Duplicate virtual resource pack: " + id);
        ScriptResourcePack pack = ScriptResourcePack.parse(type, namespace, files,
                ScriptResourcePack.PACKAGE_BYTES - resourcePackBytes);
        resourcePacks.put(id, pack);
        resourcePackBytes += pack.bytes();
        return id.toString();
    }

    /** Allows a portable model asset under {@code models/} to be resolved by the runtime. */
    @Api public String modelResource(String path) {
        requireOwner();
        ResourceLocation id = GameData.id(path.contains(":") ? path : namespace + ":" + path);
        if (!id.getPath().startsWith("models/") || !VfsPath.of(id.getPath()).requirePortable().asString().equals(id.getPath())) {
            throw new IllegalArgumentException("Expected a portable model path under models/");
        }
        if (modelResources.size() >= 256 && !modelResources.contains(id)) throw new IllegalStateException("Too many model resources");
        modelResources.add(id);
        return id.toString();
    }

    /** Writes a crafting recipe using the built-in script crafting recipe type. */
    @Api public String crafting(String path, ScriptValue definition) throws ScriptException {
        JsonObject recipe = GameData.object(definition);
        if (recipe.has("type")) throw new IllegalArgumentException("Script crafting definitions supply their own recipe type");
        recipe.addProperty("type", ScriptCraftingRecipe.ID.toString());
        return dataFile(Registries.elementsDirPath(Registries.RECIPE), path, recipe);
    }

    /** Writes a loot-table JSON resource. */
    @Api public String lootTable(String path, ScriptValue definition) throws ScriptException {
        return dataFile(Registries.elementsDirPath(Registries.LOOT_TABLE), path, definition);
    }

    /** Writes a tag for the selected registry. */
    @Api public String tag(String registry, String path, ScriptValue definition) throws ScriptException {
        return dataFile(Registries.tagsDirPath(net.minecraft.resources.ResourceKey.createRegistryKey(GameData.id(registry))),
                path, definition);
    }

    /** Writes an entry for a vanilla world-generation registry. */
    @Api public String worldgen(String registry, String path, ScriptValue definition) throws ScriptException {
        ResourceLocation key = GameData.id(registry);
        if (!key.getNamespace().equals("minecraft") || !key.getPath().startsWith("worldgen/")) {
            throw new IllegalArgumentException("Expected a vanilla worldgen registry ID");
        }
        return dataFile(Registries.elementsDirPath(net.minecraft.resources.ResourceKey.createRegistryKey(key)), path, definition);
    }

    /** Writes a configured feature using the built-in script block-feature type. */
    @Api public String blockFeature(String path, ScriptValue configuration) throws ScriptException {
        JsonObject wrapper = new JsonObject();
        wrapper.addProperty("type", ScriptBlockFeature.ID.toString());
        wrapper.add("config", GameData.object(configuration));
        return dataFile(Registries.elementsDirPath(Registries.CONFIGURED_FEATURE), path, wrapper);
    }

    /** Writes a NeoForge biome modifier resource. */
    @Api public String biomeModifier(String path, ScriptValue definition) throws ScriptException {
        return dataFile("neoforge/biome_modifier", path, definition);
    }

    /** Writes a level-stem dimension resource. */
    @Api public String dimension(String path, ScriptValue definition) throws ScriptException {
        return dataFile(Registries.elementsDirPath(Registries.LEVEL_STEM), path, definition);
    }

    /** Writes a flat terrain dimension using the Lattice terrain generator. */
    @Api public String terrainDimension(String path, ScriptValue definition) throws ScriptException {
        ScriptContentDefinitions.Options options = new ScriptContentDefinitions.Options(GameData.object(definition));
        ResourceLocation type = GameData.id(options.string("type", ""));
        JsonElement settings = options.values().remove("settings");
        if (type.getPath().isEmpty() || settings == null || !settings.isJsonObject()) {
            throw new IllegalArgumentException("A terrain dimension requires a dimension type and flat settings");
        }
        JsonObject generator = new JsonObject();
        generator.addProperty("type", ScriptTerrainGenerator.ID.toString());
        generator.add("settings", settings);
        JsonElement stages = options.values().remove("stages");
        if (stages != null) generator.add("stages", stages);
        options.finish();
        JsonObject level = new JsonObject();
        level.addProperty("type", type.toString());
        level.add("generator", generator);
        return dataFile(Registries.elementsDirPath(Registries.LEVEL_STEM), path, level);
    }

    /** Writes a dimension-type resource. */
    @Api public String dimensionType(String path, ScriptValue definition) throws ScriptException {
        return dataFile(Registries.elementsDirPath(Registries.DIMENSION_TYPE), path, definition);
    }

    /** Registers a shared typed animation parameter for script-driven models. */
    @Api public String animationParameter(String path, ScriptValue definition) throws ScriptException {
        requireOwner();
        if (animationParameters.size() >= 256) throw new IllegalStateException("Too many shared animation parameters");
        Id id = Id.parse(ScriptContentKind.BLOCK.id(namespace, path).toString());
        ParameterSpec<?> parameter = ScriptAnimationParameter.parse(id, GameData.object(definition));
        if (animationParameters.putIfAbsent(id, parameter) != null) throw new IllegalArgumentException("Duplicate animation parameter: " + id);
        return id.toString();
    }

    /** Declares a custom synchronized or local script registry. */
    @Api public String registry(String path, ScriptValue definition) throws ScriptException {
        requireOwner();
        if (nativeRegistries.size() >= 32) throw new IllegalStateException("Too many script registries");
        ResourceLocation id = ScriptContentKind.BLOCK.id(namespace, path);
        ScriptContentDefinitions.Options options = new ScriptContentDefinitions.Options(GameData.object(definition));
        boolean sync = options.flag("sync", false);
        options.finish();
        if (BuiltInRegistries.REGISTRY.containsKey(id)
                || nativeRegistries.putIfAbsent(id, new NativeRegistry(sync, new LinkedHashMap<>())) != null) {
            throw new IllegalArgumentException("Duplicate native registry: " + id);
        }
        return id.toString();
    }

    /** Adds one serialized value to a registry declared by this package. */
    @Api public String registryEntry(String registry, String path, ScriptValue value) throws ScriptException {
        requireOwner();
        ResourceLocation registryId = ScriptContentKind.BLOCK.id(namespace, registry);
        NativeRegistry definition = nativeRegistries.get(registryId);
        if (definition == null) throw new IllegalArgumentException("Unknown script registry: " + registryId);
        if (definition.entries().size() >= 4096) throw new IllegalStateException("Too many script registry entries");
        ResourceLocation id = ScriptContentKind.BLOCK.id(namespace, path);
        ScriptRegistryEntry.Value entry = new ScriptRegistryEntry.Value(GameData.encode(value, 16_384));
        if (definition.entries().putIfAbsent(id, entry) != null) throw new IllegalArgumentException("Duplicate registry entry: " + id);
        return id.toString();
    }

    /** Declares a custom argument parser for a script command. */
    @Api public String commandArgument(String path, ScriptValue options) throws ScriptException {
        requireOwner();
        if (commandArguments.size() >= 128) throw new IllegalStateException("Too many custom command arguments");
        ResourceLocation id = ScriptContentKind.BLOCK.id(namespace, path);
        ScriptCommandArgument argument = ScriptCommandArgument.compile(GameData.object(options));
        if (commandArguments.putIfAbsent(id, argument) != null) throw new IllegalArgumentException("Duplicate command argument: " + id);
        return id.toString();
    }

    /** Declares a server command, including its argument tree and callback bindings. */
    @Api public String command(String path, ScriptValue options) throws ScriptException {
        requireOwner();
        ResourceLocation id = ScriptContentKind.BLOCK.id(namespace, path);
        if (commands.containsKey(id)) throw new IllegalArgumentException("Duplicate script command ID: " + id);
        ScriptCommandDefinition definition = ScriptCommandDefinition.parse(id, GameData.object(options), commandArguments);
        if (commandRoots.contains(definition.root()) || definition.aliases().stream().anyMatch(commandRoots::contains)) {
            throw new IllegalArgumentException("A script command root or alias has already been declared: " + id);
        }
        commandRoots.add(definition.root());
        commandRoots.addAll(definition.aliases());
        commands.put(id, definition);
        return id.toString();
    }

    /** Registers a Lattice device type with its initial data. */
    @Api public String device(String path, ScriptValue initialData) throws ScriptException {
        String data = GameData.encode(initialData, ScriptWorldData.MAX_VALUE_LENGTH);
        ResourceLocation id = check(ScriptContentKind.DEVICE, path);
        devices.put(id, data);
        keys.add(new ScriptContentKind.Key(ScriptContentKind.DEVICE, id));
        return id.toString();
    }

    /** Registers a Create train device and its update interval in ticks. */
    @Api public String trainDevice(String path, ScriptValue initialData, int interval) throws ScriptException {
        requireOwner();
        if (interval < 0 || interval > 72_000) throw new IllegalArgumentException("Train device interval must be 0–72000 ticks");
        if (trainDevices.size() >= 128) throw new IllegalStateException("Too many train device types");
        ResourceLocation id = ScriptContentKind.BLOCK.id(namespace, path);
        TrainDevice definition = new TrainDevice(GameData.encode(initialData, ScriptWorldData.MAX_VALUE_LENGTH), interval);
        if (trainDevices.putIfAbsent(id, definition) != null) throw new IllegalArgumentException("Duplicate train device: " + id);
        return id.toString();
    }

    /** Declares persistence, uniqueness, and indexing behavior for a device attribute. */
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
