/** Editor declarations for the global Game API provided to a named Lattice script package. */
export type ResourceId = string;
export type Uuid = string;
export type Hand = "main_hand" | "off_hand";
export type LogicalSide = "client" | "server";
export type Subscription = number;

export type JsonValue =
    | null | boolean | number | string
    | readonly JsonValue[]
    | { readonly [key: string]: JsonValue };

/** The callback runs on the package's script thread after the game-thread operation. */
export type Done<T> = (...result: [value: T, error: null] | [value: null, error: string]) => void;
export type Listener<T> = (event: T) => void;

export interface Position {
    readonly dimension: ResourceId;
    readonly x: number;
    readonly y: number;
    readonly z: number;
}

export type WorldWeather = "clear" | "rain" | "thunder";
export type WorldHeightmap = "world_surface" | "ocean_floor" | "motion_blocking" | "motion_blocking_no_leaves";

export interface WorldClock {
    readonly dimension: ResourceId;
    readonly gameTime: number;
    readonly dayTime: number;
}

export interface WorldSnapshot extends WorldClock {
    readonly minY: number;
    /** Exclusive upper build-height limit. */
    readonly maxY: number;
    readonly difficulty: "peaceful" | "easy" | "normal" | "hard";
    readonly hasSkylight: boolean;
    readonly weather: WorldWeather;
}

export interface ChunkPosition {
    readonly dimension: ResourceId;
    readonly chunkX: number;
    readonly chunkZ: number;
}

export interface ChunkSnapshot extends ChunkPosition {
    readonly status: "full" | "block_ticking" | "entity_ticking";
}

export interface BlockSnapshot extends Position {
    readonly id: ResourceId;
    readonly properties: Readonly<Record<string, string>>;
}

export interface EntitySnapshot extends Position {
    readonly id: ResourceId;
    readonly entity: Uuid;
    readonly name: string;
    readonly yaw: number;
    readonly pitch: number;
    readonly velocity: readonly [x: number, y: number, z: number];
    readonly health?: number;
    readonly maxHealth?: number;
    readonly projectileOwner?: Uuid | null;
}

export interface LivingEntitySnapshot extends EntitySnapshot {
    readonly health: number;
    readonly maxHealth: number;
}

export interface PlayerSnapshot extends LivingEntitySnapshot {}

export interface ProjectileSnapshot extends EntitySnapshot {
    readonly projectileOwner: Uuid | null;
}

/** A block or entity hit detected by native projectile collision. */
export interface ProjectileImpactEvent extends ProjectileSnapshot {
    readonly impact: { readonly point: readonly [number, number, number] } & (
        | { readonly type: "block"; readonly block: BlockSnapshot; readonly face: string }
        | { readonly type: "entity"; readonly target: EntitySnapshot }
        | { readonly type: "miss" }
    );
}

export type EquipmentSlot = "mainhand" | "offhand" | "feet" | "legs" | "chest" | "head" | "body";

export interface EffectOptions {
    /** Positive lifetime in game ticks, or -1 for an infinite effect. */
    readonly duration: number;
    /** Zero-based effect strength. Defaults to 0. */
    readonly amplifier?: number;
    readonly ambient?: boolean;
    /** Show effect particles. Defaults to true. */
    readonly particles?: boolean;
    /** Show the effect icon. Defaults to the particles setting. */
    readonly icon?: boolean;
}

export interface EntityEffectSnapshot extends Required<EffectOptions> {
    readonly id: ResourceId;
}

export type EffectCategory = "beneficial" | "harmful" | "neutral";

export interface EffectTypeSnapshot {
    readonly id: ResourceId;
    readonly category: EffectCategory;
    readonly color: number;
    readonly instantaneous: boolean;
}

export interface EntityNavigation {
    readonly active: boolean;
    readonly stuck: boolean;
    /** The native path target and reachability are present when the mob has a path. */
    readonly target?: Position;
    readonly canReach?: boolean;
}

export interface NavigationResult {
    readonly status: "reached" | "blocked" | "cancelled" | "superseded" | "timed_out" | "unloaded";
}

export interface ScriptGoalSnapshot {
    readonly id: string;
    readonly enabled: boolean;
    readonly running: boolean;
}

export interface EntityRiding {
    readonly vehicle: EntitySnapshot | null;
    readonly passengers: readonly EntitySnapshot[];
}

export interface ItemSnapshot {
    readonly id: ResourceId;
    readonly count: number;
    readonly damage: number;
    readonly maxDamage: number;
    readonly maxCount: number;
}

export interface InventorySnapshot extends ItemSnapshot {
    readonly slot: number;
}

export interface InventoryMenuSnapshot {
    readonly player: Uuid;
    readonly menuId: number;
    /** Total menu slots, including any player inventory slots shown by the menu. */
    readonly slots: number;
    /** Registry ID when the menu has a registered type. */
    readonly type?: ResourceId;
}

export type BlockStateValue = string | number | boolean;
export type BlockFace = "down" | "up" | "north" | "south" | "west" | "east";

export type StatePropertyDefinition =
    | { readonly type: "boolean"; readonly default?: boolean }
    | { readonly type: "integer"; readonly min: number; readonly max: number; readonly default?: number }
    | { readonly type: "enum"; readonly values: readonly string[]; readonly default?: string }
    | { readonly type: "vanilla"; readonly property: string; readonly default?: BlockStateValue };

/** A fixed level from 0 to 15 or the name of a boolean or 0–15 integer state property. */
export type BlockStateLevel = number | string;

export interface BlockRedstoneDefinition {
    /** Weak output. Defaults to the direct output when only directSignal is set. */
    readonly signal?: BlockStateLevel;
    /** Strong output into adjacent blocks. */
    readonly directSignal?: BlockStateLevel;
    /** Analog output read by a comparator. */
    readonly comparator?: BlockStateLevel;
    /** World faces emitting weak and strong output. Defaults to all six faces. */
    readonly faces?: readonly BlockFace[];
}

/** Storage backed by the native chest menu and a persistent block inventory. */
export interface BlockInventoryDefinition {
    /** Rows of nine slots, from 1 to 6. Defaults to 3. */
    readonly rows?: number;
    /** Menu title. Defaults to the localized block name. */
    readonly title?: string;
    /** Open the menu on ordinary block use. Defaults to true. */
    readonly openOnUse?: boolean;
}

export type BlockShapeSlot = "outline" | "collision" | "visual" | "interaction" | "support" | "occlusion";

export type BlockShapeBox = readonly [
    minX: number, minY: number, minZ: number, maxX: number, maxY: number, maxZ: number,
];

export type BlockShapes = Readonly<Partial<Record<BlockShapeSlot, "native" | "empty" | readonly BlockShapeBox[]>>>;

export interface BlockShapeOverride {
    /** This entry applies when all listed state properties match. */
    readonly when: Readonly<Record<string, BlockStateValue>>;
    readonly shapes: BlockShapes;
}

/** Static settings for a custom block with its own persistent block entity. */
export interface BlockDefinition {
    /** Nonnegative mining hardness, or -1 for unbreakable. Defaults to 1.5. */
    readonly hardness?: number;
    /** Blast resistance. Defaults to 6. */
    readonly resistance?: number;
    /** Emitted light. Defaults to 0. */
    readonly light?: BlockStateLevel;
    /** Native properties that are synchronized, saved and available to block model variants. */
    readonly stateProperties?: Readonly<Record<string, StatePropertyDefinition>>;
    /** How player placement sets a vanilla facing or axis property. Defaults to keeping the registered state. */
    readonly placement?: "default" | "horizontal_facing" | "clicked_face" | "clicked_axis";
    readonly redstone?: BlockRedstoneDefinition;
    readonly inventory?: BlockInventoryDefinition;
    /** Shape slots in block-local pixels, with 16 pixels per block. */
    readonly shapes?: BlockShapes;
    /** Matching entries override individual slots in declaration order. */
    readonly shapeOverrides?: readonly BlockShapeOverride[];
    /** Block-entity model. May bind a resource-defined animation state machine. */
    readonly model?: AnimatedContentModelBinding;
    /** Enable native waterlogging. Requires the vanilla WATERLOGGED state property. */
    readonly waterloggable?: boolean;
    readonly noCollision?: boolean;
    readonly noOcclusion?: boolean;
    readonly requiresCorrectTool?: boolean;
    /** Enable random_tick under vanilla random tick rules. */
    readonly randomTicks?: boolean;
    /** Interval in game ticks for the tick hook. Defaults to 0 (disabled). */
    readonly tickInterval?: number;
    /** Create a block item using the same ID. Defaults to true. */
    readonly item?: boolean;
}

export interface ScriptGoalDefinition {
    readonly type: "script";
    readonly id: string;
    readonly flags?: readonly ("move" | "look" | "jump" | "target")[];
    readonly enabledByDefault?: boolean;
    readonly tickInterval?: number;
}

export type EntityGoalDefinition = { readonly priority: number } & (
    | { readonly type: "float" | "random_look_around" }
    | { readonly type: "random_stroll"; readonly speed?: number; readonly interval?: number }
    | { readonly type: "panic"; readonly speed?: number }
    | { readonly type: "look_at_player"; readonly distance?: number; readonly probability?: number }
    | { readonly type: "melee_attack"; readonly speed?: number; readonly followUnseen?: boolean }
    | ScriptGoalDefinition
);

export type EntityTargetGoalDefinition = { readonly priority: number } & (
    | { readonly type: "hurt_by_target" }
    | ScriptGoalDefinition
    | {
        readonly type: "nearest_attackable_target";
        /** Type of living entity to target. Defaults to minecraft:player. */
        readonly entityType?: ResourceId;
        readonly interval?: number;
        readonly mustSee?: boolean;
        readonly mustReach?: boolean;
    }
);

/** Resource address and optional member used by Lattice's shared model pipeline. */
export interface ContentModelBinding {
    readonly id: ResourceId;
    /** Defaults to the resource's default model. */
    readonly member?: string;
}

export interface AnimatedContentModelBinding extends ContentModelBinding {
    /** Uniform world scale, from 0.01 to 32. Defaults to 1. */
    readonly scale?: number;
    /** State machine resource ID. Parameters are set through the instance handle. */
    readonly stateMachine?: ResourceId;
}

export interface ContentAnimationSnapshot {
    readonly id: ResourceId;
    readonly version: number;
    readonly states: Readonly<Record<string, string>>;
}

/** Codec and default value shared by FSM definitions that reference this parameter ID. */
export type AnimationParameterDefinition = {
    /** Include changes in native FSM synchronization. Defaults to false. */
    readonly sync?: boolean;
    /** Reset to the default after evaluating a tick. Defaults to false. */
    readonly ephemeral?: boolean;
    /** Allow writes through block and entity handles. Defaults to true. */
    readonly externalWritable?: boolean;
} & (
    | { readonly type: "bool"; readonly default: boolean }
    | { readonly type: "int" | "float"; readonly default: number; readonly min?: number; readonly max?: number }
    | { readonly type: "string"; readonly default: string; readonly maxLength?: number }
    | { readonly type: "choice"; readonly default: string; readonly values: readonly string[] }
    | { readonly type: "vec3"; readonly default: readonly [number, number, number] }
);

export interface EntityRendererDefinition {
    /** Item model fallback. Defaults to minecraft:armor_stand. */
    readonly displayItem?: ResourceId;
    readonly displayScale?: number;
    readonly model?: AnimatedContentModelBinding;
    /** Defaults to half the entity width. Zero disables the vanilla shadow. */
    readonly shadowRadius?: number;
    /** Defaults to yaw. Heading also follows pitch. Camera faces the current render view. */
    readonly facing?: "yaw" | "heading" | "camera" | "fixed";
}

export interface NativeEntityDefinition extends EntityRendererDefinition {
    /** Hitbox width in blocks. Defaults to 0.6. */
    readonly width?: number;
    /** Hitbox height in blocks. Defaults to 1. */
    readonly height?: number;
    /** Client tracking range in chunks. Defaults to 8. */
    readonly trackingRange?: number;
    /** Reference a renderer declared earlier in the same package, in place of inline renderer fields. */
    readonly renderer?: ResourceId;
}

/** Static settings for a living entity with vanilla movement, damage, and persistence. */
export interface EntityDefinition extends NativeEntityDefinition {
    /** Maximum health. Defaults to 20. */
    readonly health?: number;
    /** Base movement speed attribute. Defaults to 0.25. */
    readonly speed?: number;
    /** Follow range for the native target selector. Defaults to 16 blocks. */
    readonly followRange?: number;
    /** Base melee attack damage. Defaults to 2. */
    readonly attackDamage?: number;
    /** Native action goals. Lower priority numbers take precedence. */
    readonly goals?: readonly EntityGoalDefinition[];
    /** Native goals for selecting an attack target. */
    readonly targetGoals?: readonly EntityTargetGoalDefinition[];
    readonly fireImmune?: boolean;
}

export interface PropDefinition extends NativeEntityDefinition {
    /** Downward acceleration. Defaults to zero. */
    readonly gravity?: number;
    /** Velocity multiplier after each movement tick. Defaults to one. */
    readonly drag?: number;
    readonly seats?: number;
    readonly collidable?: boolean;
    readonly pickable?: boolean;
    readonly persistent?: boolean;
}

export interface ProjectileDefinition extends NativeEntityDefinition {
    /** Defaults to 0.25 for projectiles. */
    readonly width?: number;
    /** Defaults to 0.25 for projectiles. */
    readonly height?: number;
    /** Maximum lifetime in game ticks. Defaults to 200. */
    readonly lifetime?: number;
    readonly gravity?: number;
    readonly damage?: number;
    readonly discardOnHit?: boolean;
    readonly persistent?: boolean;
}

export interface ProjectileLaunch {
    readonly x: number;
    readonly y: number;
    readonly z: number;
    readonly vx: number;
    readonly vy: number;
    readonly vz: number;
    readonly owner?: Uuid;
}

export interface FoodDefinition {
    /** Hunger points restored, from 0 to 20. */
    readonly nutrition?: number;
    /** Saturation modifier, from 0 to 1. */
    readonly saturationModifier?: number;
    readonly alwaysEdible?: boolean;
    readonly fast?: boolean;
}

export interface ItemDefinition {
    /** Stack limit from 1 to 99. Defaults to 64, or 1 for damageable items. */
    readonly maxStackSize?: number;
    /** Maximum durability. Omit or set to 0 for an item without durability. */
    readonly durability?: number;
    readonly fireResistant?: boolean;
    /** Enables vanilla eating and the finish behavior hook. */
    readonly food?: FoodDefinition;
    /** Default persistent data components validated by their native JSON codecs. */
    readonly components?: Readonly<Record<ResourceId, JsonValue>>;
    /** Enable held use with a duration and a vanilla client animation. */
    readonly use?: ItemUseDefinition;
    /** Client model for GUI, held, and dropped render paths. guiScale affects the GUI only. */
    readonly model?: ContentModelBinding & { readonly guiScale?: number };
    /** Use the DocumentItem renderer. This option is exclusive with food, use and model. */
    readonly document?: boolean;
}

export interface DocumentTextDefinition {
    /** Horizontal position on the 128-pixel document. Defaults to 4. */
    readonly x?: number;
    /** Vertical position on the 128-pixel document. Defaults to 4. */
    readonly y?: number;
    /** RGB text color. Defaults to white. */
    readonly color?: number;
}

export type DocumentLayer =
    | (DocumentTextDefinition & {
        readonly type: "text";
        /** Static text. Omit to use the string stored on the item. */
        readonly text?: string;
        readonly prefix?: string;
        readonly suffix?: string;
    })
    | (DocumentTextDefinition & {
        readonly type: "rectangle" | "texture";
        readonly width?: number;
        readonly height?: number;
    } & ({ readonly type: "rectangle" } | {
        readonly type: "texture";
        /** Resource path including textures/ and the extension. */
        readonly texture: ResourceId;
    }));

export type DocumentComponentDefinition =
    | DocumentTextDefinition
    | { readonly layers: readonly DocumentLayer[] };

export interface ItemUseDefinition {
    readonly duration?: number;
    readonly animation?: "none" | "eat" | "drink" | "block" | "bow" | "spear" | "crossbow"
        | "spyglass" | "toot_horn" | "brush" | "custom";
}

export interface EffectAttributeModifier {
    /** The game scales the amount by amplifier + 1. */
    readonly amount: number;
    /** Defaults to an additive attribute modifier. */
    readonly operation?: "add_value" | "add_multiplied_base" | "add_multiplied_total";
}

