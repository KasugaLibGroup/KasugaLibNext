// @ts-check
/// <reference path="../../../../../../../modules/scripting/src/main/resources/assets/kasuga_lib/scripting/game.d.ts" />

/** @typedef {import("../../../../../../../modules/scripting/src/main/resources/assets/kasuga_lib/scripting/game").ScriptDevice} ScriptDevice */

const blocks = Game.blocks()
const entities = Game.entities()
const items = Game.items()
const statusEffects = Game.effects()
const commands = Game.commands()
const devices = Game.devices()
const events = Game.events()
/** @type {Record<string, number>} */
const hooks = {}
let failure = ""
let deviceId = ""
let stopPatrol = false

const removedRule = Game.gameplay().dropRule({source: "block", id: "minecraft:dirt", add: [{id: "minecraft:emerald"}]})
check(Game.gameplay().removeDropRule(removedRule), "Temporary drop rule could not be removed")
Game.gameplay().dropRule({source: "block", id: "minecraft:dirt", replace: {"minecraft:dirt": {id: "minecraft:diamond", count: 2}}})
events.on("block.drops", "minecraft:dirt", event => {
    check(event.drops.length === 1 && event.drops[0].id === "minecraft:diamond" && event.drops[0].count === 2,
        "Block drop event did not include the transformed drops")
    count("block_drops")
})
events.interceptMatching("entity.spawn_attempt", {id: "minecraft:bee", fields: {spawnType: "command"}}, () => count("veto_spawn"))
events.listen("item.craft", {id: "javet_content_test:gadget", priority: 10}, event => {
    check(event.ingredients.some(slot => slot.id === "minecraft:stick"), "Native crafting event missed its recipe ingredients")
    count("first_craft_listener")
})
events.listen("item.craft", {id: "javet_content_test:gadget", priority: -10}, () => {
    check(hooks.first_craft_listener === 1, "Craft callbacks ignored event priority")
    count("last_craft_listener")
})
events.interceptMatching("menu.click", {id: "javet_content_test:locker", fields: {slot: 4}}, event => {
    check(event.slotItem.id === "minecraft:stick" && event.carried.count === 0, "Pre-click menu snapshot is incorrect")
    count("blocked_click")
})
blocks.behavior("locker", "inventory_clicked", ({block, inventory, snapshot}) => {
    check(block.inventory() === inventory && snapshot.slot === 5 && snapshot.slotItem.count === 0
        && snapshot.carried.id === "minecraft:carrot", "Post-click menu snapshot is incorrect")
    count("completed_click")
})

/** @param {string} name */
function count(name) {
    hooks[name] = (hooks[name] || 0) + 1
}

/** @param {boolean} condition @param {string} message */
function check(condition, message) {
    if (!condition && !failure) failure = message
}

entities.behavior("worker", "spawn", async ({entity}) => {
    try {
        check(!(await operation(done => entity.goal("patrol", done))).enabled, "Script goal initial condition was not applied")
        check(await operation(done => entity.setGoalEnabled("patrol", true, done)), "Could not change script goal condition")
    } catch (error) {
        if (!failure) failure = String(error)
    }
})
entities.behavior("worker", "goal_start", ({snapshot}) => {
    check(snapshot.goal === "patrol" && snapshot.elapsed === 0, "Script goal start snapshot")
    count("script_goal_start")
})
entities.behavior("worker", "goal_tick", ({entity, snapshot}) => {
    if (stopPatrol) return
    stopPatrol = true
    check(snapshot.goal === "patrol" && snapshot.elapsed === 2, "Script goal did not tick at its declared interval")
    count("script_goal_tick")
    entity.setGoalEnabled("patrol", false, () => {})
})
entities.behavior("worker", "goal_stop", async ({entity, snapshot}) => {
    try {
        const goal = await operation(done => entity.goal("patrol", done))
        check(snapshot.goal === "patrol" && !goal.enabled && !goal.running, "Script goal did not stop")
        const outcome = await operation(done => entity.navigateTo(snapshot.x + 3, snapshot.y, snapshot.z, 1.3, 120, done))
        check(outcome.status === "reached", "Native navigation did not arrive: " + outcome.status)
        const pending = operation(done => entity.navigateTo(snapshot.x, snapshot.y, snapshot.z, 1, 120, done))
        await operation(done => entity.stopNavigation(done))
        check((await pending).status === "cancelled", "Native navigation did not deliver a cancelled result")
        count("script_goal_stop")
    } catch (error) {
        if (!failure) failure = String(error)
    }
})

/** @param {import("../../../../../../../modules/scripting/src/main/resources/assets/kasuga_lib/scripting/game").BlockBehavior<"place" | "load">} event */
function checkBlock({block, snapshot}) {
    check(block === blocks.at(snapshot.dimension, snapshot.x, snapshot.y, snapshot.z), "block handle is not pooled")
}

