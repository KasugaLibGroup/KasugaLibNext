package cn.kycraft.lattice.scripting.game;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.mojang.logging.LogUtils;
import io.micronaut.context.annotation.Context;
import jakarta.annotation.PostConstruct;
import jakarta.inject.Inject;
import jakarta.inject.Named;
import cn.kycraft.lattice.Lattice;
import cn.kycraft.lattice.LatticeApplication;
import cn.kycraft.lattice.content.device.DeviceRegistries;
import cn.kycraft.lattice.content.device.GlobalDeviceEvent;
import cn.kycraft.lattice.core.resource.pack.ScopedPackResources;
import cn.kycraft.lattice.core.resource.pack.ScopedVanillaPathResourcePack;
import cn.kycraft.lattice.core.resource.pack.VfsPackResourcesBridge;
import cn.kycraft.lattice.core.vfs.VfsPath;
import cn.kycraft.lattice.core.vfs.VfsWriteTransaction;
import cn.kycraft.lattice.core.vfs.backend.InMemoryVfs;
import cn.kycraft.lattice.registration.lattice.device.attribute.DeviceAttributeReg;
import cn.kycraft.lattice.registration.lattice.device.global.GlobalDeviceReg;
import cn.kycraft.lattice.registration.minecraft.block.BlockReg;
import cn.kycraft.lattice.registration.minecraft.block_entity.BlockEntityReg;
import cn.kycraft.lattice.registration.minecraft.data_component.DataComponentReg;
import cn.kycraft.lattice.registration.minecraft.effect.EffectReg;
import cn.kycraft.lattice.registration.minecraft.entity.EntityReg;
import cn.kycraft.lattice.registration.minecraft.item.ItemReg;
import cn.kycraft.lattice.registration.lattice.document.DocumentComponentReg;
import cn.kycraft.lattice.registration.minecraft.sound.SoundReg;
import cn.kycraft.lattice.registration.data_driven.state.StatePropertyContext;
import cn.kycraft.lattice.rendering.models.uml.dynamic.fsm.FsmRegistries;
import cn.kycraft.lattice.scripting.ScriptingSystem;
import cn.kycraft.lattice.scripting.discovery.PackageSystem;
import cn.kycraft.lattice.scripting.discovery.ScriptPackage;
import cn.kycraft.lattice.scripting.module.PackageRegistry;
import cn.kycraft.lattice.scripting.module.ResolvedPackage;
import net.minecraft.network.chat.Component;
import net.minecraft.SharedConstants;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.commands.synchronization.ArgumentTypeInfos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.packs.PackLocationInfo;
import net.minecraft.server.packs.PackResources;
import net.minecraft.server.packs.PackSelectionConfig;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.PathPackResources;
import net.minecraft.server.packs.repository.Pack;
import net.minecraft.server.packs.repository.PackSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.capabilities.RegisterCapabilitiesEvent;
import net.neoforged.neoforge.event.AddPackFindersEvent;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.entity.EntityAttributeCreationEvent;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.server.ServerAboutToStartEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.server.permission.events.PermissionGatherEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.fluids.capability.wrappers.FluidBucketWrapper;
import net.neoforged.neoforge.registries.NewRegistryEvent;
import net.neoforged.neoforge.registries.RegisterEvent;
import net.neoforged.neoforge.registries.RegistryBuilder;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Stream;

/** Owns the process-wide registry declarations and routes native hooks to a world session. */
@Context
public final class ScriptContentRegistration {
    private static final Logger LOGGER = LogUtils.getLogger();
    private record InstalledPack(Path path, PackLocationInfo location, ScopedPackResources scripts) {}
    private record VirtualPack(PackType type, Pack pack) {}
    record RegisteredEntity(EntityReg<ScriptContentMob> reg, ScriptContentDefinitions.Entity definition) {}
    record RegisteredRenderer<T extends Entity & ScriptEntityLifecycle.Owner>(EntityReg<T> reg, ScriptEntityVisual visual, float width) {}
    record RegisteredItemModel(ItemReg<Item> reg, ScriptContentDefinitions.ModelBinding model) {}