export interface EffectDefinition {
    /** Defaults to neutral. */
    readonly category?: EffectCategory;
    /** RGB color from 0x000000 to 0xffffff. Defaults to white. */
    readonly color?: number;
    /** Interval for the tick hook. Defaults to 0 (disabled). */
    readonly tickInterval?: number;
    readonly attributeModifiers?: Readonly<Record<ResourceId, EffectAttributeModifier>>;
}

export interface FluidDefinition {
    readonly levelDecrease?: number;
    readonly slopeDistance?: number;
    readonly tickRate?: number;
    readonly resistance?: number;
    readonly density?: number;
    readonly viscosity?: number;
    readonly temperature?: number;
    readonly light?: number;
    readonly supportsBoating?: boolean;
    readonly createsSources?: boolean;
    readonly canSwim?: boolean;
    readonly canDrown?: boolean;
    /** Create the bucket item. Defaults to true. */
    readonly bucket?: boolean;
    readonly stillTexture?: ResourceId;
    readonly flowingTexture?: ResourceId;
    readonly overlayTexture?: ResourceId;
    /** Unsigned ARGB color. Defaults to opaque white. */
    readonly tint?: number;
}

export interface CreativeTabDefinition {
    readonly title?: string;
    readonly titleKey?: string;
    readonly icon?: ResourceId;
    readonly items?: readonly ResourceId[];
    readonly search?: boolean;
}

/** A file below the registering namespace in the selected native pack type. */
export type VirtualResourceFile = { readonly path: string } & (
    | { readonly text: string; readonly base64?: never }
    | { readonly base64: string; readonly text?: never }
);

export type NativeConfigScope = "startup" | "common" | "server" | "client";
export type NativeConfigScalar = boolean | number | string;
export type NativeConfigField = { readonly comment?: string } & (
    | { readonly type: "boolean"; readonly default: boolean }
    | { readonly type: "string"; readonly default: string }
    | { readonly type: "integer" | "number"; readonly default: number; readonly min?: number; readonly max?: number }
);
export type NativeConfigValues = Readonly<Record<string, NativeConfigScalar>>;

/** Registration API injected only into the entry.register scripts of an installed content pack. */
export interface ScriptGameRegistry {
    /** Register the package's NeoForge TOML configuration for this scope. */
    config(scope: NativeConfigScope, definition: Readonly<Record<string, NativeConfigField>>): void;
    /** Read a package-relative UTF-8 source file, up to 1 MiB. */
    readText(path: string): string;
    /** Read a package-relative source file as base64, up to 1 MiB before encoding. */
    readBase64(path: string): string;
    /** Publish up to 256 UTF-8 or binary files as a VFS-backed native data or resource pack. */
    resourcePack(id: ResourceId, type: "assets" | "data", files: readonly VirtualResourceFile[]): ResourceId;
    /** Publish a model resource under models/ into the host pipeline's load list. */
    modelResource(path: ResourceId): ResourceId;
    /** Register a typed parameter shared by native FSM resources. Returns the namespaced ID. */
    animationParameter(id: ResourceId, options: AnimationParameterDefinition): ResourceId;
    /** Register a native sound event. Omit range to let volume determine the broadcast radius. */
    sound(path: string, definition: { readonly range?: number }): ResourceId;
    /** Declare a block and return its namespaced registry ID. */
    block(id: ResourceId, options: BlockDefinition): ResourceId;
    /** Declare a living entity type and return its namespaced registry ID. */
    entity(id: ResourceId, options: EntityDefinition): ResourceId;
    /** Declare a nonliving entity with native movement, collision and passenger slots. */
    prop(id: ResourceId, options: PropDefinition): ResourceId;
    /** Declare a throwable projectile with native collision and optional impact damage. */
    projectile(id: ResourceId, options: ProjectileDefinition): ResourceId;
    /** Register a reusable client renderer definition for the package's entity types. */
    entityRenderer(id: ResourceId, options: EntityRendererDefinition): ResourceId;
    /** Declare an item and return its namespaced registry ID. */
    item(id: ResourceId, options: ItemDefinition): ResourceId;
    /** Declare a persistent, synchronized item data component for JSON values. */
    component(id: ResourceId): ResourceId;
    /** Declare a DocumentItem component with a text codec and renderer. */
    documentComponent(id: ResourceId, options: DocumentComponentDefinition): ResourceId;
    /** Declare a native Minecraft or LDLib2 menu tree for this content package. */
    menu(id: ResourceId, definition: ScriptMenuDefinition): ResourceId;
    /** Declare a source, flowing fluid, liquid block and optional bucket. */
    fluid(id: ResourceId, options: FluidDefinition): ResourceId;
    creativeTab(id: ResourceId, options: CreativeTabDefinition): ResourceId;
    /** Declare a status effect and return its namespaced registry ID. */
    effect(id: ResourceId, options: EffectDefinition): ResourceId;
    /** Declare a persistent JSON-backed global device. */
    device(id: ResourceId, initialData: JsonValue): ResourceId;
    /** Declare one JSON-backed system per Create train. A zero interval disables tick events. */
    trainDevice(id: ResourceId, initialData: JsonValue, interval: number): ResourceId;
    /** Declare a JSON-valued device attribute. Unique attributes can identify a device. */
    deviceAttribute(id: ResourceId, options?: DeviceAttributeDefinition): ResourceId;
    /** Write a vanilla recipe into this content package's generated data pack. */
    recipe(id: ResourceId, definition: Record<string, JsonValue>): ResourceId;
    /** Write a shaped or shapeless recipe with optional item-specific remainders. */
    crafting(id: ResourceId, definition: ScriptCraftingDefinition): ResourceId;
    /** Write a vanilla loot table into this content package's generated data pack. */
    lootTable(id: ResourceId, definition: Record<string, JsonValue>): ResourceId;
    /** Write a tag for a registry such as minecraft:item or minecraft:block. */
    tag(registry: ResourceId, id: ResourceId, definition: Record<string, JsonValue>): ResourceId;
    /** Write an element to a vanilla minecraft:worldgen registry. */
    worldgen(registry: ResourceId, id: ResourceId, definition: Record<string, JsonValue>): ResourceId;
    /** Write a configured feature using bounded relative block placements. */
    blockFeature(id: ResourceId, definition: BlockFeatureDefinition): ResourceId;
    /** Write a NeoForge biome modifier, such as neoforge:add_features. */
    biomeModifier(id: ResourceId, definition: Record<string, JsonValue>): ResourceId;
    /** Write a vanilla level stem definition to the generated data pack. */
    dimension(id: ResourceId, definition: Record<string, JsonValue>): ResourceId;
    /** Declare a flat terrain generator with ordered, seeded feature stages. */
    terrainDimension(id: ResourceId, definition: ScriptTerrainDefinition): ResourceId;
    dimensionType(id: ResourceId, definition: Record<string, JsonValue>): ResourceId;
    /** Declare a native registry of static JSON records. Both sides load the installed content package. */
    registry(id: ResourceId, options: { readonly sync?: boolean }): ResourceId;
    /** Add a package-owned entry to one of its declared registries. */
    registryEntry(registry: ResourceId, id: ResourceId, value: JsonValue): ResourceId;
    /** Declare a reusable Brigadier grammar before referencing it from a command in this package. */
    commandArgument(id: ResourceId, definition: CustomCommandArgument): ResourceId;
    /** Declare a native Brigadier root. Bind its handlers in entry.server. */
    command(id: ResourceId, definition: NativeCommandDefinition): ResourceId;
}

export interface DeviceAttributeDefinition {
    readonly unique?: boolean;
    readonly indexable?: boolean;
    readonly persistent?: boolean;
}

export interface DeviceAttributeSnapshot {
    readonly type: ResourceId;
    readonly value: JsonValue;
}

export interface DeviceSnapshot {
    readonly id: Uuid;
    readonly type: ResourceId | null;
    readonly data: JsonValue | null;
    readonly dirty: boolean;
}

export interface DeviceBehaviorMap {
    load: DeviceSnapshot;
    create: DeviceSnapshot;
    change: DeviceSnapshot;
    remove: DeviceSnapshot;
    merge: DeviceSnapshot & { readonly source: DeviceSnapshot };
    attribute_add: DeviceSnapshot & { readonly attributeType: ResourceId | null; readonly attributeValue: JsonValue };
    attribute_remove: DeviceBehaviorMap["attribute_add"];
}

export interface ScriptDevice {
    id(): Uuid;
    get(done: Done<DeviceSnapshot>): void;
    /** Script-defined devices accept any JSON value and save it with their device data. */
    setData(value: JsonValue, done: Done<boolean>): void;
    attributes(done: Done<readonly DeviceAttributeSnapshot[]>): void;
    /** Returns whether a new attribute was added. A unique value assigned to another device is an error. */
    addAttribute(type: ResourceId, value: JsonValue, done: Done<boolean>): void;
    /** Returns whether the device had the specified attribute. */
    removeAttribute(type: ResourceId, value: JsonValue, done: Done<boolean>): void;
    /** Deletes a script-defined device and its saved data. Returns false if it is already absent. */
    remove(done: Done<boolean>): void;
    /** Merges the data and attributes of a same-type source. Target object fields take precedence. */
    merge(source: Uuid, done: Done<boolean>): void;
}

export interface ScriptDevices {
    /** Registered device type IDs available to the running server. */
    types(): readonly ResourceId[];
    get(id: Uuid): ScriptDevice;
    create(type: ResourceId, done: Done<ScriptDevice>): void;
    list(done: Done<readonly ScriptDevice[]>): void;
    /** Observe committed changes to a global device type registered by this package. */
    behavior<K extends keyof DeviceBehaviorMap>(type: ResourceId, hook: K,
        listener: Listener<{ readonly hook: K; readonly device: ScriptDevice; readonly snapshot: DeviceBehaviorMap[K] }>): Subscription;
    findByAttribute(type: ResourceId, value: JsonValue, done: Done<readonly ScriptDevice[]>): void;
    /** Reusable directed graph of devices, held for the current package session. */
    graph(id: string): ScriptDeviceGraph;
}

export interface DeviceGraphDefinition {
    readonly nodes: readonly Uuid[];
    readonly edges: readonly {
        readonly from: Uuid;
        readonly to: Uuid;
        /** Nonnegative edge weight. Defaults to 1. */
        readonly cost?: number;
    }[];
}

export interface DevicePath {
    readonly devices: readonly ScriptDevice[];
    readonly cost: number;
}

export interface DeviceTopology {
    readonly ordered: readonly ScriptDevice[];
    /** Devices with a cycle in their dependency chain. */
    readonly blocked: readonly ScriptDevice[];
}

export interface ScriptDeviceGraph {
    id(): string;
    /** Atomically replace the graph with up to 128 devices and 256 directed edges. */
    replace(definition: DeviceGraphDefinition, done: Done<boolean>): void;
    /** Find the least-cost directed path, including the source and destination. */
    path(from: Uuid, to: Uuid, done: Done<DevicePath | null>): void;
    topology(done: Done<DeviceTopology>): void;
}

export interface ScriptResources {
    /** Check a file relative to the package root. */
    exists(path: string): boolean;
    /** List the immediate child names of a package directory. */
    list(path: string): readonly string[];
    /** Read up to 1 MiB as UTF-8 text. */
    readText(path: string): string;
    /** Read up to 1 MiB and return its bytes as base64. */
    readBase64(path: string): string;
    /** Return the same writable, package-local workspace for this script session. */
    workspace(): ScriptResourceWorkspace;
    /** Mount the live workspace read-only in the host VFS and return its session-local path. */
    mountWorkspace(done: Done<string>): void;
    /** Unmount the workspace from the host VFS. A later mount uses the same path. */
    unmountWorkspace(done: Done<boolean>): void;
}

export interface ResourceWorkspaceStat {
    readonly kind: "file" | "directory" | "missing";
    readonly size: number;
    readonly modifiedAt: number;
}

export type ResourceWorkspaceEdit =
    | { readonly type: "write_text"; readonly path: string; readonly text: string }
    | { readonly type: "write_base64"; readonly path: string; readonly base64: string }
    | { readonly type: "mkdirs" | "delete"; readonly path: string }
    | { readonly type: "move"; readonly path: string; readonly target: string };

export interface ResourceWorkspaceChange {
    readonly kind: "created" | "modified" | "deleted" | "moved" | "batch";
    readonly path: string;
    readonly previousPath?: string;
    readonly stat?: ResourceWorkspaceStat;
}

export interface ResourceWorkspaceEvent {
    readonly generation: number;
    readonly origin: "internal_write" | "external_disk";
    readonly timestamp: number;
    readonly changes: readonly ResourceWorkspaceChange[];
}

export interface ScriptResourceWorkspace {
    stat(path: string): ResourceWorkspaceStat;
    list(path: string): readonly string[];
    readText(path: string, maximumBytes: number): string;
    readBase64(path: string, maximumBytes: number): string;
    writeText(path: string, text: string): void;
    delete(path: string): boolean;
    /** Apply up to 256 ordered edits atomically. Failed transactions roll back all edits. */
    transaction(edits: readonly ResourceWorkspaceEdit[]): ResourceWorkspaceEvent;
    /** Watch a directory or file prefix and return a package-local subscription token. */
    watch(path: string, listener: Listener<ResourceWorkspaceEvent>): Subscription;
    unwatch(token: Subscription): boolean;
}

export interface ResourceCatalogEntry {
    readonly uri: string;
    readonly path: string;
    readonly type: string;
    readonly subtype: string;
    readonly evidence: "magic" | "text_prefix" | "extension" | "declared" | "unknown";
    readonly size: number;
}

export interface ScriptResourceAccess {
    query(prefix: string, type: string, limit: number): readonly ResourceCatalogEntry[];
    readText(uri: string, maximumBytes: number): string;
    readBase64(uri: string, maximumBytes: number): string;
    workspaces(): readonly string[];
    workspace(id: string): ScriptResourceWorkspace;
    writeText(workspace: string, path: string, text: string): void;
    delete(workspace: string, path: string): boolean;
}

export interface HostInfo {
    readonly minecraft: string;
    readonly side: LogicalSide;
    readonly package: string;
    readonly staticContent: boolean;
    readonly dedicatedServer: boolean;
    readonly engine: string | null;
    readonly version: string | null;
}

export interface ScriptHost {
    info(): HostInfo;
    modVersion(modId: string): string | null;
    /** Read config/lattice/scripts/<package-name>.json, or package config.json. */
    config(): JsonValue | null;
    /** Merge top-level keys, persist the JSON object and return it. Changes emit package.config_changed. */
    updateConfig(patch: Readonly<Record<string, JsonValue>>): Readonly<Record<string, JsonValue>>;
    /** Read this installed package's loaded NeoForge TOML values. */
    nativeConfig(scope: NativeConfigScope, done: Done<NativeConfigValues>): void;
    /** Validate all changed fields, update the loaded NeoForge values and save the TOML file. */
    updateNativeConfig(scope: Exclude<NativeConfigScope, "startup">, patch: NativeConfigValues,
        done: Done<NativeConfigValues>): void;
}

export interface ScheduledTask {
    readonly id: number;
    readonly tick: number;
}

export interface ScriptTasks {
    /** Run once after this many host ticks. */
    after(ticks: number, done: Done<ScheduledTask>): number;
    /** Run on the package thread every N host ticks until cancelled. */
    every(ticks: number, listener: Listener<ScheduledTask>): number;
    cancel(id: number): boolean;
    /** Reusable handle for a revisioned workflow in world SavedData. */
    workflow(id: string): ScriptWorkflow;
}

export interface WorkflowSnapshot<State extends JsonValue = JsonValue> {
    readonly id: string;
    /** A positive, persisted revision. Use the value from the snapshot for subsequent writes. */
    readonly revision: number;
    readonly stage: string;
    /** Overworld game tick at which stage delivery begins, or null after finish. */
    readonly due: number | null;
    readonly state: State;
}