blocks.behavior("marker", "place", event => {
    checkBlock(event)
    check(event.snapshot.previous.id === "minecraft:air", "place did not include the previous block")
    count("place")
    event.block.setData({value: "marker"}, (_, error) => check(error === null, "block data write failed"))
    event.block.scheduleTick(1, (_, error) => check(error === null, "block schedule failed"))
})
blocks.behavior("marker", "load", event => {
    checkBlock(event)
    count("block_load")
})
blocks.behavior("marker", "unload", () => count("block_unload"))
blocks.behavior("marker", "remove", event => {
    check(event.snapshot.replacement.id !== event.snapshot.id, "remove did not include the replacement")
    count("block_remove")
})
blocks.behavior("marker", "tick", event => {
    check(event.snapshot.gameTime % 4 === 0, "incorrect repeating tick interval")
    count("block_tick")
})
blocks.behavior("marker", "scheduled_tick", () => count("scheduled_tick"))
blocks.behavior("marker", "use", event => {
    check(event.snapshot.hand === "off_hand", "block use lost its hand")
    const block = event.block
    block.setProperties({power: 7, mode: "missing"}, (changed, error) => {
        check(changed === null && error !== null, "invalid property patch was accepted")
        block.setProperties({power: 12, mode: "working", enabled: true}, (applied, problem) => {
            check(applied === true && problem === null, "state patch did not change the block")
            count("patched")
        })
    })
    count("block_use")
})

blocks.behavior("marker", "state_change", ({block, snapshot}) => {
    check(block === blocks.at(snapshot.dimension, snapshot.x, snapshot.y, snapshot.z), "state change lost its block handle")
    check(snapshot.previous.properties.power === "0" && snapshot.properties.power === "12"
        && snapshot.previous.properties.mode === "idle" && snapshot.properties.mode === "working"
        && snapshot.properties.enabled === "true" && snapshot.changed.slice().sort().join(",") === "enabled,mode,power",
    "state_change must report only the committed patch")
    count("state_change")
})

entities.behavior("companion", "load", ({entity, snapshot}) => {
    check(entity === entities.get(snapshot.dimension, snapshot.entity), "entity handle is not pooled")
    check(snapshot.maxHealth === 34, "entity attributes were not installed")
    if (snapshot.loadedFromData) {
        entity.getData((data, error) => {
            check(error === null && !!data && typeof data === "object" && "value" in data && data.value === "companion",
                "entity data did not survive loading")
            count("entity_restored")
        })
        verifyEffectRemoval(entity).catch(error => { failure = String(error) })
    } else {
        count("entity_load")
        verifyEntityControls(entity, snapshot).catch(error => { failure = String(error) })
    }
})
entities.behavior("companion", "spawn", ({entity}) => {
    entity.setData({value: "companion"}, (_, error) => {
        check(error === null, "entity data write failed")
        count("spawn")
    })
})
entities.behavior("companion", "damage", ({snapshot}) => {
    check(snapshot.amount > 0, "damage snapshot is missing")
    count("damage")
})
entities.behavior("companion", "unload", ({snapshot}) => {
    check(snapshot.reason === "unloaded_to_chunk", "unexpected unload reason")
    count("entity_unload")
})
entities.behavior("companion", "remove", ({snapshot}) => {
    check(snapshot.reason === "discarded", "unexpected removal reason")
    count("entity_remove")
})
entities.behavior("companion", "equipment_change", ({entity, snapshot}) => {
    check(entity === entities.get(snapshot.dimension, snapshot.entity), "equipment hook lost its entity handle")
    if (snapshot.slot === "chest" && snapshot.item.id === "minecraft:iron_chestplate" && snapshot.previous.count === 0) {
        count("equipment_change")
    }
})
entities.behavior("companion", "effect_apply", ({snapshot}) => {
    if (snapshot.effect.id === "minecraft:speed") {
        check(snapshot.effect.duration === -1 && snapshot.effect.amplifier === 1, "effect hook lost its options")
        count("effect_apply")
    }
})
entities.on("javet_content_test:companion", "effect_remove", event => {
    if (event.effect.id === "minecraft:speed") count("effect_remove")
})
entities.behavior("companion", "effect_expire", ({snapshot}) => {
    if (snapshot.effect.id === "minecraft:water_breathing") count("effect_expire")
})
entities.behavior("companion", "mount_attempt", ({snapshot}) => {
    check(snapshot.vehicle.id === "minecraft:minecart", "mount hook lost its vehicle")
    count("mount_attempt")
})
entities.behavior("companion", "dismount_attempt", ({snapshot}) => {
    check(snapshot.vehicle.id === "minecraft:minecart", "dismount hook lost its vehicle")
    count("dismount_attempt")
})

statusEffects.behavior("focus", "apply", ({effect, entity, snapshot}) => {
    check(effect === statusEffects.type(snapshot.effect.id) && entity === entities.get(snapshot.dimension, snapshot.entity),
        "custom effect lost its reusable handles")
    count("focus_apply")
})
statusEffects.behavior("focus", "tick", ({snapshot}) => {
    if (snapshot.effect.duration === -1) check(snapshot.effect.amplifier === 1, "incorrect effect tick snapshot")
    count("focus_tick")
})
statusEffects.behavior("focus", "remove", () => count("focus_remove"))
statusEffects.behavior("focus", "expire", () => count("focus_expire"))