    private final Map<MinecraftServer, ScriptContentEvents> worlds = new ConcurrentHashMap<>();
    private final List<RegisteredEntity> entities = new ArrayList<>();
    private final List<RegisteredRenderer<?>> entityRenderers = new ArrayList<>();
    private final List<ItemReg<Item>> documentItems = new ArrayList<>();
    private final List<ItemReg<ScriptContentItem.AsBucket>> fluidBuckets = new ArrayList<>();
    private final Map<DocumentComponentReg<ScriptDocumentText.Type>,
            ScriptDocumentText> documentComponents = new LinkedHashMap<>();
    private final List<RegisteredItemModel> itemModels = new ArrayList<>();
    private final List<ScriptCreativeTabDefinition> creativeTabs = new ArrayList<>();
    private volatile List<InstalledPack> packs = List.of();
    private volatile @Nullable Pack generatedData;
    private volatile @Nullable Pack generatedAssets;
    private volatile List<VirtualPack> virtualPacks = List.of();
    private Map<String, ResolvedPackage> owners = Map.of();
    private Set<ScriptContentKind.Key> keys = Set.of();
    private Map<ResourceLocation, ScriptCommandDefinition> commands = Map.of();
    private Map<ResourceLocation, ScriptMenuDefinition> menus = Map.of();
    private Map<String, Map<ModConfig.Type, ScriptNativeConfig>> configurations = Map.of();
    private record NativeRegistry(Registry<ScriptRegistryEntry.Value> registry,
                                  Map<ResourceLocation, ScriptRegistryEntry.Value> entries) {}
    private final Map<ResourceLocation, NativeRegistry> nativeRegistries = new LinkedHashMap<>();

    @Inject PackageSystem packages;
    @Inject @Named("modEventBus") IEventBus modBus;
    @Inject @Named("forgeEventBus") IEventBus gameBus;
    @Inject @Named("modContainer") ModContainer modContainer;

    @PostConstruct
    void install() {
        modBus.addListener(this::register);
        modBus.addListener(this::registerScriptTypes);
        modBus.addListener(this::registerMenus);
        modBus.addListener(this::attributes);
        modBus.addListener(this::bucketCapabilities);
        modBus.addListener(this::findPacks);
        gameBus.addListener(this::startWorld);
        gameBus.addListener(this::deviceLifecycle);
        gameBus.addListener(this::finishCapturedRemoval);
        gameBus.addListener(this::tickWorld);
        gameBus.addListener(this::stopWorld);
        gameBus.addListener(EventPriority.LOWEST, this::registerCommands);
        gameBus.addListener(this::registerPermissions);
    }

    private void registerScriptTypes(RegisterEvent event) {
        event.register(Registries.FEATURE, ScriptBlockFeature.ID, ScriptBlockFeature::new);
        event.register(Registries.CHUNK_GENERATOR, ScriptTerrainGenerator.ID, () -> ScriptTerrainGenerator.SCRIPT_CODEC);
        event.register(Registries.RECIPE_SERIALIZER, ScriptCraftingRecipe.ID, () -> ScriptCraftingRecipe.SERIALIZER);
        event.register(Registries.COMMAND_ARGUMENT_TYPE, ScriptCommandArgument.ID,
                () -> ArgumentTypeInfos.registerByClass(ScriptCommandArgument.class, ScriptCommandArgument.INFO));
        NativeRegistry declared = nativeRegistries.get(event.getRegistryKey().location());
        if (declared != null) {
            for (Map.Entry<ResourceLocation, ScriptRegistryEntry.Value> entry : declared.entries().entrySet()) {
                event.register(declared.registry().key(), entry.getKey(), entry::getValue);
            }
        }
    }

    private void registerMenus(RegisterEvent event) {
        event.register(Registries.MENU, registry -> {
            for (Map.Entry<ResourceLocation, ScriptMenuDefinition> entry : menus.entrySet()) {
                if (entry.getValue().backend() == ScriptMenuDefinition.Backend.VANILLA) {
                    registry.register(entry.getKey(), ScriptNativeMenu.type(entry.getKey()));
                }
            }
        });
    }

    private void bucketCapabilities(RegisterCapabilitiesEvent event) {
        for (ItemReg<ScriptContentItem.AsBucket> bucket : fluidBuckets) {
            event.registerItem(Capabilities.FluidHandler.ITEM, (stack, context) -> new FluidBucketWrapper(stack), bucket.getEntry());
        }
    }

