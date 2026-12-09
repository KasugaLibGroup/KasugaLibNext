// @ts-check
/// <reference path="../../../../../../../modules/scripting/src/main/resources/assets/kasuga_lib/scripting/game.d.ts" />

if (typeof Game !== "undefined") throw Error("Gameplay API leaked into registration")

function rejected(/** @type {() => void} */ declare) {
    try {
        declare()
    } catch {
        return
    }
    throw Error("Registration accepted an invalid declaration")
}

rejected(() => GameRegistry.resourcePack("compiled", "data", [
    {path: "function/sibling.mcfunction", text: "return 42\n"},
    {path: "../illegal.txt", text: "should never publish"}
]))
rejected(() => GameRegistry.resourcePack("compiled", "data", [
    {path: "function/file", text: "file"}, {path: "function/file/child.txt", text: "child"}
]))
const number = Number(GameRegistry.readText("compiler_input.txt").trim())
GameRegistry.resourcePack("compiled", "data", [
    {path: "function/compiler_result.mcfunction", text: `return ${number * 2}\n`},
    {path: "function/binary_result.mcfunction", base64: GameRegistry.readBase64("compiler_binary.txt")}
])
GameRegistry.resourcePack("compiled_assets", "assets", [
    {path: "lang/en_us.json", text: JSON.stringify({"javet_content_test.compiler_status": "Compiled by script"})}
])

GameRegistry.item("gadget", { maxStackSize: 8 })
rejected(() => GameRegistry.block("gadget", {}))
GameRegistry.block("gadget", { item: false })
rejected(() => GameRegistry.item("gadget", {}))
rejected(() => GameRegistry.item("bad_stack", { maxStackSize: 2, durability: 32 }))
GameRegistry.item("bad_stack", { durability: 32 })
GameRegistry.component("charge")
const displayModel = "javet_content_test:models/obj/display.obj"
const animationModel = {id: displayModel, stateMachine: "javet_content_test:script_model"}
rejected(() => GameRegistry.animationParameter("stance", {type: "choice", values: ["idle", "alert"], default: "other"}))
rejected(() => GameRegistry.animationParameter("count", {type: "int", min: 0, max: 5, default: 1.5}))
if (GameRegistry.animationParameter("stance", {type: "choice", values: ["idle", "alert"], default: "idle", sync: true})
    !== "javet_content_test:stance") throw Error("Wrong registered animation parameter ID")
rejected(() => GameRegistry.animationParameter("stance", {type: "bool", default: false}))
const sharedEntityRenderer = GameRegistry.entityRenderer("probe_renderer", {
    displayItem: "minecraft:spyglass", model: {id: displayModel, scale: .85}, facing: "camera", shadowRadius: 0
})
GameRegistry.prop("probe_seat", {renderer: sharedEntityRenderer, seats: 1, collidable: true})
GameRegistry.projectile("probe_bolt", {renderer: sharedEntityRenderer, gravity: 0, lifetime: 50})
rejected(() => GameRegistry.entity("probe_bolt", {}))
rejected(() => GameRegistry.prop("bad_prop", {renderer: sharedEntityRenderer, displayScale: 2}))
GameRegistry.block("animated", {item: false, model: animationModel})
GameRegistry.documentComponent("document_title", {x: 8, y: 12, color: 0x243844})
GameRegistry.documentComponent("document_banner", {layers: [
    {type: "rectangle", x: 0, y: 30, width: 120, height: 24, color: 0x242424},
    {type: "texture", x: 8, y: 32, width: 16, height: 16, texture: "minecraft:textures/item/diamond.png"},
    {type: "text", x: 30, y: 36, prefix: "Owner: "}
]})
rejected(() => GameRegistry.documentComponent("bad_document", {layers: [
    {type: "rectangle", x: 127, y: 126, width: 20, height: 2}
]}))
GameRegistry.item("document", {document: true, maxStackSize: 1})
GameRegistry.menu("workbench", {title: "Script Workshop", children: [
    {type: "text", text: "Script content"},
    {type: "row", children: [{type: "storage_slot", index: 0}, {type: "player_slot", index: 8}]},
    {type: "button", id: "accept", label: "Accept"}
]})
rejected(() => GameRegistry.menu("bad_menu", {children: [
    {type: "button", id: "same"}, {type: "button", id: "same"}
]}))
GameRegistry.item("display", { model: { id: displayModel, guiScale: 1.2 } })
GameRegistry.item("channeler", {
    use: {animation: "bow", duration: 8},
    components: {
        "minecraft:tool": {rules: [{blocks: ["minecraft:stone"], speed: 6, correct_for_drops: true}]},
        "javet_content_test:charge": {energy: 4}
    }
})
rejected(() => GameRegistry.block("marker", { placement: "horizontal_facing" }))
rejected(() => GameRegistry.block("marker", { light: "undeclared" }))
rejected(() => GameRegistry.block("marker", { redstone: { signal: 1.5 } }))
rejected(() => GameRegistry.block("marker", { stateProperties: { power: { type: "integer", min: 0, max: 16 } },
    redstone: { signal: "power" } }))