export interface ScriptWorkflow {
    id(): string;
    /** Returns the active stage, a retained completion, or null for an absent or evicted workflow. */
    get<State extends JsonValue = JsonValue>(done: Done<WorkflowSnapshot<State> | null>): void;
    /** Use 0 for an absent workflow or the current revision to advance or reopen a retained workflow. */
    transition(expectedRevision: number, stage: string, delay: number, state: JsonValue, done: Done<boolean>): void;
    /** Finishes the current active revision and releases its slot. Stale writes return false. */
    finish(expectedRevision: number, done: Done<boolean>): void;
    /** Replace this session's due listener. An unfinished stage may be delivered again after reload. */
    onDue<State extends JsonValue = JsonValue>(listener: Listener<WorkflowSnapshot<State>>): void;
    offDue(): boolean;
}

export interface LootContext {
    readonly tool?: ResourceId | "";
    readonly subject?: Uuid;
    readonly lastDamagePlayer?: Uuid;
    readonly attacker?: Uuid;
    readonly directAttacker?: Uuid;
    readonly damageType?: ResourceId;
    readonly explosionRadius?: number;
    readonly enchantmentLevel?: number;
    readonly enchantmentActive?: boolean;
    readonly luck?: number;
}

export interface ScriptGameplayData {
    /** Return the reusable handle for a script-declared native registry. Server side only. */
    registry(id: ResourceId): ScriptRegistry;
    /** Install a server-side drop rule. Rules apply in ascending priority order. */
    dropRule(options: DropRuleDefinition): number;
    removeDropRule(id: number): boolean;
    recipes(namespace: string, limit: number, done: Done<readonly ResourceId[]>): void;
    /** Returns decoded vanilla recipe JSON, or null when the ID is missing. */
    recipe(id: ResourceId, done: Done<JsonValue | null>): void;
    /** Match and assemble a native crafting recipe against a 1–3 by 1–3 grid, without consuming its inputs. */
    matchCrafting(dimension: ResourceId, width: number, height: number,
        slots: readonly (RecipeInputStack | null)[], done: Done<CraftingMatch | null>): void;
    /** Place a script block feature only when the origin and all placement targets are loaded. */
    placeBlockFeature(dimension: ResourceId, id: ResourceId, x: number, y: number, z: number, done: Done<boolean>): void;
    tag(registry: ResourceId, tag: ResourceId, limit: number, done: Done<readonly ResourceId[]>): void;
    lootTables(namespace: string, limit: number, done: Done<readonly ResourceId[]>): void;
    rollLoot(dimension: ResourceId, table: ResourceId, x: number, y: number, z: number,
        context: LootContext | ResourceId | "", done: Done<readonly ItemSnapshot[]>): void;
    entries(registry: ResourceId, namespace: string, limit: number, done: Done<readonly ResourceId[]>): void;
}

export interface ScriptRegistry {
    id(): ResourceId;
    /** List entry IDs in registry ID order, optionally filtered by namespace. */
    entries(namespace: string, limit: number, done: Done<readonly ResourceId[]>): void;
    entry(id: ResourceId): ScriptRegistryEntry;
}

export interface ScriptRegistryEntry {
    id(): ResourceId;
    registry(): ScriptRegistry;
    get<Value extends JsonValue = JsonValue>(done: Done<Value | null>): void;
}

export interface ScriptCraftingDefinition {
    /** One native shaped or shapeless recipe body, including its result and ingredients. */
    readonly recipe: { readonly shaped: Record<string, JsonValue>; readonly shapeless?: never }
        | { readonly shaped?: never; readonly shapeless: Record<string, JsonValue> };
    /** Return a fresh copy of the given stack in each matching input slot. */
    readonly remainders?: readonly { readonly ingredient: ResourceId; readonly stack: Record<string, JsonValue> }[];
}

export interface ScriptTerrainDefinition {
    readonly type: ResourceId;
    /** Vanilla flat generator settings, including biome and layers. */
    readonly settings: Record<string, JsonValue>;
    readonly stages?: readonly ScriptTerrainStage[];
}

export interface ScriptTerrainStage {
    readonly phase: "before_features" | "after_features";
    readonly feature: ResourceId;
    /** Chunk-local coordinates. x and z default to 8. y is relative to the minimum build height and defaults to 0. */
    readonly x?: number;
    readonly y?: number;
    readonly z?: number;
    /** Reciprocal probability in [1, 4096], with 1 placing the feature in every chunk. */
    readonly chance?: number;
}

export interface RecipeInputStack {
    readonly id: ResourceId;
    readonly count?: number;
    readonly components?: Readonly<Record<ResourceId, JsonValue>>;
}

export interface CraftingMatch {
    readonly id: ResourceId;
    readonly result: ItemSnapshot;
    /** Container items left behind, in the same row order as the input grid. */
    readonly remaining: readonly ItemSnapshot[];
}

export interface BlockFeatureDefinition {
    /** One to 96 placements, evaluated in declaration order. */
    readonly placements: readonly {
        /** Relative coordinates, each in [-16, 16]. */
        readonly offset: readonly [x: number, y: number, z: number];
        readonly state: { readonly Name: ResourceId; readonly Properties?: Readonly<Record<string, string>> };
        /** Optional native Minecraft worldgen block predicate JSON. */
        readonly when?: Readonly<Record<string, JsonValue>>;
    }[];
}

export interface DropStack {
    readonly id: ResourceId;
    readonly count?: number;
}

export type DropRuleDefinition = {
    readonly id: ResourceId;
    readonly dimension?: ResourceId;
    readonly priority?: number;
    readonly remove?: readonly ResourceId[];
    readonly replace?: Readonly<Record<ResourceId, DropStack>>;
    readonly add?: readonly DropStack[];
} & (
    | { readonly source: "block"; readonly experience?: number }
    | { readonly source: "entity"; readonly experience?: never }
);

export interface StructureSnapshot {
    readonly id: ResourceId;
    readonly size: readonly [x: number, y: number, z: number];
    readonly author: string;
}

export interface StructureStartSnapshot {
    readonly id: ResourceId;
    readonly min: readonly [x: number, y: number, z: number];
    readonly max: readonly [x: number, y: number, z: number];
    readonly pieces: number;
}

export type StructureRotation = "none" | "clockwise_90" | "clockwise_180" | "counterclockwise_90";

export interface ScriptStructures {
    list(namespace: string, limit: number, done: Done<readonly ResourceId[]>): void;
    info(id: ResourceId, done: Done<StructureSnapshot | null>): void;
    starts(dimension: ResourceId, chunkX: number, chunkZ: number, done: Done<readonly StructureStartSnapshot[]>): void;
    place(dimension: ResourceId, id: ResourceId, x: number, y: number, z: number,
        rotation: StructureRotation, entities: boolean, done: Done<boolean>): void;
    /** Save a loaded, bounded region into the installed package's generated structures directory. */
    save(dimension: ResourceId, id: ResourceId, x: number, y: number, z: number, endX: number, endY: number,
        endZ: number, entities: boolean, done: Done<boolean>): void;
}

export interface SceneTransform {
    readonly x?: number;
    readonly y?: number;
    readonly z?: number;
    readonly rotateX?: number;
    readonly rotateY?: number;
    readonly rotateZ?: number;
    readonly scale?: number;
}

export interface WorldLightDefinition {
    readonly type?: "point" | "area" | "volumetric" | "spot";
    /** Fully lit spot half-angle in degrees, default 15. */
    readonly innerAngle?: number;
    /** Spot cutoff half-angle in degrees, default 25. */
    readonly outerAngle?: number;
    /** Spot aperture radius at the lamp in blocks, default 0 (point apex). */
    readonly baseRadius?: number;
    /** Emit surface diffuse lighting for this light, default true. */
    readonly surfaceLighting?: boolean;
    readonly x?: number;
    readonly y?: number;
    readonly z?: number;
    readonly width?: number;
    readonly height?: number;
    readonly yaw?: number;
    readonly pitch?: number;
    readonly twoSided?: boolean;
    readonly density?: number;
    readonly anisotropy?: number;
    readonly range?: number;
    readonly intensity?: number;
    readonly color?: number;
    readonly temperature?: number;
}

/** Static UML pose using the same channels and coordinates as FSM state resources. */
export interface ScenePoseDefinition {
    readonly morphs?: Readonly<Record<string, number>>;
    readonly bones?: readonly {
        readonly name: string;
        readonly mode?: "replace" | "multiply" | "add";
        readonly transform: {
            readonly translate?: readonly [number, number, number];
            /** Rotation in degrees around X, Y and Z. */
            readonly rotate?: readonly [number, number, number];
            readonly scale?: readonly [number, number, number];
        };
    }[];
    readonly frames?: readonly { readonly material: string; readonly frame: number }[];
    readonly ik_enabled?: Readonly<Record<string, boolean>>;
    readonly bone_visibility?: Readonly<Record<string, boolean>>;
}

export interface SceneAnimationSnapshot {
    readonly clips: readonly string[];
    readonly clip: string | null;
    /** Logical playback time in seconds. */
    readonly time: number;
    readonly playing: boolean;
}

export interface SceneWeatherFilterDefinition {
    readonly x?: number;
    readonly y?: number;
    readonly z?: number;
    readonly sizeX?: number;
    readonly sizeY?: number;
    readonly sizeZ?: number;
    readonly yaw?: number;
    readonly pitch?: number;
    readonly roll?: number;
    /** Fraction of precipitation filtered out, from 0 to 1. */
    readonly strength?: number;
    /** Fraction of the volume softened at the boundary, from 0 to 0.49. */
    readonly feather?: number;
}

export interface ScenePickSnapshot {
    readonly id: ResourceId;
    /** Source-local block coordinates. */
    readonly block: readonly [number, number, number];
    /** Absolute world hit point. */
    readonly point: readonly [number, number, number];
    readonly face: BlockFace;
}

export interface ScriptSceneNode {
    /** Resolve the current absolute position, including parent and host transforms. */
    worldPosition(done: Done<readonly [x: number, y: number, z: number] | null>): void;
    get(done: Done<Readonly<Record<string, JsonValue>>>): void;
    transform(definition: SceneTransform, done: Done<boolean>): void;
    visible(value: boolean, done: Done<boolean>): void;
    group(done: Done<ScriptSceneNode>): void;
    model(resource: ResourceId, member: string, done: Done<ScriptSceneNode>): void;
    structure(resource: ResourceId, done: Done<ScriptSceneNode>): void;
    capture(x: number, y: number, z: number, endX: number, endY: number, endZ: number,
        done: Done<ScriptSceneNode>): void;
    light(definition: WorldLightDefinition, done: Done<ScriptSceneNode>): void;
    lightSettings(definition: WorldLightDefinition, done: Done<boolean>): void;
    weatherFilter(definition: SceneWeatherFilterDefinition, done: Done<ScriptSceneNode>): void;
    weatherSettings(definition: SceneWeatherFilterDefinition, done: Done<boolean>): void;
    /** Find the nearest pickable structure block using an absolute world ray. */
    pick(x: number, y: number, z: number, endX: number, endY: number, endZ: number,
        done: Done<ScenePickSnapshot | null>): void;
    boneVisible(bone: string, visible: boolean, done: Done<boolean>): void;
    /** Apply a static pose to this UML model node. */
    pose(definition: ScenePoseDefinition, done: Done<boolean>): void;
    animation(done: Done<SceneAnimationSnapshot>): void;
    /** Start a named clip. Unknown clip names resolve to false. */
    playClip(name: string, loop: boolean, done: Done<boolean>): void;
    pauseClip(done: Done<boolean>): void;
    resumeClip(done: Done<boolean>): void;
    seekClip(seconds: number, done: Done<boolean>): void;
    clipSpeed(factor: number, done: Done<boolean>): void;
    /** Reset the direct pose driver to the model's resting pose. */
    stopPose(done: Done<boolean>): void;
    layers(axis: "x" | "y" | "z", first: number, last: number, spacing: number, panel: boolean,
        done: Done<boolean>): void;
    remove(done: Done<boolean>): void;
}

export interface ScriptScenes {
    /** Client only. Open a scene in the current world. */
    open(x: number, y: number, z: number, done: Done<ScriptSceneNode>): void;
    /** Attach to a client-visible entity. Offsets use the entity's local axes. */
    followEntity(entity: Uuid, x: number, y: number, z: number, done: Done<ScriptSceneNode>): void;
    /** Attach to the pose of a physics body in this package. */
    followBody(body: ScriptRigidBody, x: number, y: number, z: number, done: Done<ScriptSceneNode>): void;
    /** Attach to a tracked Create contraption using its interpolated native transform. */
    followContraption(entity: Uuid, x: number, y: number, z: number, done: Done<ScriptSceneNode>): void;
}

export interface PhysicsWorldDefinition {
    readonly hertz?: number;
    readonly substeps?: number;
    readonly terrain?: boolean;
}

export interface RigidBodyDefinition {
    readonly shape?: "box" | "sphere" | "capsule";
    readonly mass?: number;
    readonly radius?: number;
    readonly height?: number;
    readonly halfX?: number;
    readonly halfY?: number;
    readonly halfZ?: number;
    readonly x?: number;
    readonly y?: number;
    readonly z?: number;
    readonly friction?: number;
    readonly restitution?: number;
}

export interface PhysicsHit {
    readonly position: readonly [x: number, y: number, z: number];
    readonly distance: number;
    readonly body: ScriptRigidBody | null;
}

export interface PhysicsCharacterDefinition {
    readonly x?: number;
    readonly y?: number;
    readonly z?: number;
    /** Capsule radius in blocks. Defaults to 0.35. */
    readonly radius?: number;
    /** Total height including both caps. Defaults to 1.8. */
    readonly height?: number;
    /** Maximum support-surface slope in degrees, measured from horizontal. Defaults to 50. */
    readonly groundAngle?: number;
}

export interface PhysicsCharacterState {
    readonly position: readonly [x: number, y: number, z: number];
    readonly grounded: boolean;
}

export interface PhysicsCharacterMotion extends PhysicsCharacterState {
    readonly moved: readonly [dx: number, dy: number, dz: number];
}

export interface ScriptPhysicsCharacter {
    get(done: Done<PhysicsCharacterState>): void;
    /** Sweep and slide against native geometry. The displacement vector can be up to eight blocks long. */
    move(dx: number, dy: number, dz: number, done: Done<PhysicsCharacterMotion>): void;
    /** Set the feet position directly. The next move computes grounding again. */
    teleport(x: number, y: number, z: number, done: Done<boolean>): void;
    remove(done: Done<boolean>): void;
}

export interface ScriptPhysicsWorld {
    dimension(): ResourceId;
    body(definition: RigidBodyDefinition, done: Done<ScriptRigidBody>): void;
    /** Create an upright Box3D capsule controller owned by this physics world. */
    character(definition: PhysicsCharacterDefinition, done: Done<ScriptPhysicsCharacter>): void;
    ground(y: number, done: Done<boolean>): void;
    step(seconds: number, done: Done<number>): void;
    gravity(x: number, y: number, z: number, done: Done<boolean>): void;
    raycast(x: number, y: number, z: number, dx: number, dy: number, dz: number, distance: number,
        done: Done<PhysicsHit | null>): void;
    distanceJoint(a: ScriptRigidBody, b: ScriptRigidBody, length: number, done: Done<ScriptDistanceJoint>): void;
    remove(done: Done<boolean>): void;
}

export interface ScriptRigidBody {
    get(done: Done<Readonly<Record<string, JsonValue>>>): void;
    position(x: number, y: number, z: number, done: Done<boolean>): void;
    velocity(x: number, y: number, z: number, done: Done<boolean>): void;
    impulse(x: number, y: number, z: number, done: Done<boolean>): void;
    force(x: number, y: number, z: number, done: Done<boolean>): void;
    contacts(done: Done<readonly Readonly<Record<string, JsonValue>>[]>): void;
    /** Server only. Drive a loaded, unmounted non-player entity from this simulation's position. */
    driveEntity(entity: Uuid, done: Done<boolean>): void;
    releaseEntity(done: Done<boolean>): void;
    remove(done: Done<boolean>): void;
}

export interface ScriptDistanceJoint {
    length(value: number, done: Done<boolean>): void;
    remove(done: Done<boolean>): void;
}

export interface ScriptPhysics {
    available(done: Done<boolean>): void;
    open(dimension: ResourceId, definition: PhysicsWorldDefinition, done: Done<ScriptPhysicsWorld>): void;
}

export interface CameraPoseDefinition {
    readonly x?: number;
    readonly y?: number;
    readonly z?: number;
    readonly yaw?: number;
    readonly pitch?: number;
    readonly roll?: number;
}

export interface CameraProjectionDefinition {
    readonly fov?: number;
    readonly width?: number;
    readonly height?: number;
}