    private void registerCommands(RegisterCommandsEvent event) {
        for (ScriptCommandDefinition command : commands.values()) ScriptCommands.install(event.getDispatcher(), command);
    }

    private void registerPermissions(PermissionGatherEvent.Nodes event) {
        for (ScriptCommandDefinition command : commands.values()) {
            if (command.permissionNode() != null) event.addNodes(command.permissionNode());
        }
    }

    private void finishCapturedRemoval(BlockEvent.NeighborNotifyEvent event) {
        if (!(event.getLevel() instanceof ServerLevel level) || level.captureBlockSnapshots
                || level.restoringBlockSnapshots) return;
        ScriptContentEvents events = world(level.getServer());
        if (events != null) events.settleRemoval(level, event.getPos(), event.getState());
    }

    private void register(NewRegistryEvent event) {
        Path directory = FMLPaths.CONFIGDIR.get().resolve("lattice").resolve("script-content");
        if (!Files.exists(directory)) return;

        List<InstalledPack> installed = new ArrayList<>();
        List<ResolvedPackage> discovered = new ArrayList<>();
        PackageRegistry isolated = new PackageRegistry();
        List<Path> directories;
        try (Stream<Path> children = Files.list(directory)) {
            directories = children.filter(path -> Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS)).sorted().toList();
        } catch (IOException failure) {
            throw new IllegalStateException("Could not list installed script content in " + directory, failure);
        }

        packages.init();
        for (Path path : directories) {
            PackLocationInfo location = new PackLocationInfo("lattice/script-content/" + path.getFileName(),
                    Component.literal(path.getFileName().toString()), PackSource.BUILT_IN, Optional.empty());
            ScopedPackResources scripts = new ScopedVanillaPathResourcePack(path, new PathPackResources(location, path));
            if (!scripts.isRegularFile("scripts", "package.toml")) continue;
            installed.add(new InstalledPack(path, location, scripts));
            discovered.addAll(packages.scan(scripts, isolated));
        }
        if (packages.hasLoadingErrors() || !packages.getMissingEngines().isEmpty()) {
            IllegalStateException failure = new IllegalStateException("Could not resolve installed script content in "
                    + directory + "; missing engines: " + packages.getMissingEngines());
            for (Throwable error : packages.getLoadingErrors()) failure.addSuppressed(error);
            for (List<Throwable> errors : packages.getEngineErrors().values()) {
                for (Throwable error : errors) failure.addSuppressed(error);
            }
            throw failure;
        }

        Map<String, ResolvedPackage> contentOwners = new LinkedHashMap<>();
        Set<ScriptContentKind.Key> reserved = new HashSet<>();
        List<ScriptGameRegistry> declarations = new ArrayList<>();
        Set<String> commandRoots = new HashSet<>();
        for (ResolvedPackage owner : discovered) {
            if (owner.info().entry().register().isEmpty()) continue;
            String name = owner.info().name();
            try {
                ScriptGameRegistry registry = new ScriptGameRegistry(owner, reserved, commandRoots);
                try {
                    ScriptPackage.registerContent(owner, isolated, registry);
                } finally {
                    registry.seal();
                }
                declarations.add(registry);
                contentOwners.put(name, owner);
            } catch (Exception failure) {
                throw new IllegalStateException("Could not register script content in " + owner.packResources().getName()
                        + "/" + owner.packRelativeRoot() + " (" + name + ")", failure);
            }
        }