/** @param {import("../../../../../../../modules/scripting/src/main/resources/assets/kasuga_lib/scripting/game").ScriptEntity} entity */
async function verifyEffectRemoval(entity) {
    check(await operation(done => entity.removeEffect("javet_content_test:focus", done)), "could not remove the custom effect")
    check(await operation(done => entity.addEffect("javet_content_test:focus", {duration: 8}, done)), "could not reapply the custom effect")
}

/**
 * @param {import("../../../../../../../modules/scripting/src/main/resources/assets/kasuga_lib/scripting/game").ScriptEntity} entity
 * @param {import("../../../../../../../modules/scripting/src/main/resources/assets/kasuga_lib/scripting/game").LivingEntitySnapshot} snapshot
 */
async function verifyEntityControls(entity, snapshot) {
    /** @type {readonly import("../../../../../../../modules/scripting/src/main/resources/assets/kasuga_lib/scripting/game").PlayerSnapshot[]} */
    const players = await operation(done => entities.players(done))
    const target = players.find(player => player.dimension === snapshot.dimension)
    if (!target) throw Error("Test player is missing")
    check(await operation(done => entity.isAiEnabled(done)), "custom entity AI was disabled")
    check(await operation(done => entity.setAiEnabled(false, done)), "could not disable AI")
    check(!(await operation(done => entity.isAiEnabled(done))), "AI setting did not take effect")
    check(!(await operation(done => entity.navigation(done))).active, "expected idle navigation")
    check(!(await operation(done => entity.stopNavigation(done))), "idle navigation reported an active path")
    check(await operation(done => entity.setTarget(target.entity, done)), "could not set the mob target")
    check((await operation(done => entity.target(done)))?.entity === target.entity, "incorrect mob target")
    check(await operation(done => entity.clearTarget(done)) && (await operation(done => entity.target(done))) === null,
        "could not clear the mob target")

    check(!(await operation(done => entity.setEquipment("chest", "minecraft:stick", 1, done))), "accepted an invalid armor item")
    check(await operation(done => entity.setEquipment("chest", "minecraft:iron_chestplate", 1, done)), "could not equip armor")
    check((await operation(done => entity.equipment("chest", done))).id === "minecraft:iron_chestplate", "incorrect equipment")
    check(await operation(done => entity.setEquipment("offhand", "minecraft:stick", 2, done)), "could not equip the offhand")
    check(await operation(done => entity.clearEquipment("offhand", done))
        && (await operation(done => entity.equipment("offhand", done))).count === 0, "could not clear the offhand")

    check(await operation(done => entity.addEffect("minecraft:speed",
        {duration: -1, amplifier: 1, ambient: true, particles: false}, done)), "could not apply an infinite effect")
    /** @type {readonly import("../../../../../../../modules/scripting/src/main/resources/assets/kasuga_lib/scripting/game").EntityEffectSnapshot[]} */
    const effects = await operation(done => entity.effects(done))
    const speed = effects.find(effect => effect.id === "minecraft:speed")
    check(speed?.duration === -1 && speed.amplifier === 1 && speed.ambient && !speed.particles && !speed.icon,
        "incorrect status effect snapshot")
    check(await operation(done => entity.removeEffect("minecraft:speed", done)), "could not remove speed")
    check(await operation(done => entity.addEffect("minecraft:night_vision", {duration: -1}, done))
        && await operation(done => entity.clearEffects(done))
        && (await operation(done => entity.effects(done))).length === 0, "could not clear status effects")
    check(await operation(done => entity.addEffect("minecraft:water_breathing", {duration: 3}, done)),
        "could not apply a temporary effect")
    check(await operation(done => entity.addEffect("minecraft:fire_resistance", {duration: -1}, done)),
        "could not apply a persistent effect")
    const focus = statusEffects.type("javet_content_test:focus")
    const registered = await operation(done => focus.get(done))
    check(registered.id === focus.id() && registered.color === 0xa1b2c3 && registered.category === "beneficial",
        "custom effect registry metadata was lost")
    /** @type {readonly import("../../../../../../../modules/scripting/src/main/resources/assets/kasuga_lib/scripting/game").EffectTypeSnapshot[]} */
    const types = await operation(done => statusEffects.list(done))
    check(types.some(type => type.id === focus.id()), "registered custom effect is missing from the listing")
    check(await operation(done => entity.addEffect(focus.id(), {duration: -1, amplifier: 1}, done)),
        "could not apply the custom effect")

    const spawned = await operation(done => entities.spawn(snapshot.dimension, "minecraft:minecart",
        snapshot.x + 3, snapshot.y, snapshot.z, done))
    const cart = entities.get(spawned.dimension, spawned.entity)
    check(!(await operation(done => entity.mount(entity, done))), "allowed the entity to mount itself")
    check(await operation(done => entity.mount(cart, done)), "could not mount the minecart")
    /** @type {import("../../../../../../../modules/scripting/src/main/resources/assets/kasuga_lib/scripting/game").EntityRiding} */
    const cartRide = await operation(done => cart.riding(done))
    check((await operation(done => entity.riding(done))).vehicle?.entity === spawned.entity
        && cartRide.passengers.some(passenger => passenger.entity === snapshot.entity),
    "ride was missing on either the vehicle or rider")
    check(await operation(done => entity.dismount(done))
        && (await operation(done => entity.riding(done))).vehicle === null, "could not dismount")
    await operation(done => cart.discard(done))
    count("entity_controls")
}