export interface CameraRenderSettingsDefinition {
    readonly quality?: "fast" | "fancy";
    readonly distance?: number;
    readonly mipmaps?: number;
    readonly ambientOcclusion?: boolean;
}

export interface CameraBounds {
    readonly min: readonly [number, number, number];
    readonly max: readonly [number, number, number];
}

export type CameraBlockProperty = string | number | boolean;

export interface CameraBlockMatch {
    readonly id?: ResourceId;
    readonly tag?: ResourceId;
    readonly state?: Readonly<Record<string, CameraBlockProperty | {
        readonly min?: CameraBlockProperty;
        readonly max?: CameraBlockProperty;
    }>>;
}

export interface CameraFilterDefinition {
    readonly preset?: "all" | "godview";
    readonly blocks?: boolean | {
        readonly bounds?: CameraBounds;
        readonly include?: readonly CameraBlockMatch[];
        readonly exclude?: readonly CameraBlockMatch[];
    };
    readonly entities?: boolean | CameraBounds;
    readonly particles?: boolean | CameraBounds;
}

export interface DetachedCameraDefinition extends CameraProjectionDefinition, CameraRenderSettingsDefinition {
    readonly filter?: CameraFilterDefinition;
}

export interface CameraDefinition extends CameraPoseDefinition, DetachedCameraDefinition {}

export type CameraEasing = "linear" | "ease_in_quad" | "ease_out_quad" | "ease_in_out_quad"
    | "ease_in_cubic" | "ease_out_cubic" | "ease_in_out_cubic" | "ease_in_sine" | "ease_out_sine" | "ease_in_out_sine"
    | "back" | "elastic" | "bounce";

export interface CameraAnimationDefinition {
    readonly id: ResourceId;
    readonly duration_seconds: number;
    readonly tracks: readonly {
        readonly channel: "x" | "y" | "z" | "yaw" | "pitch" | "roll" | "zoom";
        readonly keyframes: readonly { readonly time: number; readonly value: number; readonly easing?: CameraEasing }[];
    }[];
}

export interface CameraFrame {
    readonly width: number;
    readonly height: number;
    readonly frame: number;
    /** Row-major, 8-bit RGBA pixels encoded as base64. */
    readonly rgbaBase64: string;
}

export interface ScriptFrameSubscription {
    /** Stop delivering frames and release the listener. */
    remove(done: Done<boolean>): void;
}

/** Fractional window coordinates, measured from the top left. */
export interface CameraViewportLayout {
    readonly x?: number;
    readonly y?: number;
    readonly width?: number;
    readonly height?: number;
    readonly order?: number;
}

export interface ScriptViewport {
    get(done: Done<Required<CameraViewportLayout> & { readonly camera: string; readonly closed: boolean }>): void;
    layout(definition: CameraViewportLayout, done: Done<boolean>): void;
    remove(done: Done<boolean>): void;
}

export interface ScriptCameraWindow {
    /** Framebuffer size in physical pixels and total presented frames. */
    get(done: Done<{ readonly camera: string; readonly width: number; readonly height: number;
        readonly frames: number; readonly closed: boolean }>): void;
    resize(width: number, height: number, done: Done<boolean>): void;
    remove(done: Done<boolean>): void;
}

export interface CameraSnapshot {
    readonly id: string;
    readonly type: "player" | "free" | "fixed";
    readonly state: "ready" | "paused" | "failed" | "closed";
    readonly frame: number;
    readonly failure: string | null;
    readonly pose: {
        readonly position: readonly [number, number, number];
        readonly yaw: number;
        readonly pitch: number;
        readonly roll: number;
        readonly fov: number;
        readonly width: number;
        readonly height: number;
    } | null;
}

export interface ScriptCamera {
    id(): string;
    get(done: Done<CameraSnapshot>): void;
    move(x: number, y: number, z: number, done: Done<boolean>): void;
    rotate(yaw: number, pitch: number, roll: number, done: Done<boolean>): void;
    projection(definition: CameraProjectionDefinition, done: Done<boolean>): void;
    offsets(definition: CameraPoseDefinition & { readonly followRotation?: boolean }, done: Done<boolean>): void;
    renderSettings(definition: CameraRenderSettingsDefinition, done: Done<boolean>): void;
    /** Replaces the filter on a free or following camera. An empty definition restores full visibility. */
    filter(definition: CameraFilterDefinition, done: Done<boolean>): void;
    /** Free camera only. Play tracks through the native camera animation clock. */
    playAnimation(definition: CameraAnimationDefinition, loop: boolean, done: Done<boolean>): void;
    animation(done: Done<{ readonly clip: ResourceId | null; readonly time: number; readonly playing: boolean }>): void;
    pauseAnimation(done: Done<boolean>): void;
    resumeAnimation(done: Done<boolean>): void;
    seekAnimation(seconds: number, done: Done<boolean>): void;
    stopAnimation(done: Done<boolean>): void;
    paused(value: boolean, done: Done<boolean>): void;
    /** Read the next camera frame once, independently of the subscription budget. */
    capture(done: Done<CameraFrame>): void;
    /**
     * Make every nth rendered frame eligible for sampling. The client shares a rolling budget of
     * 4,194,304 pixels per second across all cameras and packages. An eligible camera can share
     * its snapshot with all due listeners. Busy listeners and over-budget samples are skipped.
     */
    watchFrames(interval: number, listener: (frame: CameraFrame) => void, done: Done<ScriptFrameSubscription>): void;
    /** Place an offscreen camera in the HUD using its GPU output. */
    viewport(layout: CameraViewportLayout, done: Done<ScriptViewport>): void;
    /** Route completed GPU frames into a native window. Window size is in logical pixels. */
    window(options: { readonly title?: string; readonly width?: number; readonly height?: number;
        /** A successful exclusive output to the player view suppresses presentation to the main window. */
        readonly mode?: "mirror" | "offscreen_only" },
        done: Done<ScriptCameraWindow>): void;
    remove(done: Done<boolean>): void;
}

export interface ScriptCameras {
    /** Reuse the package's player camera while it is open. */
    player(done: Done<ScriptCamera>): void;
    free(definition: CameraDefinition, done: Done<ScriptCamera>): void;
    follow(entity: Uuid, definition: DetachedCameraDefinition, done: Done<ScriptCamera>): void;
}

export interface BlackHoleDefinition {
    readonly x: number;
    readonly y: number;
    readonly z: number;
    readonly radius?: number;
    readonly influence?: number;
    readonly distortion?: number;
    readonly glow?: number;
    readonly depthTest?: boolean;
}

export interface BillboardDefinition {
    /** Full texture resource path, including textures/ and the image extension. */
    readonly texture: ResourceId;
    readonly x?: number;
    readonly y?: number;
    readonly z?: number;
    /** World units per game tick. */
    readonly vx?: number;
    readonly vy?: number;
    readonly vz?: number;
    /** Client game ticks, 1–72000. Defaults to 20. */
    readonly lifetime?: number;
    readonly size?: number;
    readonly endSize?: number;
    /** Unsigned 0xRRGGBB. Defaults to white. */
    readonly color?: number;
    readonly endColor?: number;
    readonly alpha?: number;
    readonly endAlpha?: number;
    /** Downward acceleration in world units per tick squared. */
    readonly gravity?: number;
    /** Velocity retained each tick, from 0 to 1. */
    readonly drag?: number;
    /** Initial angle in radians. */
    readonly rotation?: number;
    /** Radians per game tick. */
    readonly spin?: number;
    readonly blend?: "translucent" | "additive";
}

export interface RenderEffectSnapshot {
    readonly type: string;
    readonly closed: boolean;
    readonly position: readonly [x: number, y: number, z: number];
}

export interface BlackHoleSnapshot extends RenderEffectSnapshot {
    readonly type: "black_hole";
    readonly radius: number;
}

export interface BillboardSnapshot extends RenderEffectSnapshot {
    readonly type: "billboard";
    readonly age: number;
    readonly lifetime: number;
    readonly texture: ResourceId;
}

export interface ScriptRenderEffect<Snapshot extends RenderEffectSnapshot = RenderEffectSnapshot> {
    get(done: Done<Snapshot>): void;
    move(x: number, y: number, z: number, done: Done<boolean>): void;
    remove(done: Done<boolean>): void;
}

export type ShaderUniformValue = number | boolean | readonly number[];

export type ShaderUniform = { readonly name: string; readonly min?: number; readonly max?: number } & (
    | { readonly type?: "float" | "integer"; readonly value: number }
    | { readonly type: "boolean"; readonly value: boolean }
    | { readonly type: "vec2"; readonly value: readonly [number, number] }
    | { readonly type: "vec3" | "color_rgb"; readonly value: readonly [number, number, number] }
    | { readonly type: "vec4" | "color_rgba" | "mat2"; readonly value: readonly [number, number, number, number] }
    | { readonly type: "mat3" | "mat4"; readonly value: readonly number[] }
);

export interface PostProcessShaderBindings {
    /** Bind a texture from the active resource packs to a shader sampler. */
    readonly textures?: readonly { readonly sampler: string; readonly texture: ResourceId }[];
    /** Bind an RGBA32F buffer created by Game.rendering().buffer() to a samplerBuffer uniform. */
    readonly buffers?: readonly { readonly sampler: string; readonly buffer: ResourceId }[];
    /** Expose and validate existing uniforms before the shader is marked ready. */
    readonly uniforms?: readonly ShaderUniform[];
}

export interface PostProcessPass extends PostProcessShaderBindings {
    /** Shader definition under assets/<namespace>/shaders/core, without the .json suffix. */
    readonly shader: ResourceId;
    readonly colorSampler?: string;
    readonly depthSampler?: string;
    readonly scale?: number;
}

export interface PostProcessDefinition {
    readonly passes: readonly PostProcessPass[];
    readonly priority?: number;
    readonly view?: string;
}

export interface PostProcessGraphDefinition {
    readonly targets?: readonly { readonly id: string; readonly scale?: number; readonly depth?: boolean }[];
    /** Up to 12 target and external texture inputs per shader pass. Referenced buffers must already exist. */
    readonly passes: readonly ({ readonly to: string } & (
        | { readonly copy: string; readonly copyDepth?: boolean }
        | ({ readonly shader: ResourceId; readonly inputs?: readonly {
            readonly target: string; readonly sampler: string; readonly depth?: boolean;
        }[] } & PostProcessShaderBindings)
    ))[];
    readonly priority?: number;
    readonly view?: string;
}

export interface RenderPipelineSnapshot {
    readonly enabled: boolean;
    readonly ready: boolean;
    readonly closed: boolean;
    readonly frames: number;
    readonly shaders: readonly {
        readonly state: string;
        readonly generation: number;
        readonly error: string | null;
    }[];
}

export interface ScriptRenderPipeline<Snapshot extends RenderPipelineSnapshot = RenderPipelineSnapshot> {
    get(done: Done<Snapshot>): void;
    enabled(enabled: boolean, done: Done<boolean>): void;
    remove(done: Done<boolean>): void;
}

export interface ScriptPostProcessPipeline extends ScriptRenderPipeline {
    /** Changes a declared uniform by pass output. A linear chain writes pass_0, pass_1, ..., then main. */
    setUniform(output: string, name: string, value: ShaderUniformValue, done: Done<boolean>): void;
    /** Read the current components of an exposed shader uniform. */
    uniform(output: string, name: string, done: Done<readonly number[]>): void;
}

export interface ScriptGpuBufferSnapshot {
    readonly id: ResourceId;
    readonly floatCount: number;
    readonly vec4Count: number;
    readonly closed: boolean;
}

/** Package-owned RGBA32F texture buffer used by resource-backed shaders. */
export interface ScriptGpuBuffer {
    id(): ResourceId;
    get(done: Done<ScriptGpuBufferSnapshot>): void;
    /** Replace the whole buffer using the same number of floats as its initial data. */
    set(values: readonly number[], done: Done<boolean>): void;
    /** Update complete vec4 texels at the zero-based texel offset. */
    setRange(vec4Offset: number, values: readonly number[], done: Done<boolean>): void;
    remove(done: Done<boolean>): void;
}

/** World-space position and unsigned 0xAARRGGBB color. */
export type WorldMeshVertex = readonly [x: number, y: number, z: number, argb: number];
export type TexturedWorldMeshVertex = readonly [...WorldMeshVertex, u: number, v: number];

export interface WorldMeshOptions {
    /** Defaults to "after_particles". */
    readonly phase?: "after_sky" | "after_solid_blocks" | "after_cutout_mipped_blocks" | "after_cutout_blocks"
        | "after_entities" | "after_block_entities" | "after_translucent_blocks" | "after_tripwire_blocks"
        | "after_particles" | "after_weather" | "after_level";
    readonly primitive?: "triangles" | "quads" | "debug_lines";
    readonly blend?: "none" | "translucent" | "additive";
    readonly depthTest?: boolean;
    readonly depthWrite?: boolean;
    readonly cull?: boolean;
    readonly priority?: number;
    /** Camera ID. Omit this to draw in all views. */
    readonly view?: string;
    /** Resource-backed core shader. The vertex layout follows the presence of a texture. */
    readonly shader?: ResourceId;
}

export interface ScriptWorldMesh<Vertex extends WorldMeshVertex | TexturedWorldMeshVertex>
    extends ScriptRenderPipeline<RenderPipelineSnapshot & { readonly vertexCount: number }> {
    /** Replace the full geometry, in complete primitives, with at most 2048 vertices. */
    vertices(vertices: readonly Vertex[], done: Done<boolean>): void;
}

export interface ScriptRendering {
    /** Client only. Install a resource-backed chain of fullscreen passes. */
    postProcess(name: string, definition: PostProcessDefinition, done: Done<ScriptPostProcessPipeline>): void;
    /** Client only. Install a graph of render-target copies and resource-backed shader passes. */
    postProcessGraph(name: string, definition: PostProcessGraphDefinition, done: Done<ScriptPostProcessPipeline>): void;
    /** Client only. Allocate 1–16384 complete vec4 texture-buffer values. */
    buffer(name: string, values: readonly number[], done: Done<ScriptGpuBuffer>): void;
    /** Client only. Draw world-space geometry at a native world render phase. */
    worldMesh(name: string, definition: WorldMeshOptions & {
        readonly texture?: never;
        readonly vertices: readonly WorldMeshVertex[];
    }, done: Done<ScriptWorldMesh<WorldMeshVertex>>): void;
    /** Client only. Supply UV coordinates for every vertex of a textured mesh. */
    worldMesh(name: string, definition: WorldMeshOptions & {
        readonly texture: ResourceId;
        readonly vertices: readonly TexturedWorldMeshVertex[];
    }, done: Done<ScriptWorldMesh<TexturedWorldMeshVertex>>): void;
    /** Client only. Register a black-hole post-process effect. */
    blackHole(definition: BlackHoleDefinition, done: Done<ScriptRenderEffect<BlackHoleSnapshot>>): void;
    /** Client only. Spawn a managed camera-facing particle using a resource-pack texture. */
    billboard(definition: BillboardDefinition, done: Done<ScriptRenderEffect<BillboardSnapshot>>): void;
    particles(dimension: ResourceId, x: number, y: number, z: number, particle: Record<string, JsonValue>,
        count: number, spread: number, speed: number, done: Done<number>): void;
}

export interface ScriptOverlay {
    prompt(x: number, y: number, z: number, key: string, label: string, done: Done<boolean>): void;
    track(title: string, artist: string, album: string, duration: number, done: Done<boolean>): void;
    progress(seconds: number, visible: boolean, done: Done<boolean>): void;
    fadeFromBlack(seconds: number, done: Done<boolean>): void;
    remove(done: Done<boolean>): void;
}

export type LocalFormResult<Fields extends readonly FormField[] = readonly FormField[]> =
    | { readonly status: "submitted"; readonly values: FormValues<Fields> }
    | { readonly status: "cancelled"; readonly values?: never };

export interface ScriptUi {
    /** Client only. Open a form without a server round trip. */
    form<const Fields extends readonly FormField[]>(definition: FormDefinition<Fields>, done: Done<LocalFormResult<Fields>>): void;
    /** Client only. Prefill saved fields and persist submitted values in the package configuration. */
    configuration<const Fields extends readonly FormField[]>(definition: FormDefinition<Fields>,
        done: Done<LocalFormResult<Fields>>): void;
    overlay(done: Done<ScriptOverlay>): void;
    /** Client only. Install a scripted screen, HUD panel or interactive world panel. */
    panel<Mode extends PanelMode = "screen">(name: ResourceId,
        definition: { readonly mode?: Mode } & ScriptPanelDefinition<Mode>,
        done: Done<ScriptPanel<Mode>>): void;
}