        Map<ResourceLocation, ScriptCommandDefinition> declaredCommands = new LinkedHashMap<>();
        Map<ResourceLocation, ScriptMenuDefinition> declaredMenus = new LinkedHashMap<>();
        Map<String, Map<ModConfig.Type, ScriptNativeConfig>> declaredConfigs = new LinkedHashMap<>();
        for (ScriptGameRegistry registry : declarations) {
            addRegistrations(registry);
            registry.animationParameters.values().forEach(FsmRegistries.GLOBAL.vars()::registerShared);
            registry.nativeRegistries.forEach((id, definition) -> {
                ResourceKey<Registry<ScriptRegistryEntry.Value>> key = ResourceKey.createRegistryKey(id);
                Registry<ScriptRegistryEntry.Value> created = event.create(new RegistryBuilder<>(key).sync(definition.sync()));
                nativeRegistries.put(id, new NativeRegistry(created, new LinkedHashMap<>(definition.entries())));
            });
            declaredCommands.putAll(registry.commands);
            declaredMenus.putAll(registry.menus);
            if (!registry.configurations.isEmpty()) {
                registry.configurations.forEach((type, config) -> config.register(modContainer, registry.namespace(), type));
                declaredConfigs.put(registry.namespace(), Map.copyOf(registry.configurations));
            }
        }
        generatedData = generatedData(declarations);
        generatedAssets = generatedAssets(declarations);
        virtualPacks = virtualPacks(declarations);
        commands = Map.copyOf(declaredCommands);
        menus = Map.copyOf(declaredMenus);
        configurations = Map.copyOf(declaredConfigs);
        owners = Map.copyOf(contentOwners);
        keys = Set.copyOf(reserved);
        packs = List.copyOf(installed);
        if (!keys.isEmpty()) LOGGER.info("Declared {} script content types in {} packages", keys.size(), owners.size());
    }

    @Nullable ScriptNativeConfig configuration(String namespace, ModConfig.Type type) {
        return configurations.getOrDefault(namespace, Map.of()).get(type);
    }

    @Nullable Registry<ScriptRegistryEntry.Value> nativeRegistry(ResourceLocation id) {
        NativeRegistry declared = nativeRegistries.get(id);
        return declared == null ? null : declared.registry();
    }

    private void addRegistrations(ScriptGameRegistry declarations) {
        declarations.fluids.forEach((id, definition) -> {
            ItemReg<ScriptContentItem.AsBucket> bucket = definition.register(id, this);
            if (bucket != null) fluidBuckets.add(bucket);
        });
        declarations.creativeTabs.forEach((id, definition) -> {
            definition.register(id);
            creativeTabs.add(definition);
        });
        for (ResourceLocation id : declarations.components) {
            new DataComponentReg<>(id.getPath(), ScriptItemComponents::jsonType)
                    .withProperty(ResourceLocation.class, ignored -> id).setParent(LatticeApplication.REGISTRY);
        }
        declarations.documentComponents.forEach((id, definition) -> {
            DocumentComponentReg<ScriptDocumentText.Type> component = new DocumentComponentReg<>(
                    id.getPath(), ScriptDocumentText.Type::new);
            component.withProperty(ResourceLocation.class, ignored -> id).setParent(LatticeApplication.REGISTRY);
            documentComponents.put(component, definition);
        });
        declarations.blocks.forEach((id, definition) -> {
            BlockEntityReg<ScriptContentBlock.Storage> storage = new BlockEntityReg<>(id.getPath(),
                    reg -> (pos, state) -> definition.inventory() == null
                            ? new ScriptContentBlock.Storage(reg.getEntry(), pos, state)
                            : new ScriptContentInventory(reg.getEntry(), pos, state, definition.inventory()));
            BlockReg<ScriptContentBlock> block = new BlockReg<>(id.getPath(),
                    reg -> properties -> StatePropertyContext.construct(definition.states(),
                            () -> definition.waterloggable()
                                    ? new ScriptContentBlock.Waterlogged(properties, this, id, storage::getEntry, definition)
                                    : new ScriptContentBlock(properties, this, id, storage::getEntry, definition)));
            block.withProperty(ResourceLocation.class, ignored -> id)
                    .withProperty(BlockBehaviour.Properties.class, definition::apply)
                    .withShapePlan(definition.shapes())
                    .setParent(LatticeApplication.REGISTRY);
            storage.validBlocks(block::getEntry).withProperty(ResourceLocation.class, ignored -> id)
                    .setParent(LatticeApplication.REGISTRY);
            if (definition.inventory() != null) {
                storage.addCapability(Capabilities.ItemHandler.BLOCK,
                        (tile, side) -> tile instanceof ScriptContentInventory inventory ? inventory.automation() : null);
            }
            if (definition.item()) {
                ItemReg.of(id.getPath(), properties -> new ScriptContentItem.AsBlock(block.getEntry(), properties, this, id))
                        .withProperty(ResourceLocation.class, ignored -> id)
                        .setParent(LatticeApplication.REGISTRY);
            }
        });
        declarations.entities.forEach((id, definition) -> {
            EntityReg<ScriptContentMob> entity = EntityReg.of(id.getPath(),
                    (type, level) -> new ScriptContentMob(type, level, this, id, definition));
            if (definition.fireImmune()) entity.fireImmune();
            registerEntity(entity, id, definition.width(), definition.height(), definition.trackingRange(), definition.visual());
            entities.add(new RegisteredEntity(entity, definition));
        });
        declarations.props.forEach((id, definition) -> {
            EntityReg<ScriptContentProp> entity = EntityReg.of(id.getPath(),
                    (type, level) -> new ScriptContentProp(type, level, this, id, definition));
            if (!definition.persistent()) entity.noSave();
            registerEntity(entity, id, definition.width(), definition.height(), definition.trackingRange(), definition.visual());
        });
        declarations.projectiles.forEach((id, definition) -> {
            EntityReg<ScriptContentProjectile> entity = EntityReg.of(id.getPath(),
                    (type, level) -> new ScriptContentProjectile(type, level, this, id, definition));
            if (!definition.persistent()) entity.noSave();
            registerEntity(entity, id, definition.width(), definition.height(), definition.trackingRange(), definition.visual());
        });
        declarations.items.forEach((id, definition) -> {
            ItemReg<Item> item = ItemReg.<Item>of(id.getPath(), properties -> definition.document()
                    ? new ScriptContentItem.AsDocument(properties, this, id, definition.maxStackSize())
                    : new ScriptContentItem(properties, this, id, definition.use()))
                    .withProperty(ResourceLocation.class, ignored -> id)
                    .withProperty(Item.Properties.class, definition::apply)
                    .setParent(LatticeApplication.REGISTRY);
            if (definition.document()) documentItems.add(item);
            if (definition.model() != null) itemModels.add(new RegisteredItemModel(item, definition.model()));
        });
        declarations.effects.forEach((id, definition) -> EffectReg.of(id.getPath(),
                        (category, color) -> new ScriptContentEffect(category, color, this, id, definition))
                .withProperty(ResourceLocation.class, ignored -> id)
                .category(definition.category()).color(definition.color())
                .setParent(LatticeApplication.REGISTRY));
        declarations.sounds.forEach((id, range) -> {
            SoundReg sound = range == 0 ? SoundReg.of(id.getPath()) : SoundReg.of(id.getPath(), range);
            sound.withProperty(ResourceLocation.class, ignored -> id).setParent(LatticeApplication.REGISTRY);
        });
        declarations.deviceAttributes.forEach((id, definition) -> {
            DeviceAttributeReg<ScriptDeviceAttribute, cn.kycraft.lattice.content.device.DeviceAttributeType<ScriptDeviceAttribute>> attribute =
                    new DeviceAttributeReg<>(id.getPath(), (tag, provider) -> new ScriptDeviceAttribute(id, tag.getString("value")));
            if (definition.unique()) attribute.unique();
            if (definition.indexable()) attribute.indexable();
            if (!definition.persistent()) attribute.notPersistent();
            attribute.withProperty(ResourceLocation.class, ignored -> id).setParent(LatticeApplication.REGISTRY);
        });
        if (!declarations.trainDevices.isEmpty()) {
            Lattice.getContext().findBean(ScriptCreateProvider.class).ifPresent(provider ->
                    declarations.trainDevices.forEach((id, definition) ->
                            provider.registerTrainDevice(id, definition.initialData(), definition.interval(), (server, snapshot) -> {
                                ScriptGameRuntime runtime = Lattice.getBean(ScriptingSystem.class).gameRuntime(server);
                                if (runtime != null && runtime.listens("create.device")) runtime.emit("create.device", id.toString(), snapshot);
                            })));
        }
        declarations.devices.forEach((id, initialData) ->
                new GlobalDeviceReg<>(id.getPath(), () -> new ScriptDeviceType(id, initialData))
                        .withProperty(ResourceLocation.class, ignored -> id)
                        .setParent(LatticeApplication.REGISTRY));
    }

    private <T extends Entity & ScriptEntityLifecycle.Owner> void registerEntity(EntityReg<T> reg, ResourceLocation id,
            float width, float height, int trackingRange, ScriptEntityVisual visual) {
        reg.size(width, height).clientTrackingRange(trackingRange);
        reg.withProperty(ResourceLocation.class, ignored -> id).setParent(LatticeApplication.REGISTRY);
        entityRenderers.add(new RegisteredRenderer<>(reg, visual, width));
    }

    private void attributes(EntityAttributeCreationEvent event) {
        for (RegisteredEntity entity : entities) {
            ScriptContentDefinitions.Entity definition = entity.definition();
            definition.ai().validateTargets();
            event.put(entity.reg().getEntry(), Mob.createMobAttributes()
                    .add(Attributes.MAX_HEALTH, definition.health())
                    .add(Attributes.MOVEMENT_SPEED, definition.speed())
                    .add(Attributes.FOLLOW_RANGE, definition.followRange())
                    .add(Attributes.ATTACK_DAMAGE, definition.attackDamage())
                    .add(Attributes.ATTACK_KNOCKBACK).build());
        }
        for (ScriptCreativeTabDefinition tab : creativeTabs) tab.validateItems();
    }

    List<RegisteredRenderer<?>> entityRenderers() { return entityRenderers; }
    List<ItemReg<Item>> documentItems() { return documentItems; }
    List<ItemReg<ScriptContentItem.AsBucket>> fluidBuckets() { return fluidBuckets; }
    Map<DocumentComponentReg<ScriptDocumentText.Type>,
            ScriptDocumentText> documentComponents() { return documentComponents; }
    List<RegisteredItemModel> itemModels() { return itemModels; }

    private static @Nullable Pack generatedData(List<ScriptGameRegistry> declarations) {
        Map<String, String> files = new LinkedHashMap<>();
        for (ScriptGameRegistry registry : declarations) {
            for (Map.Entry<String, String> file : registry.dataFiles.entrySet()) {
                if (files.putIfAbsent(file.getKey(), file.getValue()) != null) {
                    throw new IllegalArgumentException("Duplicate generated data file: " + file.getKey());
                }
            }
        }
        return generatedPack("lattice/script-generated-data", "Lattice script-generated data",
                PackType.SERVER_DATA, Pack.Position.TOP, files);
    }

    private static @Nullable Pack generatedAssets(List<ScriptGameRegistry> declarations) {
        Map<String, String> files = new LinkedHashMap<>();
        Set<ResourceLocation> modelResources = new java.util.LinkedHashSet<>();
        for (ScriptGameRegistry registry : declarations) {
            modelResources.addAll(registry.modelResources);
            registry.fluids.forEach((id, fluid) -> addFluidModels(files, id, fluid));
            for (ScriptContentDefinitions.Block block : registry.blocks.values()) {
                if (block.model() != null) modelResources.add(block.model().id());
            }
            for (ScriptContentDefinitions.Entity entity : registry.entities.values()) {
                if (entity.visual().model() != null) modelResources.add(entity.visual().model().id());
            }
            for (ScriptContentProp.Definition prop : registry.props.values()) {
                if (prop.visual().model() != null) modelResources.add(prop.visual().model().id());
            }
            for (ScriptContentProjectile.Definition projectile : registry.projectiles.values()) {
                if (projectile.visual().model() != null) modelResources.add(projectile.visual().model().id());
            }
            for (Map.Entry<ResourceLocation, ScriptContentDefinitions.ItemType> entry : registry.items.entrySet()) {
                ScriptContentDefinitions.ItemType item = entry.getValue();
                ResourceLocation id = entry.getKey();
                String path = "assets/" + id.getNamespace() + "/models/item/" + id.getPath() + ".json";
                if (item.model() != null) {
                    modelResources.add(item.model().id());
                    files.put(path, "{\"parent\":\"minecraft:builtin/entity\"}");
                } else if (item.document()) {
                    files.put(path, "{\"parent\":\"minecraft:item/paper\"}");
                }
            }
        }
        JsonObject modelProxy = new JsonObject();
        for (ResourceLocation resource : modelResources) {
            if (!resource.getPath().startsWith("models/")) continue;
            String namespace = resource.getNamespace();
            if (!modelProxy.has(namespace)) modelProxy.add(namespace, new JsonArray());
            modelProxy.getAsJsonArray(namespace).add(resource.getPath());
        }
        if (!modelProxy.isEmpty()) files.put("assets/lattice/models/model_proxy.json", modelProxy.toString());
        return generatedPack("lattice/script-generated-assets", "Lattice script-generated assets",
                PackType.CLIENT_RESOURCES, Pack.Position.BOTTOM, files);
    }

    private static void addFluidModels(Map<String, String> files, ResourceLocation id, ScriptFluidDefinition fluid) {
        String assets = "assets/" + id.getNamespace() + "/";
        files.put(assets + "blockstates/" + id.getPath() + ".json", """
                {"variants":{"":{"model":"%s"}}}
                """.formatted(id.withPrefix("block/")));
        files.put(assets + "models/block/" + id.getPath() + ".json", """
                {"textures":{"particle":"%s"}}
                """.formatted(fluid.still()));
        if (fluid.bucket()) {
            files.put(assets + "models/item/" + id.getPath() + "_bucket.json", """
                    {"parent":"neoforge:item/bucket","loader":"neoforge:fluid_container","fluid":"%s"}
                    """.formatted(id));
        }
    }

    private static @Nullable Pack generatedPack(String name, String description, PackType type, Pack.Position position,
                                                Map<String, String> files) {
        if (files.isEmpty()) return null;
        Map<VfsPath, byte[]> payload = new LinkedHashMap<>();
        files.forEach((nameInPack, value) -> payload.put(VfsPath.of(nameInPack).requirePortable(),
                value.getBytes(StandardCharsets.UTF_8)));
        return vfsPack(name, description, type, position, payload);
    }

    private static List<VirtualPack> virtualPacks(List<ScriptGameRegistry> declarations) {
        Map<ResourceLocation, VirtualPack> packs = new LinkedHashMap<>();
        for (ScriptGameRegistry registry : declarations) {
            for (Map.Entry<ResourceLocation, ScriptResourcePack> entry : registry.resourcePacks.entrySet()) {
                ResourceLocation id = entry.getKey();
                if (packs.containsKey(id)) throw new IllegalArgumentException("Duplicate virtual resource pack: " + id);
                String name = "lattice/script-virtual/" + id.getNamespace() + "/" + id.getPath();
                ScriptResourcePack contents = entry.getValue();
                Pack pack = vfsPack(name, "Lattice script pack " + id, contents.type(), Pack.Position.TOP, contents.files());
                packs.put(id, new VirtualPack(contents.type(), pack));
            }
        }
        return List.copyOf(packs.values());
    }

    private static Pack vfsPack(String name, String description, PackType type, Pack.Position position,
                                Map<VfsPath, byte[]> files) {
        InMemoryVfs vfs = new InMemoryVfs(name);
        try (VfsWriteTransaction writes = vfs.beginTransaction()) {
            writes.putString(VfsPath.of("pack.mcmeta"), """
                    {"pack":{"pack_format":%d,"description":"%s"}}
                    """.formatted(SharedConstants.getCurrentVersion().getPackVersion(type), description));
            for (Map.Entry<VfsPath, byte[]> file : files.entrySet()) {
                writes.putBytes(file.getKey(), file.getValue());
            }
            writes.commit();
        } catch (IOException failure) {
            throw new IllegalStateException("Could not build " + description, failure);
        }
        PackLocationInfo info = new PackLocationInfo(vfs.sourceId(),
                Component.literal(description), PackSource.BUILT_IN, Optional.empty());
        Pack.ResourcesSupplier supplier = new Pack.ResourcesSupplier() {
            @Override public PackResources openPrimary(PackLocationInfo location) {
                return new VfsPackResourcesBridge(vfs, location);
            }

            @Override public PackResources openFull(PackLocationInfo location, Pack.Metadata metadata) {
                return openPrimary(location);
            }
        };
        return Objects.requireNonNull(Pack.readMetaAndCreate(info, supplier, type,
                new PackSelectionConfig(true, position, false)), "Invalid generated pack metadata");
    }

    private void findPacks(AddPackFindersEvent event) {
        PackType type = event.getPackType();
        event.addRepositorySource(output -> {
            for (InstalledPack installed : packs) {
                if (!installed.scripts().isRegularFile("", "pack.mcmeta")) continue;
                Pack pack = Pack.readMetaAndCreate(installed.location(), new PathPackResources.PathResourcesSupplier(installed.path()),
                        type, new PackSelectionConfig(true, Pack.Position.TOP, false));
                if (pack != null) output.accept(pack);
            }
            if (type == PackType.SERVER_DATA && generatedData != null) output.accept(generatedData);
            if (type == PackType.CLIENT_RESOURCES && generatedAssets != null) output.accept(generatedAssets);
            for (VirtualPack virtualPack : virtualPacks) {
                if (virtualPack.type() == type) output.accept(virtualPack.pack());
            }
        });
    }

    public List<ScopedPackResources> runtimePacks(List<ScopedPackResources> resources) {
        if (packs.isEmpty()) return new ArrayList<>(resources);
        List<ScopedPackResources> result = new ArrayList<>();
        Set<String> installedNames = new HashSet<>();
        for (InstalledPack installed : packs) {
            result.add(installed.scripts());
            installedNames.add(installed.location().id());
        }
        for (ScopedPackResources resource : resources) {
            if (!installedNames.contains(resource.getName())) result.add(resource);
        }
        return result;
    }

    public boolean isOwner(ResolvedPackage owner) {
        String name = owner.info().name();
        if (name == null) return false;
        ResolvedPackage installed = owners.get(name);
        return installed != null && installed.packResources() == owner.packResources()
                && installed.packRelativeRoot().equals(owner.packRelativeRoot());
    }

    boolean owns(ScriptContentKind kind, ResourceLocation id) {
        if (!keys.contains(new ScriptContentKind.Key(kind, id))) return false;
        return switch (kind) {
            case BLOCK -> BuiltInRegistries.BLOCK.get(id) instanceof ScriptContentBlock;
            case ITEM -> BuiltInRegistries.ITEM.get(id) instanceof ScriptItemBehavior;
            default -> true;
        };
    }

    @Nullable ScriptCommandDefinition command(ResourceLocation id) { return commands.get(id); }

    @Nullable ScriptMenuDefinition menu(ResourceLocation id) { return menus.get(id); }
    Map<ResourceLocation, ScriptMenuDefinition> menus() { return menus; }

    private void startWorld(ServerAboutToStartEvent event) {
        if (!keys.isEmpty()) worlds.put(event.getServer(), new ScriptContentEvents());
    }

    private void deviceLifecycle(GlobalDeviceEvent event) {
        ScriptContentEvents world = world(event.server());
        if (world == null || !(event.device() instanceof ScriptDeviceValue device)) return;
        ResourceLocation type = DeviceRegistries.DEVICE.getKey(device.getType());
        if (type == null) return;
        String hook = event.action().name().toLowerCase(Locale.ROOT);
        world.lifecycle(ScriptContentKind.DEVICE, type, hook, () -> {
            Map<String, Object> snapshot = ScriptDevice.snapshot(event.id(), device);
            if (event.source() != null) {
                snapshot.put("source", ScriptDevice.snapshot(event.source().id(), event.source().device()));
            }
            if (event.attribute() != null) {
                ResourceLocation attributeType = DeviceRegistries.DEVICE_ATTRIBUTE.getKey(event.attribute().getType());
                snapshot.put("attributeType", attributeType == null ? null : attributeType.toString());
                snapshot.put("attributeValue", event.attribute() instanceof ScriptDeviceAttribute attribute
                        ? GameData.decode(attribute.value()) : null);
            }
            return snapshot;
        });
    }

    private void tickWorld(ServerTickEvent.Pre event) {
        ScriptContentEvents world = worlds.get(event.getServer());
        if (world != null) world.tick();
    }

    private void stopWorld(ServerStoppedEvent event) { worlds.remove(event.getServer()); }

    @Nullable ScriptContentEvents world(MinecraftServer server) { return worlds.get(server); }

    public void activate(MinecraftServer server, ScriptGameRuntime runtime) {
        ScriptContentEvents world = world(server);
        if (world != null) {
            runtime.activateContent();
            world.activate(runtime);
        }
    }

    public void retire(MinecraftServer server, ScriptGameRuntime runtime) {
        ScriptContentEvents world = world(server);
        if (world != null) world.retire(runtime);
    }
}