items.behavior("gadget", "inventory_tick", ({item, slot, snapshot}) => {
    check(item === items.type("javet_content_test:gadget"), "item handle is not pooled")
    check(slot === items.slot(snapshot.player, snapshot.slotIndex) && !snapshot.selected,
        "inventory tick lost its off-hand slot")
    count("inventory_tick")
})
items.behavior("gadget", "use", ({slot, snapshot}) => {
    check(slot === items.slot(snapshot.player, 40) && snapshot.hand === "off_hand", "item use lost its off-hand slot")
    count("item_use")
})
items.behavior("gadget", "craft", ({slot}) => {
    check(slot === null, "a crafting callback should not report a slot")
    count("craft")
})
for (const name of ["document", "mist_bucket"]) {
    items.behavior(name, "use", ({item, slot, snapshot}) => {
        check(item === items.type("javet_content_test:" + name) && snapshot.hand === "off_hand"
            && slot === items.slot(snapshot.player, 40), "Registered item use lost the reusable item or slot")
        count(name + "_use")
    })
}
items.behavior("mist_bucket", "inventory_tick", ({slot, snapshot}) => {
    check(slot === items.slot(snapshot.player, 40), "Fluid bucket inventory tick lost the off-hand slot")
    count("mist_bucket_inventory_tick")
})
for (const hook of /** @type {const} */ (["use_start", "use_tick", "use_stop", "finish"])) {
    items.behavior("channeler", hook, ({item, slot, snapshot}) => {
        check(item === items.type("javet_content_test:channeler") && snapshot.hand === "off_hand"
            && slot === items.slot(snapshot.player || "", 40), "held use lost its item or off-hand slot")
        count("channeler_" + hook)
    })
}
const cancelled = items.behavior("marker", "craft", () => { failure = "removed subscription still ran" })
check(Game.events().off(cancelled), "behavior subscription could not be removed")
items.behavior("marker", "craft", () => count("block_item_craft"))

/**
 * @template Value
 * @param {(done: import("../../../../../../../modules/scripting/src/main/resources/assets/kasuga_lib/scripting/game").Done<Value>) => void} invoke
 * @returns {Promise<Value>}
 */
function operation(invoke) {
    return new Promise((resolve, reject) => invoke((...result) => {
        if (result[1] === null) resolve(result[0])
        else reject(Error(result[1]))
    }))
}

blocks.behavior("locker", "inventory_change", ({block, inventory, snapshot}) => {
    check(inventory === block.inventory() && snapshot.changedSlots.length > 0, "change hook lost inventory or slots")
    if (snapshot.changedSlots.some(slot => slot.slot === 1 && slot.count === 3)) count("locker_transfer")
    if (snapshot.changedSlots.some(slot => slot.slot === 0 && slot.id === "minecraft:apple")) count("locker_hopper")
})
blocks.behavior("locker", "inventory_open", ({block, inventory, snapshot}) => {
    check(inventory === block.inventory() && snapshot.type === "minecraft:generic_9x1" && snapshot.slots === 45,
        "invalid block menu open payload")
    count("locker_open")
})
blocks.behavior("locker", "inventory_close", ({block, inventory, snapshot}) => {
    check(inventory === block.inventory() && snapshot.type === "minecraft:generic_9x1", "invalid block menu close payload")
    count("locker_close")
})
Game.events().on("menu.open", event => {
    if (event.type === "minecraft:generic_9x1") count("menu_open")
})
Game.events().on("menu.close", event => {
    if (event.type === "minecraft:generic_9x1") count("menu_close")
})