type ScriptPanelDisplay =
    | { readonly type: "text"; readonly text: string }
    /** Display a value from 0 to 1. Supply an ID to update an existing bar. */
    | { readonly type: "progress"; readonly id?: string; readonly value?: number;
        readonly width?: number; readonly height?: number }
    /** Render a resource-pack texture. Width and height default to 16 GUI pixels. */
    | { readonly type: "image"; readonly texture: ResourceId; readonly width?: number; readonly height?: number }
    /** Display a registered item's icon. Width and height default to 16 GUI pixels. */
    | { readonly type: "item"; readonly id: ResourceId; readonly width?: number; readonly height?: number }
    | { readonly type: "spacer"; readonly width?: number; readonly height?: number };

type MenuControlOptions = {
    /** Unique within the menu or panel. */
    readonly id: string;
    readonly label?: string;
    /** Width in GUI pixels. Defaults to 120. */
    readonly width?: number;
};

export type ScriptInputControl = MenuControlOptions & (
    /** Single line of text. Defaults to 256 characters, up to 1024. */
    | { readonly type: "text_field"; readonly value?: string; readonly maxLength?: number }
    | { readonly type: "toggle"; readonly value?: boolean }
    /** Bounds default to 0 and 1. Step defaults to one hundredth of the range. */
    | { readonly type: "slider"; readonly value?: number; readonly min?: number; readonly max?: number; readonly step?: number }
    /** One to 64 distinct choices. The first is selected by default. */
    | { readonly type: "choice"; readonly value?: string; readonly options: readonly string[] }
);

type ScriptMenuControl = ScriptPanelDisplay | ScriptInputControl
    | { readonly type: "button"; readonly id: string; readonly label?: string };

export type PanelMode = "screen" | "hud" | "world";

export type ScriptPanelNode<Mode extends PanelMode> =
    | (Mode extends "hud" ? ScriptPanelDisplay : ScriptMenuControl)
    | { readonly type: "row" | "column"; readonly children: readonly ScriptPanelNode<Mode>[] };

export interface WorldPanelPlacement {
    /** World position of the center of the panel. */
    readonly x?: number;
    readonly y?: number;
    readonly z?: number;
    /** Y-X-Z Euler rotation in degrees. */
    readonly yaw?: number;
    readonly pitch?: number;
    readonly roll?: number;
    /** Blocks per GUI pixel. Defaults to 0.01. */
    readonly scale?: number;
}

export type ScriptPanelDefinition<Mode extends PanelMode = PanelMode> = Mode extends PanelMode ? {
    readonly title?: string;
    readonly width?: number;
    readonly children: readonly ScriptPanelNode<Mode>[];
} & (Mode extends "world" ? WorldPanelPlacement & { readonly mode: "world" }
    : Mode extends "hud" ? { readonly mode: "hud"; readonly left?: number; readonly top?: number }
        : { readonly mode?: "screen" }) : never;

export interface ScriptPanel<Mode extends PanelMode = PanelMode> {
    id(): ResourceId;
    get(done: Done<{ readonly id: ResourceId; readonly mode: Mode; readonly closed: boolean }>): void;
    setProgress(id: string, value: number, done: Done<boolean>): void;
    readonly placement: Mode extends "world" ? (definition: WorldPanelPlacement, done: Done<boolean>) => void : never;
    /** Open the world's free-pointer UI while no screen is active. */
    readonly openPointer: Mode extends "world" ? (done: Done<boolean>) => void : never;
    remove(done: Done<boolean>): void;
}

export type ScriptComposeMenuNode = ScriptMenuControl
    | { readonly type: "row" | "column"; readonly children: readonly ScriptComposeMenuNode[] };

type ScriptMenuSlot<Backend extends "vanilla" | "ldlib"> = {
    readonly type: "player_slot" | "storage_slot";
    /** Player inventory slots 0–35 or container storage slots 0–53. */
    readonly index: number;
} & (Backend extends "vanilla"
    /** Optional paired coordinates of the upper-left corner, relative to the menu. */
    ? { readonly x: number; readonly y: number } | { readonly x?: never; readonly y?: never }
    : { readonly x?: never; readonly y?: never });

export type ScriptMenuNode<Backend extends "vanilla" | "ldlib" = "vanilla" | "ldlib"> =
    | ScriptMenuControl
    | { readonly type: "row" | "column"; readonly children: readonly ScriptMenuNode<Backend>[] }
    | ScriptMenuSlot<Backend>
    | (Backend extends "ldlib" ? { readonly type: "compose"; readonly children: readonly ScriptComposeMenuNode[] } : never);

export type ScriptMenuDefinition = {
    readonly title?: string;
    /** Layout width in GUI pixels, between 60 and 320. Defaults to 176. */
    readonly width?: number;
} & (
    | { readonly backend: "vanilla"; readonly children: readonly ScriptMenuNode<"vanilla">[] }
    /** Requires LDLib2. The default backend. */
    | { readonly backend?: "ldlib"; readonly children: readonly ScriptMenuNode<"ldlib">[] }
);

export interface MenuAction {
    readonly id: ResourceId;
    readonly player: Uuid;
    readonly action: string;
    readonly menu: number;
}

export interface UiInput {
    readonly id: ResourceId;
    readonly control: string;
    /** Text and choice values are strings, toggles are booleans, and sliders are numbers. */
    readonly value: string | boolean | number;
}

export interface MenuInput extends UiInput {
    readonly player: Uuid;
    readonly menu: number;
}

export interface ScriptMenu {
    id(): ResourceId;
    /** Returns the native window ID, or null if the host declined to open the menu. */
    open(player: Uuid, done: Done<number | null>): void;
    /** Bind storage slots to an unsided, accessible native block container. */
    open(player: Uuid, storage: ScriptInventory, done: Done<number | null>): void;
    /** Update an identified progress bar. Returns false for a closed or different window. */
    setProgress(player: Uuid, window: number, id: string, value: number, done: Done<boolean>): void;
    onAction(listener: Listener<GameEvent<"menu.action">>): Subscription;
    /** Receive validated changes to controls in open instances of this menu. */
    onInput(listener: Listener<GameEvent<"menu.input">>): Subscription;
}

export interface ScriptMenus {
    /** Whether the LDLib2 integration is installed on the current server. */
    available(): boolean;
    /** Whether the backend is available on the current server. Opening also checks the viewer's client. */
    available(backend: "vanilla" | "ldlib" | "compose"): boolean;
    /** Reusable menu handle for a definition belonging to the installed script package. */
    type(id: ResourceId): ScriptMenu;
}

export interface CreateTrainSnapshot {
    readonly id: Uuid;
    readonly name: string;
    readonly speed: number;
    readonly targetSpeed: number;
    readonly throttle: number;
    readonly derailed: boolean;
    readonly carriages: number;
    readonly dimensions: readonly ResourceId[];
    readonly navigation: boolean;
    readonly destination: Uuid | null;
}

export interface CreateTrackNetworkSnapshot {
    readonly id: Uuid;
    readonly nodes: number;
    readonly dimensions: readonly ResourceId[];
}

export interface CreateStationSnapshot {
    readonly id: Uuid;
    readonly name: string;
    readonly assembling: boolean;
}

export interface CreateStationBlockSnapshot {
    /** Null until the station is connected to a loaded track graph. */
    readonly id: Uuid | null;
    readonly name: string;
    readonly assembling: boolean;
    readonly track: readonly [x: number, y: number, z: number];
    readonly train: Uuid | null;
    readonly assemblyError: string | null;
    readonly failedCarriage: number | null;
}

export interface ScriptCreateStation {
    block(): ScriptBlock;
    get(done: Done<CreateStationBlockSnapshot | null>): void;
    rename(name: string, done: Done<boolean>): void;
    /** Enter or exit Create's assembly mode. Entering can disassemble a present train. */
    assemblyMode(enabled: boolean, done: Done<boolean>): void;
    assemblyMode(enabled: boolean, player: Uuid, done: Done<boolean>): void;
    /** Assemble the prepared carriages and return the new train ID. */
    assemble(player: Uuid, done: Done<Uuid | null>): void;
    disassemble(done: Done<boolean>): void;
    disassemble(player: Uuid, done: Done<boolean>): void;
}

export interface CreateTrainDeviceEvent {
    readonly phase: "initialize" | "tick";
    readonly id: ResourceId;
    readonly train: Uuid;
    readonly dimension: ResourceId;
    readonly tick: number;
}

export interface ScriptTrainDevice {
    train(): Uuid;
    type(): ResourceId;
    get<Value extends JsonValue = JsonValue>(done: Done<{ readonly data: Value } | null>): void;
    /** Write saved data for a system declared by this package. Returns whether data changed. */
    set(data: JsonValue, done: Done<boolean>): void;
}

export interface CreateTrackSnapshot {
    readonly id: ResourceId;
    readonly material: ResourceId;
    readonly axes: readonly (readonly [x: number, y: number, z: number])[];
    readonly normal: readonly [x: number, y: number, z: number];
    /** Other block endpoints of native Bezier connections. */
    readonly connections: readonly (readonly [x: number, y: number, z: number])[];
}

export interface CreateTrackAlignment extends CreateTrackSnapshot {
    readonly axis?: readonly [x: number, y: number, z: number];
    readonly direction?: "positive" | "negative";
}

export interface ScriptCreateTrack {
    /** Reuse the regular block handle for this address. */
    block(): ScriptBlock;
    get(done: Done<CreateTrackSnapshot | null>): void;
    align(dx: number, dy: number, dz: number, done: Done<CreateTrackAlignment | null>): void;
    /** Use Create's track placement with the player's main-hand track, orientation and inventory. */
    connect(x: number, y: number, z: number, player: Uuid, extend: boolean, done: Done<boolean>): void;
    /** Remove the Bezier curve at these endpoints and optionally drop its track materials. */
    disconnect(x: number, y: number, z: number, drop: boolean, done: Done<boolean>): void;
}

export interface ScriptCreate {
    /** Whether the optional Create integration is installed on this side. */
    available(): boolean;
    trains(limit: number, done: Done<{ readonly trains: readonly CreateTrainSnapshot[] }>): void;
    train(id: Uuid, done: Done<CreateTrainSnapshot | null>): void;
    /** Set the native Create train target, bounded by its current maximum speed. */
    targetSpeed(id: Uuid, speed: number, done: Done<boolean>): void;
    cancelNavigation(id: Uuid, done: Done<boolean>): void;
    trackNetworks(limit: number, done: Done<{ readonly networks: readonly CreateTrackNetworkSnapshot[] }>): void;
    stations(network: Uuid, limit: number, done: Done<readonly CreateStationSnapshot[]>): void;
    /** Start native navigation and return the path distance, or null when it cannot start. */
    navigate(train: Uuid, station: Uuid, maxCost: number, done: Done<number | null>): void;
    device(train: Uuid, type: ResourceId): ScriptTrainDevice;
    trackAt(dimension: ResourceId, x: number, y: number, z: number): ScriptCreateTrack;
    stationAt(dimension: ResourceId, x: number, y: number, z: number): ScriptCreateStation;
}

interface Actor {
    readonly actor?: Uuid;
    readonly player?: Uuid;
}

type Player = { readonly player: Uuid };
type PlayerEvent = PlayerSnapshot & Player;
type ItemEvent = ItemSnapshot & Actor & { readonly dimension: ResourceId };
type ItemTarget = ItemEvent & Player & {
    readonly target: Uuid;
    readonly targetType: ResourceId;
    readonly hand: Hand;
};
type ItemUseEvent = ItemEvent & { readonly hand: Hand; readonly remainingTicks: number };
type DropEventStack = ItemSnapshot & { readonly entity: Uuid };
/** Server-validated click on a native menu. The ID identifies a scripted block, registered menu type, or player inventory. */
export type MenuClickEvent = InventoryMenuSnapshot & Partial<BlockSnapshot> & {
    readonly dimension: ResourceId;
    /** Menu slot index. Negative values represent clicks outside the slot list. */
    readonly slot: number;
    readonly button: number;
    readonly click: "pickup" | "quick_move" | "swap" | "clone" | "throw" | "quick_craft" | "pickup_all";
    readonly carried: ItemSnapshot;
    readonly slotItem: ItemSnapshot;
};
type EntityTarget = EntitySnapshot & Player & { readonly hand: Hand; readonly item: ItemSnapshot };

export interface GameEventMap {
    "create.device": CreateTrainDeviceEvent;
    "server.tick": { readonly tick: number };
    "server.started": { readonly tick: number };
    "server.stopping": { readonly tick: number };
    "server.stopped": { readonly tick: number };
    "client.tick": Record<never, never>;
    "client.key": { readonly key: number; readonly action: number; readonly modifiers: number };
    "client.mouse": { readonly button: number; readonly action: number; readonly modifiers: number };
    "client.join": Player;
    "client.leave": Record<never, never>;
    "ui.action": { readonly id: ResourceId; readonly action: string };
    "ui.input": UiInput;
    "package.config_changed": {
        readonly previous: JsonValue | null;
        readonly config: Readonly<Record<string, JsonValue>>;
    };
    "world.ready": { readonly worlds: readonly WorldSnapshot[] };
    "world.load": WorldSnapshot;
    "world.save": WorldSnapshot;
    "world.unload": WorldSnapshot;
    "world.tick": WorldClock;
    "chunk.load": ChunkPosition & { readonly newlyGenerated: boolean };
    "chunk.unload": ChunkPosition;
    "player.join": PlayerEvent;
    "player.leave": PlayerEvent;
    "player.respawn": PlayerEvent;
    "player.dimension": PlayerEvent & { readonly from: ResourceId; readonly to: ResourceId };
    "player.chat": PlayerEvent & { readonly message: string };
    "block.use": BlockSnapshot & Actor & Player & { readonly face: string; readonly hand: Hand };
    "block.attack": BlockSnapshot & Actor & Player & { readonly face?: string; readonly hand: "main_hand" };
    "block.break": BlockSnapshot & Actor;
    "block.place": BlockSnapshot & Actor;
    "block.neighbor": BlockSnapshot;
    "block.drops": BlockSnapshot & Actor & {
        readonly drops: readonly DropEventStack[];
        readonly tool: ItemSnapshot;
        readonly experience: number;
    };
    "entity.join": EntitySnapshot & { readonly loadedFromDisk: boolean };
    "entity.leave": EntitySnapshot;
    "entity.tick": EntitySnapshot;
    "entity.projectile_impact": ProjectileImpactEvent;
    "entity.interact": EntityTarget;
    "entity.attack": EntityTarget & { readonly hand: "main_hand" };
    "entity.damage": EntitySnapshot & { readonly amount: number; readonly damageType: string };
    "entity.death": EntitySnapshot & { readonly damageType: string };
    "entity.spawn_attempt": LivingEntitySnapshot & { readonly spawnType: string };
    "entity.travel": EntitySnapshot & { readonly to: ResourceId };
    "entity.drops": LivingEntitySnapshot & {
        readonly drops: readonly DropEventStack[];
        readonly damageType: ResourceId;
        readonly recentlyHit: boolean;
    };
    "entity.equipment_change": LivingEntitySnapshot & {
        readonly slot: EquipmentSlot;
        readonly previous: ItemSnapshot;
        readonly item: ItemSnapshot;
    };
    "entity.mount_attempt": EntitySnapshot & { readonly vehicle: EntitySnapshot };
    "entity.dismount_attempt": EntitySnapshot & { readonly vehicle: EntitySnapshot };
    "entity.effect_apply": LivingEntitySnapshot & {
        readonly effect: EntityEffectSnapshot;
        readonly previous?: EntityEffectSnapshot;
        readonly source?: Uuid;
    };
    "entity.effect_remove": LivingEntitySnapshot & { readonly effect: EntityEffectSnapshot };
    "entity.effect_expire": LivingEntitySnapshot & { readonly effect: EntityEffectSnapshot };
    "item.use": ItemEvent & Player & { readonly hand: Hand };
    "item.use_on": ItemEvent & Player & Position & { readonly face: string; readonly hand: Hand };
    "item.interact_entity": ItemTarget;
    "item.attack_entity": ItemTarget & { readonly hand: "main_hand" };
    "item.finish": ItemEvent & { readonly hand: Hand; readonly result: ItemSnapshot };
    "item.use_start": ItemUseEvent;
    "item.use_tick": ItemUseEvent;
    "item.use_stop": ItemUseEvent;
    "item.pickup": ItemEvent & Player & {
        readonly itemEntity: Uuid;
        readonly pickedUp: number;
        readonly remaining: number;
    };
    "item.toss": ItemEvent & Player & { readonly itemEntity: Uuid };
    "item.craft": ItemEvent & Player & { readonly ingredients: readonly InventorySnapshot[] };
    "crafting.preview": {
        readonly id: ResourceId;
        readonly dimension: ResourceId;
        readonly width: number;
        readonly height: number;
        readonly ingredients: readonly InventorySnapshot[];
        readonly result: ItemSnapshot;
    } & ({ readonly mode: "menu"; readonly player: Uuid; readonly actor: Uuid }
        | { readonly mode: "crafter"; readonly x: number; readonly y: number; readonly z: number });
    "menu.open": InventoryMenuSnapshot;
    "menu.close": InventoryMenuSnapshot;
    "menu.stack": InventoryMenuSnapshot & {
        readonly dimension: ResourceId;
        readonly id: ResourceId;
        readonly slot: number;
        readonly action: "primary" | "secondary";
        readonly carried: ItemSnapshot;
        readonly slotItem: ItemSnapshot;
    };
    "menu.click": MenuClickEvent;
    "menu.clicked": MenuClickEvent;
    "menu.action": MenuAction;
    "menu.input": MenuInput;
    "form.input": LiveFormInput;
    "command.before": Actor & CommandSourceSnapshot & {
        readonly command: string;
        readonly root: string | null;
        readonly id?: ResourceId;
    };
    "command.result": CommandResultEvent;
}

