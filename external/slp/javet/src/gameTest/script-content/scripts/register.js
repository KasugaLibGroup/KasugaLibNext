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

GameRegistry.item("gadget", { maxStackSize: 8 })
rejected(() => GameRegistry.block("gadget", {}))
GameRegistry.block("gadget", { item: false })
rejected(() => GameRegistry.item("gadget", {}))
rejected(() => GameRegistry.item("bad_stack", { maxStackSize: 2, durability: 32 }))
GameRegistry.item("bad_stack", { durability: 32 })
GameRegistry.component("charge")
const displayModel = "javet_content_test:models/obj/display.obj"
const animationModel = {id: displayModel, stateMachine: "javet_content_test:script_model"}
GameRegistry.block("animated", {item: false, model: animationModel})
GameRegistry.documentComponent("document_title", {x: 8, y: 12, color: 0x243844})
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
GameRegistry.device("ledger", {revision: 0})
GameRegistry.trainDevice("telemetry", {arrivals: 0}, 20)
GameRegistry.deviceAttribute("owner", {unique: true, indexable: true})
GameRegistry.deviceAttribute("session", {indexable: true, persistent: false})
GameRegistry.tag("minecraft:item", "test_items", {values: ["minecraft:apple", "javet_content_test:gadget"]})
GameRegistry.recipe("gadget_from_stick", {
    type: "minecraft:crafting_shapeless",
    ingredients: [{item: "minecraft:stick"}],
    result: {id: "javet_content_test:gadget", count: 1}
})
GameRegistry.lootTable("test_gifts", {
    type: "minecraft:chest",
    pools: [{rolls: 1, entries: [{type: "minecraft:item", name: "minecraft:apple"}]}]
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
GameRegistry.dimension("workshop", {
    type: "javet_content_test:workshop", generator: {
        type: "minecraft:flat", settings: {
            biome: "minecraft:plains", lakes: false, features: false,
            layers: [{block: "minecraft:bedrock", height: 1}, {block: "minecraft:grass_block", height: 1}]
        }
    }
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