blocks.behavior("locker", "use", async ({block, snapshot}) => {
    try {
        const player = snapshot.player
        const inventory = block.inventory()
        const source = items.slot(player, 2)
        const target = inventory.slot(1)
        const sided = block.inventory("up")
        check(inventory === items.blockInventory(snapshot.dimension, snapshot.x, snapshot.y, snapshot.z)
            && sided === items.blockInventory(snapshot.dimension, snapshot.x, snapshot.y, snapshot.z, "up")
            && target.inventory() === inventory && source === items.playerInventory(player).slot(2),
        "inventory and slots must reuse address handles")
        check(await operation(done => inventory.size(done)) === 9, "invalid storage size")
        check((await operation(done => items.menu(player, done)))?.type === "minecraft:generic_9x1", "no native menu")
        check(await operation(done => source.set("javet_content_test:gadget", 4, done)), "invalid initialization")
        check(await operation(done => source.setData({owner: "content test"}, done)), "could not set item data")
        check(await operation(done => source.transferTo(target, 3, done)) === 3, "invalid transferred amount")
        check((await operation(done => source.get(done))).count === 1
            && (await operation(done => target.get(done))).count === 3, "invalid slot counts after transfer")
        check(JSON.stringify(await operation(done => target.getData(done))) === '{"owner":"content test"}',
            "transfer did not preserve the item data")
        check(await operation(done => target.transferTo(target, 1, done)) === 0, "self-transfer changed a slot")
        const automation = sided.slot(3)
        check(await operation(done => automation.insert("minecraft:carrot", 4, true, done)) === 4
            && (await operation(done => automation.get(done))).count === 0, "simulated insert changed the slot")
        check(await operation(done => automation.insert("minecraft:carrot", 4, false, done)) === 4
            && (await operation(done => automation.extract(3, true, done))).count === 3
            && (await operation(done => automation.get(done))).count === 4, "invalid sided insert or simulated extract")
        check((await operation(done => automation.extract(3, false, done))).count === 3
            && (await operation(done => automation.get(done))).count === 1, "invalid sided extraction")
        check(await operation(done => items.closeMenu(player, done)), "script could not close the native menu")
        check(await operation(done => inventory.open(player, done)), "script could not open the block inventory")
        check(await operation(done => items.closeMenu(player, done)), "script could not close the new menu")
        count("locker_exercised")
    } catch (error) {
        failure = String(error)
    }
})

commands.register("javet_content_probe", 0, ({invocation}) => {
    commands.reply(invocation, JSON.stringify({hooks, failure, deviceId}), true, () => {})
})

commands.bind("options", source => {
    const {direction, limit, verbose} = source.values
    check(source.name === "javet_content_test:options" && source.player === source.entity && source.permission >= 2,
        "Native command source snapshot is incomplete")
    if (direction === "east") {
        check(limit === undefined && verbose === undefined && source.arguments === "east", "Omitted native parameters were present")
        count("native_optional")
    } else {
        check(direction === "north" && limit === 3 && verbose === true && source.arguments === "north 3 true",
            "Alias failed to parse its native command parameters")
        count("native_alias")
    }
    commands.reply(source.invocation, "Script command accepted", true, () => {})
}, request => {
    check(request.parameter === "direction" && request.remaining === "n", "Invalid native suggestion request")
    commands.suggest(request.invocation, ["north", "east"], (completed, error) => {
        check(error === null && completed === true, "Could not respond to native argument completion")
    })
})

Game.events().intercept("command.before", "minecraft:seed", event => {
    check(event.root === "seed" && event.command === "seed" && event.permission >= 2, "Invalid vanilla command interception")
    count("command_intercept")
})

async function verifyDevices() {
    try {
        const deviceTypes = devices.types()
        check(deviceTypes.includes("javet_content_test:ledger"),
            `registered device type is missing: ${JSON.stringify(deviceTypes)}`)
        const device = await operation(done => devices.create("javet_content_test:ledger", done))
        deviceId = device.id()
        check(device === devices.get(deviceId), "device handles are not reused")
        check((await operation(done => device.get(done))).data.revision === 0, "device initial data was not installed")
        check(await operation(done => device.setData({revision: 1}, done)), "device data update failed")
        check((await operation(done => device.get(done))).data.revision === 1, "device data update was not visible")
        const owner = {device: deviceId, group: "test"}
        const sameOwner = {group: "test", device: deviceId}
        check(await operation(done => device.addAttribute("javet_content_test:owner", owner, done)),
            "device attribute could not be added")
        check(!(await operation(done => device.addAttribute("javet_content_test:owner", sameOwner, done))),
            "a second JSON spelling of the same owner added a duplicate attribute")
        /** @type {readonly ScriptDevice[]} */
        const matches = await operation(done => devices.findByAttribute("javet_content_test:owner", sameOwner, done))
        check(matches.some(match => match.id() === deviceId), "indexed device attribute query failed")
        check((await operation(done => device.attributes(done))).length === 1, "device attribute snapshot is incomplete")
        check(await operation(done => device.removeAttribute("javet_content_test:owner", sameOwner, done)),
            "device attribute could not be removed")
        check((await operation(done => devices.findByAttribute("javet_content_test:owner", owner, done))).length === 0,
            "removed device attribute remained in the index")
        check(await operation(done => device.addAttribute("javet_content_test:owner", owner, done)),
            "device attribute could not be restored")
        check(await operation(done => device.addAttribute("javet_content_test:session", true, done)),
            "transient device attribute could not be added")
        /** @type {readonly ScriptDevice[]} */
        const listed = await operation(done => devices.list(done))
        check(listed.some(entry => entry.id() === deviceId),
            "created device was missing from the global device list")
        const other = await operation(done => devices.create("javet_content_test:ledger", done))
        const graph = devices.graph("rail_links")
        check(graph === devices.graph("rail_links"), "Graph handle identity changed")
        await operation(done => graph.replace({nodes: [deviceId, other.id()], edges: [
            {from: deviceId, to: other.id(), cost: 3}
        ]}, done))
        const route = await operation(done => graph.path(deviceId, other.id(), done))
        check(route?.cost === 3 && route.devices[0] === device && route.devices[1] === other,
            "Native shortest path did not resolve the script device handles")
        check((await operation(done => graph.topology(done))).ordered[0] === device, "Wrong graph dependency order")
        await operation(done => other.remove(done))
        check(await operation(done => graph.path(deviceId, other.id(), done)) === null, "Deleted vertex is still reachable")
        count("device_api")
    } catch (error) {
        failure = String(error)
    }
}