export interface BlockBehaviorMap {
    place: BlockSnapshot & { readonly previous: BlockSnapshot; readonly moving: boolean };
    remove: BlockSnapshot & { readonly replacement: BlockSnapshot; readonly moving: boolean };
    state_change: BlockSnapshot & { readonly previous: BlockSnapshot; readonly changed: readonly string[] };
    load: BlockSnapshot;
    unload: BlockSnapshot;
    tick: BlockSnapshot & { readonly gameTime: number };
    random_tick: BlockSnapshot;
    scheduled_tick: BlockSnapshot;
    neighbor: BlockSnapshot & {
        readonly sourceId: ResourceId;
        readonly sourceX: number;
        readonly sourceY: number;
        readonly sourceZ: number;
        readonly moving: boolean;
    };
    use: GameEventMap["block.use"];
    attack: GameEventMap["block.attack"];
    break: GameEventMap["block.break"];
    drops: GameEventMap["block.drops"];
    inventory_change: BlockSnapshot & { readonly changedSlots: readonly InventorySnapshot[] };
    inventory_open: BlockSnapshot & InventoryMenuSnapshot;
    inventory_close: BlockSnapshot & InventoryMenuSnapshot;
    inventory_click: MenuClickEvent & BlockSnapshot;
    inventory_clicked: MenuClickEvent & BlockSnapshot;
}

export type BlockBehavior<Hook extends keyof BlockBehaviorMap> = {
    [Name in Hook]: {
        readonly hook: Name;
        readonly block: ScriptBlock;
        readonly snapshot: BlockBehaviorMap[Name];
    } & (Name extends "inventory_change" | "inventory_open" | "inventory_close" | "inventory_click" | "inventory_clicked"
        ? { readonly inventory: ScriptInventory } : {});
}[Hook];

export type EntityRemovalReason = "killed" | "discarded" | "unloaded_to_chunk" | "unloaded_with_player" | "changed_dimension";

export interface EntityBehaviorMap {
    spawn: EntitySnapshot;
    load: EntitySnapshot & { readonly loadedFromData: boolean };
    unload: EntitySnapshot & { readonly reason: Extract<EntityRemovalReason, "unloaded_to_chunk" | "unloaded_with_player" | "changed_dimension"> };
    remove: EntitySnapshot & { readonly reason: Extract<EntityRemovalReason, "killed" | "discarded"> };
    tick: GameEventMap["entity.tick"];
    interact: GameEventMap["entity.interact"];
    attack: GameEventMap["entity.attack"];
    damage: GameEventMap["entity.damage"] & LivingEntitySnapshot;
    death: GameEventMap["entity.death"] & LivingEntitySnapshot;
    equipment_change: GameEventMap["entity.equipment_change"];
    mount_attempt: GameEventMap["entity.mount_attempt"];
    dismount_attempt: GameEventMap["entity.dismount_attempt"];
    effect_apply: GameEventMap["entity.effect_apply"];
    effect_remove: GameEventMap["entity.effect_remove"];
    effect_expire: GameEventMap["entity.effect_expire"];
    goal_start: EntityGoalEvent;
    goal_tick: EntityGoalEvent;
    goal_stop: EntityGoalEvent;
    spawn_attempt: GameEventMap["entity.spawn_attempt"];
    travel: GameEventMap["entity.travel"];
    drops: GameEventMap["entity.drops"];
    projectile_hit: ProjectileImpactEvent;
}

type EntityGoalEvent = LivingEntitySnapshot & { readonly goal: string; readonly elapsed: number };

export interface EntityBehavior<Hook extends keyof EntityBehaviorMap> {
    readonly hook: Hook;
    readonly entity: ScriptEntity;
    readonly snapshot: EntityBehaviorMap[Hook];
}

export interface EffectBehaviorMap {
    apply: GameEventMap["entity.effect_apply"];
    tick: LivingEntitySnapshot & { readonly effect: EntityEffectSnapshot };
    remove: GameEventMap["entity.effect_remove"];
    expire: GameEventMap["entity.effect_expire"];
}

export interface EffectBehavior<Hook extends keyof EffectBehaviorMap> {
    readonly hook: Hook;
    readonly effect: ScriptEffect;
    readonly entity: ScriptEntity;
    readonly snapshot: EffectBehaviorMap[Hook];
}

export interface ScriptEffects {
    /** Get a reusable handle to a native or script-registered effect type. */
    type(id: ResourceId): ScriptEffect;
    /** List the registered effect types on the current logical side. */
    list(done: Done<readonly EffectTypeSnapshot[]>): void;
    /** Observe a server-side hook for an effect declared by this installed script package. */
    behavior<Hook extends keyof EffectBehaviorMap>(
        id: ResourceId, hook: Hook, listener: Listener<EffectBehavior<Hook>>,
    ): Subscription;
}

export interface ScriptEffect {
    id(): ResourceId;
    get(done: Done<EffectTypeSnapshot>): void;
}

type ItemSlotIndex = { readonly slotIndex: number };
export interface ItemBehaviorMap {
    inventory_tick: ItemEvent & Player & ItemSlotIndex & { readonly selected: boolean };
    craft: ItemEvent & Player;
    use: GameEventMap["item.use"] & ItemSlotIndex;
    use_on: GameEventMap["item.use_on"] & ItemSlotIndex;
    interact_entity: GameEventMap["item.interact_entity"] & ItemSlotIndex;
    attack_entity: GameEventMap["item.attack_entity"] & ItemSlotIndex;
    finish: GameEventMap["item.finish"] & Partial<ItemSlotIndex>;
    use_start: GameEventMap["item.use_start"] & Partial<ItemSlotIndex>;
    use_tick: GameEventMap["item.use_tick"] & Partial<ItemSlotIndex>;
    use_stop: GameEventMap["item.use_stop"] & Partial<ItemSlotIndex>;
    pickup: GameEventMap["item.pickup"];
    toss: GameEventMap["item.toss"];
}

export interface ItemBehavior<Hook extends keyof ItemBehaviorMap> {
    readonly hook: Hook;
    readonly item: ScriptItem;
    /** Slot at the time of the event, when the host knows its inventory address. */
    readonly slot: Hook extends "craft" | "pickup" | "toss" ? null
        : Hook extends "finish" | "use_start" | "use_tick" | "use_stop" ? ScriptPlayerItemSlot | null : ScriptPlayerItemSlot;
    readonly snapshot: ItemBehaviorMap[Hook];
}

export type GameEventName = keyof GameEventMap;
export type CustomEventName = `custom:${string}`;
export type ExternalEventName = `external:${ResourceId}`;
type TypeFilteredEvent = {
    [Event in GameEventName]: GameEventMap[Event] extends { readonly id: ResourceId } ? Event : never;
}[GameEventName] | "command.before" | "command.result" | "menu.click" | "menu.clicked";

type InterceptableEvent =
    | "block.use" | "block.attack" | "block.break" | "block.place" | "block.drops"
    | "entity.interact" | "entity.attack" | "entity.join" | "entity.spawn_attempt" | "entity.travel" | "entity.drops"
    | "entity.projectile_impact"
    | "item.use" | "item.use_on" | "item.interact_entity" | "item.attack_entity"
    | "item.use_start" | "item.use_tick" | "item.use_stop"
    | "player.chat" | "command.before" | "menu.click" | "menu.stack" | "crafting.preview";

export type GameEvent<Name extends GameEventName> = { readonly event: Name } & GameEventMap[Name];
export interface CustomEvent<Data extends JsonValue = JsonValue> {
    readonly event: CustomEventName;
    readonly package: string;
    readonly data: Data;
}

/** A third-party event snapshot. The host adapter defines the fields beyond the event name and filter ID. */
export type ExternalEvent<Fields extends Readonly<Record<string, JsonValue>> = Readonly<Record<string, JsonValue>>> = Fields & {
    readonly event: ExternalEventName;
    /** The adapter's target ID or, by default, the adapter's own registry-style ID. */
    readonly id: ResourceId;
};

type EventSuffix<Prefix extends string, Name extends GameEventName = GameEventName> =
    Name extends `${Prefix}.${infer Event}` ? Event : never;
type ContentEvent<Prefix extends string, Name extends string> = GameEvent<Extract<`${Prefix}.${Name}`, GameEventName>>;

export interface EventSelection {
    readonly id?: ResourceId;
    readonly dimension?: ResourceId;
    readonly player?: Uuid;
    readonly actor?: Uuid;
    readonly fields?: Readonly<Record<string, string | number | boolean | null>>;
    /** Higher values run earlier among subscriptions in this package. */
    readonly priority?: number;
}

export interface ScriptEvents {
    /** Observe an event with the state captured on the game thread. */
    on<Name extends GameEventName>(event: Name, listener: Listener<GameEvent<Name>>): Subscription;
    on<Name extends TypeFilteredEvent>(event: Name, typeId: ResourceId, listener: Listener<GameEvent<Name>>): Subscription;
    on<Data extends JsonValue = JsonValue>(event: CustomEventName, listener: Listener<CustomEvent<Data>>): Subscription;
    on<Fields extends Readonly<Record<string, JsonValue>> = Readonly<Record<string, JsonValue>>>(
        event: ExternalEventName, listener: Listener<ExternalEvent<Fields>>,
    ): Subscription;
    on<Fields extends Readonly<Record<string, JsonValue>> = Readonly<Record<string, JsonValue>>>(
        event: ExternalEventName, typeId: ResourceId, listener: Listener<ExternalEvent<Fields>>,
    ): Subscription;
    listen<Name extends GameEventName>(event: Name, filter: EventSelection, listener: Listener<GameEvent<Name>>): Subscription;
    listen<Data extends JsonValue = JsonValue>(
        event: CustomEventName, filter: EventSelection, listener: Listener<CustomEvent<Data>>,
    ): Subscription;
    listen<Fields extends Readonly<Record<string, JsonValue>> = Readonly<Record<string, JsonValue>>>(
        event: ExternalEventName, filter: EventSelection, listener: Listener<ExternalEvent<Fields>>,
    ): Subscription;

    /** Take over the matching vanilla behavior when the callback can be queued. Server side only. */
    intercept<Name extends InterceptableEvent>(event: Name, typeId: ResourceId, listener: Listener<GameEvent<Name>>): Subscription;
    intercept(event: "player.chat", listener: Listener<GameEvent<"player.chat">>): Subscription;
    interceptMatching<Name extends InterceptableEvent>(
        event: Name, filter: EventSelection, listener: Listener<GameEvent<Name>>,
    ): Subscription;
    /** External interception requires a cancellable server adapter installed by the host mod. */
    intercept<Fields extends Readonly<Record<string, JsonValue>> = Readonly<Record<string, JsonValue>>>(
        event: ExternalEventName, typeId: ResourceId, listener: Listener<ExternalEvent<Fields>>,
    ): Subscription;
    interceptMatching<Fields extends Readonly<Record<string, JsonValue>> = Readonly<Record<string, JsonValue>>>(
        event: ExternalEventName, filter: EventSelection, listener: Listener<ExternalEvent<Fields>>,
    ): Subscription;

    /** Remove a subscription from this package, including subscriptions made through object APIs. */
    off(subscription: Subscription): boolean;
    /** Publish custom:name to scripts on the same logical side. */
    emit(name: string, data: JsonValue): void;
}

export interface ScriptBlocks {
    /** Reusable position handle. Reads and writes require a loaded chunk. */
    at(dimension: ResourceId, x: number, y: number, z: number): ScriptBlock;
    on<Name extends EventSuffix<"block">>(id: ResourceId, event: Name, listener: Listener<ContentEvent<"block", Name>>): Subscription;
    intercept<Name extends "use" | "attack" | "break" | "place" | "drops">(
        id: ResourceId, event: Name, listener: Listener<ContentEvent<"block", Name>>,
    ): Subscription;
    /** Observe a server-side hook on a block declared by this installed script package. */
    behavior<Hook extends keyof BlockBehaviorMap>(
        id: ResourceId, hook: Hook, listener: Listener<BlockBehavior<Hook>>,
    ): Subscription;
}

export interface FluidSnapshot {
    readonly id: ResourceId;
    readonly source: boolean;
    /** Native fluid amount, from 1 to 8. */
    readonly amount: number;
}

export interface FluidTypeSnapshot {
    readonly id: ResourceId;
    readonly type: ResourceId | null;
    readonly empty: boolean;
    readonly source: boolean;
    readonly bucket: ResourceId;
    readonly density: number;
    readonly viscosity: number;
    readonly temperature: number;
    readonly light: number;
}

export interface ScriptFluid {
    id(): ResourceId;
    get(done: Done<FluidTypeSnapshot>): void;
    /** Place at a loaded location that accepts this fluid. Server side. */
    place(dimension: ResourceId, x: number, y: number, z: number, done: Done<boolean>): void;
}

export interface ScriptFluids {
    type(id: ResourceId): ScriptFluid;
    types(namespace: string, limit: number): readonly ResourceId[];
}

export interface ScriptBlock {
    dimension(): ResourceId;
    x(): number;
    y(): number;
    z(): number;
    animation(done: Done<ContentAnimationSnapshot | null>): void;
    /** Encode the machine's current parameter value as JSON using its registered codec. */
    animationParameter(id: ResourceId, done: Done<JsonValue>): void;
    /** Decode a declared state machine parameter value using its registered codec. */
    setAnimationParameter(id: ResourceId, value: JsonValue, done: Done<boolean>): void;
    /** Get the block's current registry ID and state properties. */
    get(done: Done<BlockSnapshot>): void;
    /** Get the strongest neighboring redstone signal, from 0 to 15. */
    getRedstone(done: Done<number>): void;
    /** Current shape boxes in local block units. The whole block spans [0, 1] on each axis. */
    shape(slot: BlockShapeSlot, done: Done<readonly BlockShapeBox[]>): void;
    /** Return the fluid currently at this position, including waterlogged state. */
    fluid(done: Done<FluidSnapshot | null>): void;
    /** Attempt to place supported liquid in a native fluid container at this position. */
    placeFluid(id: ResourceId, done: Done<boolean>): void;
    /** Drain a native pickup block and return the resulting bucket stack. */
    pickUpFluid(done: Done<ItemSnapshot | null>): void;
    /** Reusable inventory handle. Specify a face to use that face's automation rules. */
    inventory(side?: BlockFace): ScriptInventory;
    /** Replace the block and report whether the state changed. */
    set(id: ResourceId, done: Done<boolean>): void;
    set(id: ResourceId, properties: Readonly<Record<string, BlockStateValue>>, done: Done<boolean>): void;
    setProperty(name: string, value: string, done: Done<boolean>): void;
    /** Apply several property changes in one world update, preserving properties omitted from the patch. */
    setProperties(properties: Readonly<Record<string, BlockStateValue>>, done: Done<boolean>): void;
    destroy(drop: boolean, done: Done<boolean>): void;
    /** Request a vanilla block tick for the current type after a positive tick delay. */
    scheduleTick(delay: number, done: Done<boolean>): void;
    /** Access the current package's persistent data on this block entity. */
    getData<Value extends JsonValue = JsonValue>(done: Done<Value | null>): void;
    setData(value: JsonValue, done: Done<boolean>): void;
}