if (GameRegistry.block("marker", {
    hardness: 3, light: "power", tickInterval: 4,
    stateProperties: {
        power: { type: "integer", min: 0, max: 15 },
        enabled: { type: "boolean" },
        mode: { type: "enum", values: ["idle", "working"] },
        facing: { type: "vanilla", property: "HORIZONTAL_FACING", default: "east" }
    },
    placement: "horizontal_facing",
    redstone: { signal: "power", directSignal: "enabled", comparator: "power", faces: ["north", "east"] }
}) !== "javet_content_test:marker") {
    throw Error("Wrong registered block ID")
}
GameRegistry.entity("companion", { width: 0.8, height: 1.25, health: 34, displayItem: "javet_content_test:gadget",
    model: { ...animationModel, scale: 0.8 } })
rejected(() => GameRegistry.entity("hunter", {
    targetGoals: [{ type: "nearest_attackable_target", priority: 0, interval: 0 }]
}))
GameRegistry.entity("hunter", {
    speed: 0.3, attackDamage: 3, followRange: 10,
    goals: [{ type: "float", priority: 0 }, { type: "melee_attack", priority: 1 }],
    targetGoals: [{ type: "nearest_attackable_target", priority: 0, entityType: "minecraft:sheep", interval: 1 }]
})
GameRegistry.entity("worker", {
    goals: [{type: "script", id: "patrol", priority: 2, flags: ["move"], tickInterval: 2}]
})
rejected(() => GameRegistry.block("locker", { inventory: { rows: 7 } }))
GameRegistry.block("locker", { inventory: { rows: 1, title: "Script Locker" } })
rejected(() => GameRegistry.block("wet_panel", { waterloggable: true }))
rejected(() => GameRegistry.block("wet_panel", {
    shapeOverrides: [{when: {missing: true}, shapes: {collision: "empty"}}]
}))
GameRegistry.block("wet_panel", {
    waterloggable: true,
    stateProperties: {waterlogged: {type: "vanilla", property: "WATERLOGGED", default: false}},
    shapes: {outline: [[0, 0, 0, 16, 8, 16]], collision: [[0, 0, 0, 16, 4, 16]]},
    shapeOverrides: [{when: {waterlogged: true}, shapes: {collision: "empty"}}]
})
rejected(() => GameRegistry.effect("focus", { color: 0x1000000 }))
GameRegistry.effect("focus", {
    category: "beneficial", color: 0xa1b2c3, tickInterval: 4,
    attributeModifiers: { "minecraft:generic.movement_speed": { amount: 0.05 } }
})
rejected(() => GameRegistry.sound("bell", { range: 0 }))
GameRegistry.sound("bell", { range: 24 })
GameRegistry.sound("variable_bell", {})
GameRegistry.device("ledger", {revision: 0, imported: "source-data"})
GameRegistry.trainDevice("telemetry", {arrivals: 0}, 20)
GameRegistry.deviceAttribute("owner", {unique: true, indexable: true})
GameRegistry.deviceAttribute("session", {indexable: true, persistent: false})
GameRegistry.tag("minecraft:item", "test_items", {values: ["minecraft:apple", "javet_content_test:gadget"]})
GameRegistry.recipe("gadget_from_stick", {
    type: "minecraft:crafting_shapeless",
    ingredients: [{item: "minecraft:stick"}],
    result: {id: "javet_content_test:gadget", count: 1}
})
GameRegistry.crafting("quartz_test", {
    recipe: {shapeless: {ingredients: [{item: "minecraft:quartz"}], result: {id: "minecraft:amethyst_shard"}}},
    remainders: [{ingredient: "minecraft:quartz", stack: {id: "minecraft:glass_bottle"}}]
})
GameRegistry.lootTable("test_gifts", {
    type: "minecraft:chest",
    pools: [{rolls: 1, entries: [{type: "minecraft:item", name: "minecraft:apple"}]}]
})
GameRegistry.config("startup", { seed: {type: "integer", default: 7, min: 1, max: 100} })
GameRegistry.config("server", {
    rate: {type: "integer", default: 3, min: 1, max: 10},
    label: {type: "string", default: "initial"}
})
GameRegistry.lootTable("test_generic", {
    type: "minecraft:generic",
    pools: [{rolls: 1, entries: [{type: "minecraft:item", name: "minecraft:carrot"}]}]
})
GameRegistry.worldgen("minecraft:worldgen/configured_feature", "test_feature", {type: "minecraft:no_op", config: {}})
GameRegistry.blockFeature("marker_feature", {placements: [
    {offset: [0, 0, 0], state: {Name: "minecraft:gold_block"}},
    {offset: [0, 1, 0], state: {Name: "minecraft:diamond_block"},
        when: {type: "minecraft:matching_blocks", blocks: ["minecraft:barrier"]}}
]})
GameRegistry.worldgen("minecraft:worldgen/placed_feature", "marker_stage", {
    feature: "javet_content_test:marker_feature", placement: []
})
rejected(() => GameRegistry.fluid("mist", {tint: 24.5}))
GameRegistry.fluid("mist", {
    density: 1300, viscosity: 2200, light: 4, tickRate: 1200, tint: 0xff6699cc
})
GameRegistry.creativeTab("workshop", {
    title: "Script Workshop",
    icon: "javet_content_test:channeler",
    items: ["javet_content_test:channeler", "javet_content_test:mist_bucket"],
    search: true
})
GameRegistry.dimensionType("workshop", {
    ultrawarm: false, natural: true, coordinate_scale: 1, has_skylight: true, has_ceiling: false,
    min_y: 0, height: 64, logical_height: 64, ambient_light: 0, effects: "minecraft:overworld",
    infiniburn: "#minecraft:infiniburn_overworld", piglin_safe: false, bed_works: true,
    respawn_anchor_works: false, has_raids: false, monster_spawn_light_level: 0, monster_spawn_block_light_limit: 0
})
GameRegistry.terrainDimension("workshop", {
    type: "javet_content_test:workshop",
    settings: {
        biome: "minecraft:plains", lakes: false, features: false,
        layers: [{block: "minecraft:bedrock", height: 1}, {block: "minecraft:grass_block", height: 1}]
    },
    stages: [{phase: "after_features", feature: "javet_content_test:marker_stage", x: 1, y: 4, z: 1}]
})
rejected(() => GameRegistry.command("options", {parameters: [{name: "limit", type: "integer", min: 5, max: 1}]}))
GameRegistry.command("options", {
    root: "ksg_options",
    aliases: ["ksg_options_alias"],
    permission: 2,
    playerOnly: true,
    parameters: [
        {name: "direction", type: "word"},
        {name: "limit", type: "integer", min: 1, max: 8, optional: true},
        {name: "verbose", type: "bool", optional: true}
    ]
})

GameRegistry.command("operations", {
    root: "ksg_operations", aliases: ["ksg_ops"], playerOnly: true, permissionNode: true,
    branches: [
        {path: ["station"]},
        {path: ["station", "set"], parameters: [{name: "index", type: "integer", min: 1, max: 8}]},
        {path: ["station", "list"]}
    ]
})

const channel = GameRegistry.commandArgument("channel", {
    fields: [
        {name: "face", type: "choice", values: ["east", "west"]},
        {name: "strength", type: "integer", min: 1, max: 15},
        {name: "enabled", type: "bool"}
    ]
})
GameRegistry.command("signal", {
    root: "ksg_signal",
    parameters: [{name: "channel", type: "custom", argument: channel}]
})

const materials = GameRegistry.registry("materials", {sync: true})
GameRegistry.registryEntry(materials, "brass", {conductivity: 4, tags: ["wire", "plate"]})
rejected(() => GameRegistry.registryEntry(materials, "brass", {}))