/** @param {import("../../../../../../../modules/scripting/src/main/resources/assets/kasuga_lib/scripting/game").CommandInvocation} source */
async function verifyGameplay(source) {
    try {
        const gameplay = Game.gameplay()
        const recipeId = "javet_content_test:gadget_from_stick"
        const lootId = "javet_content_test:test_gifts"
        const recipe = await operation(done => gameplay.recipe(recipeId, done))
        check(JSON.stringify(recipe).includes("javet_content_test:gadget")
            && (await operation(done => gameplay.recipes("javet_content_test", 8, done))).includes(recipeId),
        "generated recipe did not load")
        const matches = await operation(done => gameplay.tag("minecraft:item", "javet_content_test:test_items", 8, done))
        check(matches.includes("minecraft:apple") && matches.includes("javet_content_test:gadget"), "generated tag did not load")
        check((await operation(done => gameplay.lootTables("javet_content_test", 8, done))).includes(lootId),
            "generated loot table did not load")
        const [x, y, z] = source.position
        const crafted = await operation(done => gameplay.matchCrafting(source.dimension, 2, 2,
            [null, null, null, {id: "minecraft:stick"}], done))
        check(crafted?.id === recipeId && crafted.result.id === "javet_content_test:gadget"
            && crafted.remaining.length === 4, "Native crafting probe returned the wrong result")
        const origin = blocks.at(source.dimension, Math.floor(x), Math.floor(y) + 4, Math.floor(z))
        check(await operation(done => gameplay.placeBlockFeature(source.dimension, "javet_content_test:marker_feature",
            origin.x(), origin.y(), origin.z(), done)), "Could not place declared block feature")
        check((await operation(done => origin.get(done))).id === "minecraft:gold_block", "Feature placed the wrong block")
        check((await operation(done => blocks.at(source.dimension, origin.x(), origin.y() + 1, origin.z()).get(done))).id
            !== "minecraft:diamond_block", "Feature ignored its predicate")
        check(await operation(done => origin.set("javet_content_test:animated", done)), "Could not place the animated block")
        const animation = await operation(done => origin.animation(done))
        check(animation?.id === "javet_content_test:script_model",
            `Script block did not bind its declared state machine: ${JSON.stringify(animation)}`)
        check(await operation(done => origin.setAnimationParameter("javet_content_test:script_model/start", true, done)),
            "Could not set a declared block animation parameter")
        await operation(done => Game.tasks().after(3, done))
        check((await operation(done => origin.animation(done)))?.states.base === "working", "Block FSM did not transition")
        await operation(done => origin.destroy(false, done))
        let vetoed = false
        try {
            await operation(done => entities.spawn(source.dimension, "minecraft:bee", x, y + 3, z, done))
        } catch (error) {
            vetoed = String(error).includes("Entity spawn was rejected")
        }
        check(vetoed, "Script rule did not veto the native spawn")
        const loot = await operation(done => gameplay.rollLoot(source.dimension, lootId, x, y, z, "", done))
        check(loot.length === 1 && loot[0].id === "minecraft:apple" && loot[0].count === 1, "generated loot did not roll")
        const actor = source.player
        check(actor !== undefined, "loot test has no player source")
        if (actor !== undefined) {
            const tree = await operation(done => commands.treeAs(actor, "ksg_options", 32, done))
            check(tree.nodes.length === 0, "Command tree ignored the player's operator level")
            const generic = await operation(done => gameplay.rollLoot(source.dimension, "javet_content_test:test_generic", x, y, z, {
                subject: actor, lastDamagePlayer: actor, attacker: actor, directAttacker: actor, damageType: "minecraft:generic",
                tool: "minecraft:stick", explosionRadius: 1
            }, done))
            check(generic.length === 1 && generic[0].id === "minecraft:carrot", "explicit loot context did not roll")
            const slot = items.slot(actor, 7)
            const document = items.slot(actor, 8)
            const text = {"javet_content_test:document_title": "Script document"}
            await operation(done => document.set("javet_content_test:document", 1, done))
            check(await operation(done => document.setComponent("kasuga_lib:document_components", text, done)),
                "Script document component was rejected")
            check(JSON.stringify(await operation(done => document.component("kasuga_lib:document_components", done)))
                === JSON.stringify(text), "Document text did not round-trip through the persistent codec")
            const kind = items.type("javet_content_test:channeler")
            await operation(done => slot.set(kind.id(), 2, done))
            check((await operation(done => slot.componentIds(done))).includes("javet_content_test:charge")
                && (await operation(done => slot.component("javet_content_test:charge", done))).energy === 4,
            "Custom default component did not reach the native stack")
            await operation(done => slot.setComponent("javet_content_test:charge", {energy: 9, flags: [true, null]}, done))
            await operation(done => slot.setComponent("minecraft:custom_name", JSON.stringify({text: "Charged item"}), done))
            check(JSON.stringify(await operation(done => slot.component("minecraft:custom_name", done))).includes("Charged item"),
                "Vanilla component could not be decoded and set")
            let invalid = false
            try {
                await operation(done => slot.setComponent("minecraft:max_stack_size", 1, done))
            } catch (problem) {
                invalid = String(problem).includes("Count exceeds")
            }
            check(invalid && (await operation(done => slot.get(done))).count === 2, "Invalid component mutation changed the stack")
            check(await operation(done => slot.removeComponent("minecraft:custom_name", done)) &&
                await operation(done => slot.component("minecraft:custom_name", done)) === null, "Native component was not removed")
            await operation(done => kind.setCooldown(actor, 40, done))
            check(await operation(done => kind.cooldown(actor, done)) > 0, "Could not read native item cooldown")
            await operation(done => kind.setCooldown(actor, 0, done))
            check(await operation(done => kind.cooldown(actor, done)) === 0, "Native cooldown was not cleared")

            const drop = await operation(done => kind.drop(source.dimension, x + 0.25, y + 2, z, 2, done))
            check(drop === entities.get(source.dimension, drop.uuid()), "Dropped item did not reuse the entity handle")
            await operation(done => drop.setPickupTarget(actor, done))
            await operation(done => drop.setPickupDelay(60, done))
            await operation(done => drop.setDroppedItem("minecraft:diamond", 3, done))
            const dropped = await operation(done => drop.droppedItem(done))
            check(dropped.stack.id === "minecraft:diamond" && dropped.stack.count === 3
                && dropped.target === actor && dropped.pickupDelayed, "Native dropped stack state did not update")
            await operation(done => drop.discard(done))
        }
        const alias = await operation(done => commands.tree("ksg_options_alias", 1, done))
        check(alias.nodes.length === 0, "Console can see a player-only command")
        /** @type {import("../../../../../../../modules/scripting/src/main/resources/assets/kasuga_lib/scripting/game").CommandTree} */
        const timeTree = await operation(done => commands.tree("time", 64, done))
        check(timeTree.nodes.some(node => node.path.join(" ") === "time query daytime" && node.executable),
            "Command tree missed the native time command")
        const intercepted = await operation(done => commands.execute("seed", done))
        check(!intercepted.success && intercepted.messages.length === 0, "Intercepted vanilla command still ran")
        check((await operation(done => gameplay.entries(
            "minecraft:worldgen/configured_feature", "javet_content_test", 8, done))).includes("javet_content_test:test_feature"),
        "generated configured feature did not load")
        check((await operation(done => gameplay.entries(
            "minecraft:dimension_type", "javet_content_test", 8, done))).includes("javet_content_test:workshop"),
        "generated dimension type did not load")
        const panel = blocks.at(source.dimension, Math.floor(x), Math.floor(y) + 3, Math.floor(z))
        check(await operation(done => panel.set("javet_content_test:wet_panel", done)), "Could not place dry test panel")
        const geometry = await operation(done => panel.shape("outline", done))
        check(geometry.length === 1 && geometry[0][4] === 0.5, "Outline shape returned incorrect block units")
        check((await operation(done => panel.shape("collision", done)))[0][4] === 0.25, "Collision did not honor the static shape")
        check(await operation(done => panel.placeFluid("minecraft:water", done)), "Waterlogging via native fluid container failed")
        const wet = await operation(done => panel.fluid(done))
        check(wet?.id === "minecraft:water" && wet.source && wet.amount === 8
            && (await operation(done => panel.shape("collision", done))).length === 0, "Waterlogged shape or fluid state did not update")
        const bucket = await operation(done => panel.pickUpFluid(done))
        check(bucket?.id === "minecraft:water_bucket" && await operation(done => panel.fluid(done)) === null
            && (await operation(done => panel.shape("collision", done)))[0][4] === 0.25,
        "Fluid pickup did not restore the dry native shape")
        await operation(done => panel.destroy(false, done))
        const fluids = Game.fluids()
        const mist = fluids.type("javet_content_test:mist")
        check(fluids.types("javet_content_test", 8).includes("javet_content_test:mist_flowing")
            && mist === fluids.type(mist.id()), "Fluid registry or handle identity was incorrect")
        const fluid = await operation(done => mist.get(done))
        check(fluid.type === mist.id() && fluid.density === 1300 && fluid.viscosity === 2200 && fluid.light === 4
            && fluid.bucket === "javet_content_test:mist_bucket" && fluid.source, "Custom fluid properties did not reach NeoForge")
        check(await operation(done => mist.place(panel.dimension(), panel.x(), panel.y(), panel.z(), done)),
            "Native liquid block was not placeable")
        check((await operation(done => panel.fluid(done)))?.id === mist.id(), "Placed fluid did not reach the native level")
        check((await operation(done => panel.pickUpFluid(done)))?.id === fluid.bucket, "Fluid block did not return the native bucket")

        const host = Game.host()
        const info = host.info()
        const resources = Game.resources()
        check(info.side === "server" && info.package === "javet_content_test" && info.staticContent && info.minecraft.length > 0,
            "host metadata did not describe the package")
        check(resources.exists("register.js") && resources.list("").includes("server.js")
            && resources.readText("register.js").includes("GameRegistry.block")
            && resources.readBase64("register.js").length > 0, "the package resource root was not accessible")
        const create = Game.create()
        check(create.available() === (host.modVersion("create") !== null), "optional Create adapter state did not match the mod list")
        if (create.available()) {
            const trains = await operation(done => create.trains(8, done))
            const tracks = await operation(done => create.trackNetworks(8, done))
            check(Array.isArray(trains.trains) && Array.isArray(tracks.networks), "Create snapshots did not load")
            const track = create.trackAt(origin.dimension(), origin.x(), origin.y(), origin.z())
            check(track.block() === origin, "Create did not reuse the vanilla block handle")
            await operation(done => origin.set("create:track", done))
            const alignment = await operation(done => track.align(1, 0, 0, done))
            check(alignment !== null && alignment.material === "create:andesite" && alignment.axis?.length === 3,
                "Create track geometry was not available")
            await operation(done => origin.destroy(false, done))
        } else {
            try {
                await operation(done => create.trains(8, done))
                check(false, "Create query succeeded without Create loaded")
            } catch (error) {
                check(String(error).includes("Create integration is not loaded"), "Create did not report its unavailable state")
            }
        }
        count("gameplay_api")
    } catch (error) {
        if (!failure) failure = String(error)
    }
}