export interface ScriptWorlds {
    /** Get a reusable dimension handle. Server side only. */
    get(dimension: ResourceId): ScriptWorld;
    /** List the server's current dimensions in registry ID order. */
    list(done: Done<readonly WorldSnapshot[]>): void;
    /** Load a dimension registered at startup and return its reusable handle. Applied at the end of a server tick. */
    load(dimension: ResourceId, done: Done<ScriptWorld>): void;
    /** Save and unload an empty secondary dimension. Returns false if it is already absent. */
    unload(dimension: ResourceId, done: Done<boolean>): void;
}

export interface ScriptChunk {
    dimension(): ResourceId;
    x(): number;
    z(): number;
    get(done: Done<ChunkSnapshot | null>): void;
    /** Request a native chunk ticket. The chunk can finish loading later. The ticket ends on release or unload. */
    pin(mode: "full" | "block_ticking" | "entity_ticking", done: Done<boolean>): void;
    release(done: Done<boolean>): void;
}

export interface WorldRay {
    readonly from: readonly [number, number, number];
    readonly to: readonly [number, number, number];
    readonly blocks?: "collider" | "outline" | "visual" | "falldamage_resetting";
    readonly fluids?: "none" | "source_only" | "any" | "water";
}

export interface WorldRayHit {
    readonly block: ScriptBlock;
    readonly face: BlockFace;
    readonly position: readonly [number, number, number];
    readonly inside: boolean;
}

export interface WorldSpawn {
    readonly x: number;
    readonly y: number;
    readonly z: number;
    readonly angle: number;
}

export interface WorldBorderSnapshot {
    readonly centerX: number;
    readonly centerZ: number;
    readonly size: number;
    readonly target: number;
    readonly remainingMilliseconds: number;
    readonly damagePerBlock: number;
    readonly safeZone: number;
    readonly warningDistance: number;
    readonly warningSeconds: number;
}

export interface ScriptWorld {
    dimension(): ResourceId;
    /** Return the same handle as Game.blocks().at() for this address. */
    block(x: number, y: number, z: number): ScriptBlock;
    get(done: Done<WorldSnapshot>): void;
    /** Query a full chunk already in memory. Coordinates are in chunks and unloaded chunks return null. */
    chunk(chunkX: number, chunkZ: number, done: Done<ChunkSnapshot | null>): void;
    /** Reusable chunk address for holding a session-scoped load ticket. */
    chunkHandle(chunkX: number, chunkZ: number): ScriptChunk;
    biomeAt(x: number, y: number, z: number, done: Done<ResourceId | null>): void;
    /** Get the first Y above the highest matching block in a loaded column. */
    heightAt(x: number, z: number, heightmap: WorldHeightmap, done: Done<number>): void;
    /** Read up to 4096 loaded blocks between two inclusive corners. X advances first. */
    blocks(x: number, y: number, z: number, endX: number, endY: number, endZ: number, done: Done<readonly BlockSnapshot[]>): void;
    /** Set up to 4096 loaded blocks and return the number changed. */
    fill(x: number, y: number, z: number, endX: number, endY: number, endZ: number, id: ResourceId,
        properties: Readonly<Record<string, BlockStateValue>>, done: Done<number>): void;
    /** Cast a native block and fluid ray through loaded chunks, at most 128 blocks long. */
    raycast(ray: WorldRay, done: Done<WorldRayHit | null>): void;
    spawn(done: Done<WorldSpawn>): void;
    /** Set the overworld's shared spawn and facing. */
    setSpawn(x: number, y: number, z: number, angle: number, done: Done<boolean>): void;
    gameRules(done: Done<Readonly<Record<string, boolean | number>>>): void;
    /** Set an overworld game rule and report whether its value changed. */
    setGameRule(rule: string, value: boolean | number, done: Done<boolean>): void;
    border(done: Done<WorldBorderSnapshot>): void;
    /** Update the overworld border center and resize immediately or over the given seconds. */
    setBorder(centerX: number, centerZ: number, size: number, seconds: number, done: Done<boolean>): void;
    /** Set the overworld's day clock; use the minecraft:overworld handle. */
    setDayTime(ticks: number, done: Done<boolean>): void;
    /** Change weather for the given number of game ticks; use the minecraft:overworld handle. */
    setWeather(weather: WorldWeather, duration: number, done: Done<boolean>): void;
}

export interface ScriptEntities {
    /** Look up a reusable handle to an entity in this dimension. */
    get(dimension: ResourceId, uuid: Uuid): ScriptEntity;
    players(done: Done<readonly PlayerSnapshot[]>): void;
    /** Find loaded entities within the radius. The order is unspecified. */
    near(dimension: ResourceId, x: number, y: number, z: number, radius: number, limit: number,
        done: Done<readonly EntitySnapshot[]>): void;
    near(dimension: ResourceId, typeId: ResourceId, x: number, y: number, z: number, radius: number, limit: number,
        done: Done<readonly EntitySnapshot[]>): void;
    spawn(dimension: ResourceId, typeId: ResourceId, x: number, y: number, z: number, done: Done<EntitySnapshot>): void;
    /** Launch a registered or vanilla projectile in a loaded chunk. Velocity is in blocks per tick. */
    launch(dimension: ResourceId, typeId: ResourceId, definition: ProjectileLaunch, done: Done<ProjectileSnapshot>): void;
    on<Name extends EventSuffix<"entity">>(id: ResourceId, event: Name, listener: Listener<ContentEvent<"entity", Name>>): Subscription;
    intercept<Name extends "interact" | "attack" | "join" | "spawn_attempt" | "travel" | "drops" | "projectile_impact">(
        id: ResourceId, event: Name, listener: Listener<ContentEvent<"entity", Name>>,
    ): Subscription;
    /** Observe a server-side hook on an entity type declared by this installed script package. */
    behavior<Hook extends keyof EntityBehaviorMap>(
        id: ResourceId, hook: Hook, listener: Listener<EntityBehavior<Hook>>,
    ): Subscription;
}

export interface ScriptEntity {
    uuid(): Uuid;
    dimension(): ResourceId;
    animation(done: Done<ContentAnimationSnapshot | null>): void;
    /** Encode the machine's current parameter value as JSON using its registered codec. */
    animationParameter(id: ResourceId, done: Done<JsonValue>): void;
    /** Decode a declared state machine parameter value using its registered codec. */
    setAnimationParameter(id: ResourceId, value: JsonValue, done: Done<boolean>): void;
    /** Resolves to null when the entity is no longer loaded in this dimension. */
    get(done: Done<EntitySnapshot | null>): void;
    teleport(x: number, y: number, z: number, done: Done<boolean>): void;
    /** Teleport through the native dimension transition. Returns the handle at its new address or null if rejected. */
    teleportTo(dimension: ResourceId, x: number, y: number, z: number, done: Done<ScriptEntity | null>): void;
    setVelocity(x: number, y: number, z: number, done: Done<boolean>): void;
    navigate(x: number, y: number, z: number, speed: number, done: Done<boolean>): void;
    /** Wait for arrival, failure or cancellation of a native path. Timeout is in server ticks. */
    navigateTo(x: number, y: number, z: number, speed: number, timeout: number, done: Done<NavigationResult>): void;
    /** Read a Mob's native navigation state. */
    navigation(done: Done<EntityNavigation>): void;
    /** Stop navigation and report whether a path was active. */
    stopNavigation(done: Done<boolean>): void;
    isAiEnabled(done: Done<boolean>): void;
    /** Toggle the Mob's native AI and report whether the setting changed. */
    setAiEnabled(enabled: boolean, done: Done<boolean>): void;
    goal(name: string, done: Done<ScriptGoalSnapshot>): void;
    /** Set the condition tested by this package's scripted native goal. */
    setGoalEnabled(name: string, enabled: boolean, done: Done<boolean>): void;
    /** Read the target used by the Mob's native Goal selector. */
    target(done: Done<LivingEntitySnapshot | null>): void;
    setTarget(entity: Uuid, done: Done<boolean>): void;
    clearTarget(done: Done<boolean>): void;
    setName(name: string, done: Done<boolean>): void;
    setHealth(health: number, done: Done<number>): void;
    equipment(slot: EquipmentSlot, done: Done<ItemSnapshot>): void;
    /** Replace a supported equipment slot with a default item stack. */
    setEquipment(slot: EquipmentSlot, id: ResourceId, count: number, done: Done<boolean>): void;
    clearEquipment(slot: EquipmentSlot, done: Done<boolean>): void;
    effects(done: Done<readonly EntityEffectSnapshot[]>): void;
    /** Apply or merge an effect under the native game's status effect rules. */
    addEffect(id: ResourceId, options: EffectOptions, done: Done<boolean>): void;
    removeEffect(id: ResourceId, done: Done<boolean>): void;
    /** Report whether one or more effects were removed. */
    clearEffects(done: Done<boolean>): void;
    riding(done: Done<EntityRiding>): void;
    /** Attempt ordinary mounting of a loaded vehicle in the same dimension. */
    mount(vehicle: ScriptEntity, done: Done<boolean>): void;
    dismount(done: Done<boolean>): void;
    /** Apply ordinary damage and report whether the entity accepted it. */
    hurt(amount: number, done: Done<boolean>): void;
    hurt(amount: number, attacker: Uuid, done: Done<boolean>): void;
    discard(done: Done<boolean>): void;
    /** Read a dropped item entity's stack, age, pickup delay state and reserved player. */
    droppedItem(done: Done<DroppedItemSnapshot>): void;
    setDroppedItem(id: ResourceId, count: number, done: Done<boolean>): void;
    setPickupDelay(ticks: number, done: Done<boolean>): void;
    /** Set the reserved player, or pass an empty string for ordinary pickup. */
    setPickupTarget(player: Uuid | "", done: Done<boolean>): void;
    /** Reusable inventory handle. Specify a face to use the entity's automation capability. */
    inventory(side?: BlockFace): ScriptInventory;
    getData<Value extends JsonValue = JsonValue>(done: Done<Value | null>): void;
    setData(value: JsonValue, done: Done<boolean>): void;
}

export interface DroppedItemSnapshot {
    readonly stack: ItemSnapshot;
    readonly age: number;
    readonly pickupDelayed: boolean;
    readonly target: Uuid | null;
}

export interface ScriptItems {
    type(id: ResourceId): ScriptItem;
    slot(player: Uuid, index: number): ScriptPlayerItemSlot;
    /** Snapshot the player's slots in inventory order, including empty slots. */
    inventory(player: Uuid, done: Done<readonly InventorySnapshot[]>): void;
    playerInventory(player: Uuid): ScriptPlayerInventory;
    blockInventory(dimension: ResourceId, x: number, y: number, z: number, side?: BlockFace): ScriptInventory;
    entityInventory(dimension: ResourceId, entity: Uuid, side?: BlockFace): ScriptInventory;
    /** Inspect the player's open container menu. Returns null when no menu is open. */
    menu(player: Uuid, done: Done<InventoryMenuSnapshot | null>): void;
    /** Close the player's menu and report whether a container menu was open. */
    closeMenu(player: Uuid, done: Done<boolean>): void;
    on<Name extends EventSuffix<"item">>(id: ResourceId, event: Name, listener: Listener<ContentEvent<"item", Name>>): Subscription;
    intercept<Name extends "use" | "use_on" | "interact_entity" | "attack_entity" | "use_start" | "use_tick" | "use_stop">(
        id: ResourceId, event: Name, listener: Listener<ContentEvent<"item", Name>>,
    ): Subscription;
    /** Observe a server-side hook on an item or block item declared by this installed script package. */
    behavior<Hook extends keyof ItemBehaviorMap>(
        id: ResourceId, hook: Hook, listener: Listener<ItemBehavior<Hook>>,
    ): Subscription;
}

export interface ScriptItem {
    id(): ResourceId;
    /** Return the actual number of items added or removed. */
    give(player: Uuid, count: number, done: Done<number>): void;
    take(player: Uuid, count: number, done: Done<number>): void;
    /** Cooldown fraction from 0 to 1. */
    cooldown(player: Uuid, done: Done<number>): void;
    /** Apply a native cooldown. Zero clears it. */
    setCooldown(player: Uuid, ticks: number, done: Done<boolean>): void;
    /** Spawn a native item entity and return its pooled handle. */
    drop(dimension: ResourceId, x: number, y: number, z: number, count: number, done: Done<ScriptEntity>): void;
}

/** A persistent address for a loaded server inventory. Its contents are resolved on each operation. */
export interface ScriptInventory {
    kind(): "player" | "block" | "entity";
    /** Player UUID for an address obtained through items.playerInventory(). */
    player(): Uuid | null;
    slot(index: number): ScriptItemSlot;
    /** Check whether the loaded object exposes an inventory at this address. */
    exists(done: Done<boolean>): void;
    size(done: Done<number>): void;
    /** Snapshot all slots, including empty slots, in inventory order. */
    get(done: Done<readonly InventorySnapshot[]>): void;
    /** Open the native menu of an unsided block inventory for a nearby player. */
    open(player: Uuid, done: Done<boolean>): void;
}

export interface ScriptPlayerInventory extends ScriptInventory {
    kind(): "player";
    player(): Uuid;
    slot(index: number): ScriptPlayerItemSlot;
}

export interface ScriptItemSlot {
    player(): Uuid | null;
    inventory(): ScriptInventory;
    index(): number;
    get(done: Done<ItemSnapshot>): void;
    set(id: ResourceId, count: number, done: Done<boolean>): void;
    clear(done: Done<boolean>): void;
    /** Change the current stack's count and preserve its components. A count of zero clears the slot. */
    setCount(count: number, done: Done<boolean>): void;
    /** Set the current stack's durability damage. */
    setDamage(damage: number, done: Done<boolean>): void;
    getData<Value extends JsonValue = JsonValue>(done: Done<Value | null>): void;
    setData(value: JsonValue, done: Done<boolean>): void;
    /** List persistent component IDs available through the JSON codec API. */
    componentIds(done: Done<readonly ResourceId[]>): void;
    component<Value extends JsonValue = JsonValue>(id: ResourceId, done: Done<Value | null>): void;
    /** Validate the component and stack before replacing the current stack. */
    setComponent(id: ResourceId, value: JsonValue, done: Done<boolean>): void;
    removeComponent(id: ResourceId, done: Done<boolean>): void;
    /** Insert a default item stack and report the accepted count. */
    insert(id: ResourceId, count: number, simulate: boolean, done: Done<number>): void;
    /** Extract items through the inventory's rules and return the extracted stack snapshot. */
    extract(count: number, simulate: boolean, done: Done<ItemSnapshot>): void;
    /** Move an intact stack between unsided native containers. Returns the number actually moved. */
    transferTo(target: ScriptItemSlot, count: number, done: Done<number>): void;
}

export interface ScriptPlayerItemSlot extends ScriptItemSlot {
    player(): Uuid;
    inventory(): ScriptPlayerInventory;
}

export type WorldDataEntry =
    | { readonly key: string; readonly exists: true; readonly value: JsonValue }
    | { readonly key: string; readonly exists: false; readonly value: null };

export type WorldDataCondition =
    | { readonly key: string; readonly value: JsonValue; readonly missing?: never }
    | { readonly key: string; readonly missing: true; readonly value?: never };

export interface WorldDataTransaction {
    /** Compare against the values before the transaction. */
    readonly expect?: readonly WorldDataCondition[];
    readonly set?: Readonly<Record<string, JsonValue>>;
    readonly remove?: readonly string[];
}

export interface DataMigration extends WorldDataTransaction {
    readonly from: number;
    readonly to: number;
    /** Move values losslessly. Migration conditions are checked before renames. */
    readonly rename?: Readonly<Record<string, string>>;
}

export interface DataMigrationResult {
    readonly from: number;
    readonly version: number;
    readonly changed: boolean;
}