commands.register("javet_content_verify_host", 0, source => {
    const {invocation} = source
    commands.reply(invocation, "Verifying script host", true, () => {})
    verifyDevices()
    verifyGameplay(source)
    const tasks = Game.tasks()
    const workflow = tasks.workflow("coverage")
    check(workflow === tasks.workflow("coverage"), "Workflow handle identity changed")
    workflow.onDue(async event => {
        try {
            check(event.stage === "prepare" && Number.isSafeInteger(event.revision) && event.revision > 0, "Wrong workflow stage")
            check(!(await operation(done => workflow.transition(0, "invalid", 1, {}, done))), "Stale workflow write succeeded")
            check(await operation(done => workflow.finish(event.revision, done)), "Could not finish the workflow")
            const completed = await operation(done => workflow.get(done))
            check(completed?.due === null && completed.revision > event.revision, "Wrong completed workflow snapshot")
            count("workflow")
        } catch (error) {
            if (!failure) failure = String(error)
        }
    })
    workflow.transition(0, "prepare", 3, {value: 1}, (changed, error) => {
        check(error === null && changed, "Could not persist workflow stage")
    })
    const cancelledTask = tasks.after(5, () => check(false, "A cancelled task ran"))
    check(tasks.cancel(cancelledTask) && !tasks.cancel(cancelledTask), "Task cancellation is not idempotent")
    const once = tasks.after(2, (event, error) => {
        check(error === null && event.id === once && event.tick >= 0, "Invalid one-shot task event")
        count("one_shot_task")
    })
    const timer = tasks.every(2, event => {
        check(event.id === timer && event.tick >= 0, "Invalid repeating task event")
        count("repeat_task")
        if (hooks.repeat_task === 2) check(tasks.cancel(timer), "Could not cancel repeating task")
    })
})

commands.register("javet_content_delete_device", 0, async ({invocation}) => {
    try {
        const device = devices.get(deviceId)
        check(await operation(done => device.remove(done)), "Could not remove the script device")
        check(!(await operation(done => device.remove(done))), "Removing an absent device succeeded")
        check(!(await operation(done => devices.list(done))).includes(device), "Removed device remained in the live list")
        check((await operation(done => devices.findByAttribute("javet_content_test:owner",
            {group: "test", device: deviceId}, done))).length === 0, "Removed device remained in the attribute index")
        count("device_deleted")
    } catch (error) {
        if (!failure) failure = String(error)
    }
    commands.reply(invocation, "Device deletion finished", true, () => {})
})

commands.bind("operations", source => {
    if (source.branch.join(" ") === "station set") {
        check(source.values.index === 4 && source.arguments === "4", "Subcommand arguments were not parsed")
        if (source.player === undefined) throw Error("Expected a player")
        commands.hasPermission("operations", source.player, (allowed, error) => {
            check(error === null && allowed === true, "NeoForge permission node denied the command")
            count("native_branch_set")
        })
    } else {
        check(source.branch.join(" ") === "station" && source.arguments === "", "Parent subcommand lost its handler")
        count("native_branch_parent")
    }
})
Game.events().on("server.stopping", event => console.log("SCRIPT_SERVER_STOPPING", event.tick))
Game.events().on("server.stopped", event => console.log("SCRIPT_SERVER_STOPPED", event.tick))
Game.events().on("server.started", () => count("server_started"))