export interface ScriptDataScope {
    /** Read this package's world data. A missing key yields null. */
    get<Value extends JsonValue = JsonValue>(key: string, done: Done<Value | null>): void;
    set(key: string, value: JsonValue, done: Done<boolean>): void;
    remove(key: string, done: Done<boolean>): void;
    keys(done: Done<readonly string[]>): void;
    /** Read keys in request order as one server-thread operation. */
    readMany(keys: readonly string[], done: Done<readonly WorldDataEntry[]>): void;
    /** Apply all writes and removals together. A failed expectation returns false with no changes. */
    transaction(request: WorldDataTransaction, done: Done<boolean>): void;
    /** The persisted package schema version, or zero for new or unversioned data. */
    version(done: Done<number>): void;
    /** Apply the available sequence as a single operation and save its target version with the values. */
    migrate(target: number, steps: readonly DataMigration[], done: Done<DataMigrationResult>): void;
    /** Save the scope and complete after its .dat file has been written. */
    flush(done: Done<boolean>): void;
}

export interface ScriptWorldData extends ScriptDataScope {
    /** Reusable per-player script data. Works for an offline UUID and is separate from vanilla inventory data. */
    player(uuid: Uuid): ScriptDataScope;
}

export interface NetworkMessage<Data extends JsonValue = JsonValue> {
    readonly channel: string;
    readonly data: Data;
    /** Authenticated sender UUID on server-side deliveries. */
    readonly player?: Uuid;
}

export interface NetworkRequest<Data extends JsonValue = JsonValue> extends NetworkMessage<Data> {
    /** One-use reply token scoped to this package and the current connection. */
    readonly token: Uuid;
}

export interface NetworkCapabilities {
    readonly messages: boolean;
    readonly requests: boolean;
    readonly forms: boolean;
    readonly liveForms: boolean;
}

export interface ScriptNetwork {
    on<Data extends JsonValue = JsonValue>(channel: string, listener: Listener<NetworkMessage<Data>>): Subscription;
    /** Send from a connected client. The boolean reports local delivery to the connection. */
    sendToServer(channel: string, data: JsonValue, done: Done<boolean>): void;
    /** Send from the server to one connected player. */
    sendToPlayer(player: Uuid, channel: string, data: JsonValue, done: Done<boolean>): void;
    /** Send to every connected player with the script message channel. Returns the number sent. */
    broadcast(channel: string, data: JsonValue, done: Done<number>): void;
    /** Inspect payload capabilities negotiated with the server or a named player. */
    capabilities(done: Done<NetworkCapabilities>): void;
    capabilities(player: Uuid, done: Done<NetworkCapabilities>): void;
    /** Subscribe to requests. Only the first response for a token is sent. */
    handle<Data extends JsonValue = JsonValue>(channel: string, handler: Listener<NetworkRequest<Data>>): Subscription;
    requestToServer<Result extends JsonValue = JsonValue>(channel: string, data: JsonValue, done: Done<Result>): void;
    requestToPlayer<Result extends JsonValue = JsonValue>(player: Uuid, channel: string, data: JsonValue, done: Done<Result>): void;
    respond(token: Uuid, data: JsonValue, done: Done<boolean>): void;
    reject(token: Uuid, error: string, done: Done<boolean>): void;
}

interface FormFieldBase {
    readonly id: string;
    readonly label?: string;
}
export interface TextField extends FormFieldBase {
    readonly type: "text";
    readonly initial?: string;
    readonly max_length?: number;
}
export interface ToggleField extends FormFieldBase {
    readonly type: "toggle";
    readonly initial?: boolean;
}
export interface ChoiceField extends FormFieldBase {
    readonly type: "choice";
    readonly options: readonly string[];
    readonly initial?: string;
}
export type FormField = TextField | ToggleField | ChoiceField;

export interface FormDefinition<Fields extends readonly FormField[] = readonly FormField[]> {
    readonly title: string;
    readonly message?: string;
    readonly fields?: Fields;
}

export interface FormAction {
    readonly id: string;
    readonly label?: string;
    /** Defaults to true. */
    readonly enabled?: boolean;
}

export interface LiveFormDefinition extends FormDefinition {
    /** Up to three action buttons. Each action reports the current field values. */
    readonly actions?: readonly FormAction[];
}

type FieldValue<Field extends FormField> =
    Field extends ToggleField ? boolean : Field extends ChoiceField ? Field["options"][number] : string;

export type FormValues<Fields extends readonly FormField[]> = {
    readonly [Field in Fields[number] as Field["id"]]: FieldValue<Field>;
};

/** Input for the server package that owns the live form. */
export type LiveFormInput = {
    readonly player: Uuid;
    readonly form: Uuid;
    readonly revision: number;
    readonly values: FormValues<readonly FormField[]>;
} & ({ readonly kind: "change"; readonly action: "" } | { readonly kind: "action"; readonly action: string });

export type FormResult<Fields extends readonly FormField[] = readonly FormField[]> =
    | { readonly status: "submitted"; readonly values: FormValues<Fields> }
    | { readonly status: "cancelled" | "superseded" | "timed_out" | "disconnected" };

export interface ScriptForms {
    /** Open a server-owned form. The callback is invoked after submission, cancellation or expiry. */
    open<const Fields extends readonly FormField[]>(player: Uuid, definition: FormDefinition<Fields>, done: Done<FormResult<Fields>>): void;
    /** Server only. Return the form ID immediately. The submitted values follow the last accepted revision. */
    openLive(player: Uuid, definition: LiveFormDefinition, done: Done<FormResult>): Uuid;
    /** Server only. Replace revision `revision` with `revision + 1`, including its initial field values. */
    update(player: Uuid, form: Uuid, revision: number, definition: LiveFormDefinition, done: Done<boolean>): void;
    /** Close this package's open form for the player. */
    close(player: Uuid, done: Done<boolean>): void;
}

export interface CommandSourceSnapshot {
    readonly source: string;
    readonly displayName: string;
    readonly dimension: ResourceId;
    readonly position: readonly [x: number, y: number, z: number];
    readonly rotation: readonly [yaw: number, pitch: number];
    readonly permission: 0 | 1 | 2 | 3 | 4;
    readonly entity?: Uuid;
    readonly player?: Uuid;
}

export type CustomCommandArgumentValue = Readonly<Record<string, string | number | boolean>>;

export type CommandArgumentValue = string | number | boolean | readonly Uuid[] | readonly [number, number, number]
    | CustomCommandArgumentValue;

export interface CommandInvocation<Values extends Readonly<Record<string, CommandArgumentValue>> =
    Readonly<Record<string, CommandArgumentValue>>> extends CommandSourceSnapshot {
    readonly name: string;
    readonly arguments: string;
    /** Literal path of the invoked subcommand. Empty for the default route. */
    readonly branch: readonly string[];
    /** Parsed native command parameters. Optional parameters may be absent. */
    readonly values: Readonly<Partial<Values>>;
    readonly invocation: Uuid;
}

export type CommandParameter = { readonly name: string; readonly optional?: boolean } & (
    | { readonly type: "integer" | "double"; readonly min?: number; readonly max?: number }
    | { readonly type: "bool" | "word" | "string" | "greedy" | "resource_id" | "block_pos" | "dimension"
        | "entity" | "entities" | "player" | "players" }
    | { readonly type: "custom"; readonly argument: ResourceId }
);

export type CustomCommandField = { readonly name: string } & (
    | { readonly type: "word" | "id" | "bool" }
    | { readonly type: "integer"; readonly min?: number; readonly max?: number }
    | { readonly type: "choice"; readonly values: readonly string[] }
);

export interface CustomCommandArgument {
    /** Separates fields within one whitespace-delimited argument. Defaults to a comma. */
    readonly separator?: "," | ":" | "|" | "/" | "+" | "@" | "#";
    /** 1 to 8 required fields parsed in this order. */
    readonly fields: readonly CustomCommandField[];
}

export interface NativeCommandDefinition {
    /** Literal entered after /. Defaults to the package-qualified command ID. */
    readonly root?: string;
    /** Alternative Brigadier roots that redirect to this one. */
    readonly aliases?: readonly string[];
    readonly permission?: 0 | 1 | 2 | 3 | 4;
    readonly playerOnly?: boolean;
    /** Register a NeoForge Boolean permission named package.path. Online players use the active handler. */
    readonly permissionNode?: boolean;
    /** Ordered parameters. Optional parameters follow required ones and greedy text must be last. */
    readonly parameters?: readonly CommandParameter[];
    /** Literal subcommands under this root. With branches, omit parameters to require a subcommand. */
    readonly branches?: readonly CommandBranchDefinition[];
}

export interface CommandBranchDefinition {
    /** One or more case-sensitive literal words, for example ["station", "set"]. */
    readonly path: readonly string[];
    /** Ordered parameters for this literal path. */
    readonly parameters?: readonly CommandParameter[];
}

export interface CommandSuggestion extends CommandSourceSnapshot {
    readonly name: ResourceId;
    readonly invocation: Uuid;
    readonly branch: readonly string[];
    readonly parameter: string;
    readonly input: string;
    readonly remaining: string;
}

export interface CommandTree {
    readonly nodes: readonly {
        readonly path: readonly string[];
        readonly type: "argument" | "literal";
        readonly executable: boolean;
        readonly redirect: readonly string[] | null;
    }[];
    readonly truncated: boolean;
}

export interface CommandResult {
    readonly success: boolean;
    readonly result: number;
    readonly messages: readonly string[];
}

/** A script command invocation, native invocation, or executed data-pack function line. */
export type CommandResultEvent = CommandSourceSnapshot & CommandResult & { readonly command: string } & (
    | { readonly origin: "script"; readonly package: string }
    | {
        readonly origin: "native" | "function";
        readonly package?: never;
        readonly root: string | null;
        readonly id?: ResourceId;
        /** True if Minecraft reported a numeric outcome. Successful fork results are summed. */
        readonly reported: boolean;
        /** Native output is delivered to the original command source. */
        readonly messages: readonly [];
    }
);

export interface ScriptCommands {
    /** Register a server command under /lattice_script. */
    register(name: string, permission: 0 | 1 | 2 | 3 | 4, handler: Listener<CommandInvocation>): void;
    unregister(name: string): boolean;
    /** Bind the installed package's native command and optional argument completion provider. */
    bind<Values extends Readonly<Record<string, CommandArgumentValue>> = Readonly<Record<string, CommandArgumentValue>>>(
        name: ResourceId, handler: Listener<CommandInvocation<Values>>, suggest?: Listener<CommandSuggestion>): void;
    unbind(name: ResourceId): boolean;
    /** Answer the invoking source using its one-use reply token. */
    reply(invocation: Uuid, message: string, success: boolean, done: Done<boolean>): void;
    /** Complete an argument suggestion request within one second. */
    suggest(invocation: Uuid, values: readonly string[], done: Done<boolean>): void;
    /** Check a command declared by this package against an online player. */
    hasPermission(name: ResourceId, player: Uuid, done: Done<boolean>): void;
    execute(command: string, done: Done<CommandResult>): void;
    executeAs(player: Uuid, command: string, done: Done<CommandResult>): void;
    /** List the reachable command tree, or a specific literal root. */
    tree(root: string, limit: number, done: Done<CommandTree>): void;
    treeAs(player: Uuid, root: string, limit: number, done: Done<CommandTree>): void;
    /** Send a vanilla command from the client under the connected player's permissions. */
    send(command: string, done: Done<boolean>): void;
}

export type SoundCategory = "master" | "music" | "record" | "weather" | "block" | "hostile"
    | "neutral" | "player" | "ambient" | "voice";

export interface SoundMix {
    /** Gain in the range 0–16. Defaults to 1. */
    readonly volume?: number;
    /** Pitch multiplier in the range 0.5–2. Defaults to 1. */
    readonly pitch?: number;
}

export interface SoundOptions extends SoundMix {
    readonly category?: SoundCategory;
}

export interface LocalSoundOptions extends SoundOptions {
    readonly loop?: boolean;
}

export interface TrackSoundOptions extends SoundMix {
    readonly loop?: boolean;
}

export interface SoundSnapshot {
    readonly id: ResourceId;
    readonly rangeAtVolumeOne: number;
    readonly rangeAtVolumeTwo: number;
}

export interface TrackSnapshot {
    readonly id: ResourceId;
    readonly title: string;
    readonly artist: string;
    readonly album: string;
    readonly durationSeconds: number;
    readonly sound: ResourceId;
    readonly audioFile: ResourceId;
    readonly available: boolean;
}

export interface SoundVoiceSnapshot {
    readonly state: "starting" | "playing" | "finished" | "failed" | "stopped";
    /** Elapsed unpaused game ticks divided by 20. */
    readonly seconds: number;
    readonly position: readonly [x: number, y: number, z: number];
    readonly volume: number;
    readonly pitch: number;
    readonly loop: boolean;
}

export interface ScriptSoundVoice {
    /** A retained voice can also report its terminal state. */
    get(done: Done<SoundVoiceSnapshot>): void;
    move(x: number, y: number, z: number, done: Done<boolean>): void;
    mix(volume: number, pitch: number, done: Done<boolean>): void;
    /** Follow an offset in a scene node's local space. */
    follow(node: ScriptSceneNode, x: number, y: number, z: number, done: Done<boolean>): void;
    route(bus: ScriptAudioBus, done: Done<boolean>): void;
    clearRoute(done: Done<boolean>): void;
    stop(done: Done<boolean>): void;
}

export interface ScriptAudioBusSnapshot {
    readonly id: string;
    readonly gain: number;
    readonly voices: number;
}

export interface ScriptAudioBus {
    id(): string;
    get(done: Done<ScriptAudioBusSnapshot>): void;
    /** Multiply the volume of every voice routed into this package-local bus. */
    volume(gain: number, done: Done<boolean>): void;
}

export interface ScriptSound {
    id(): ResourceId;
    get(done: Done<SoundSnapshot>): void;
    /** Server only. Use vanilla's dimension, range and sound event rules. */
    broadcast(dimension: ResourceId, x: number, y: number, z: number, options: SoundOptions, done: Done<boolean>): void;
    /** Server only. Send a sound packet to one connected player. */
    playFor(player: Uuid, x: number, y: number, z: number, options: SoundOptions, done: Done<boolean>): void;
    /** Server only. Stop every instance of this sound and category for one player. */
    stopFor(player: Uuid, category: SoundCategory, done: Done<boolean>): void;
    /** Client only. Create a positional sound owned by the package. */
    playLocal(x: number, y: number, z: number, options: LocalSoundOptions, done: Done<ScriptSoundVoice>): void;
}

export interface ScriptTrack {
    id(): ResourceId;
    /** Client only. Resolve track metadata from the current resource pack stack. */
    get(done: Done<TrackSnapshot>): void;
    /** Client only. Play a track on the record slider. */
    play(x: number, y: number, z: number, options: TrackSoundOptions, done: Done<ScriptSoundVoice>): void;
}

export interface ScriptAudio {
    /** Client only. Resolve a reusable package-local mix bus. */
    bus(id: string): ScriptAudioBus;
    sound(id: ResourceId): ScriptSound;
    track(resource: ResourceId): ScriptTrack;
}

export interface ScriptGame {
    side(): LogicalSide;
    blocks(): ScriptBlocks;
    fluids(): ScriptFluids;
    worlds(): ScriptWorlds;
    entities(): ScriptEntities;
    effects(): ScriptEffects;
    items(): ScriptItems;
    menus(): ScriptMenus;
    events(): ScriptEvents;
    commands(): ScriptCommands;
    data(): ScriptWorldData;
    network(): ScriptNetwork;
    forms(): ScriptForms;
    audio(): ScriptAudio;
    scenes(): ScriptScenes;
    physics(): ScriptPhysics;
    cameras(): ScriptCameras;
    rendering(): ScriptRendering;
    ui(): ScriptUi;
    resources(): ScriptResources;
    host(): ScriptHost;
    tasks(): ScriptTasks;
    gameplay(): ScriptGameplayData;
    structures(): ScriptStructures;
    devices(): ScriptDevices;
    create(): ScriptCreate;
}

declare global {
    /** Lattice injects this object into a named gameplay script package. */
    const Game: ScriptGame;
    /** Lattice injects this object while running the static registration entry. */
    const GameRegistry: ScriptGameRegistry;
    /** Present in managed script sessions with a host-provided resource grant. */
    const Resources: ScriptResourceAccess | undefined;
}
