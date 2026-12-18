# Game Scripting API

The Lattice scripting runtime lets JavaScript content packages register content, react to game events, and call world services. This page keeps setup, entry organization, and runtime boundaries. Full script-object and option types are in the bundled [game.d.ts](../../modules/scripting/src/main/resources/assets/lattice/scripting/game.d.ts); Java host types are documented in [Javadoc](https://lib.kycraft.cn/en/docs/reference/README).

## Install and configure entries

Place a script package at config/lattice/script-content/<package directory>/ and add scripts/package.toml at its root:

    name = "workshop"
    engine = "lattice_javet:javet"

    [entry]
    register = ["register"]
    server = ["server"]
    client = ["client"]

The register entry declares content during startup. The server and client entries run on their respective logical sides. Packages that communicate across sides should use the same name on both. The Javet engine also requires the lattice_javet companion mod.

## Minimal usage

Entry scripts obtain runtime facades from Game. This example opens a form when a player joins and stores the result in world data:

    // @ts-check
    /// <reference path="../types/game.d.ts" />

    Game.events().on("player.join", event => {
      Game.forms().open(event.player, {
        title: "Preferences",
        fields: [{ id: "preferred", type: "toggle" }]
      }, (answer, error) => {
        if (error !== null || answer.status !== "submitted") return
        Game.data().set("prefs/" + event.player, {
          preferred: answer.values.preferred
        }, () => {})
      })
    })

Declare custom content in the register entry. Relative IDs use the namespace from the package name:

    GameRegistry.block("beacon", { hardness: 3, light: 10 })
    GameRegistry.item("battery", { maxStackSize: 16 })

Static registration runs at startup, so adding a new registered ID or changing the package requires restarting the instance. Behavior entries can be reloaded with /reload.

## Available capabilities

| Area | Overview |
| --- | --- |
| Content registration | Blocks, items, fluids, entities, effects, sounds, menus, devices, commands, recipes, and data resources |
| Game objects | Query chunks, blocks, entities, players, inventories, world data, and dimensions |
| Events and tasks | Subscribe to lifecycle and game events, schedule delayed work, and release callbacks on shutdown |
| Client | HUD, forms, screens, cameras, scenes, models, lights, post-processing, and spatial audio |
| Multiplayer | Messages, request-response calls, and form submissions between client and server packages |
| Integrations | Data-driven blocks, FSM, Create devices, and Lattice scene features |

Use game.d.ts for exact object names, option fields, and callback data. For Java-side lifecycle and host implementation, see [ScriptRuntime](https://lib.kycraft.cn/en/docs/reference/README?type=cn.kycraft.lattice.scripting.ScriptRuntime), [ScriptGame](https://lib.kycraft.cn/en/docs/reference/README?type=cn.kycraft.lattice.scripting.game.ScriptGame), and [ScriptGameRegistry](https://lib.kycraft.cn/en/docs/reference/README?type=cn.kycraft.lattice.scripting.game.ScriptGameRegistry) in Javadoc.

## Runtime boundaries

- Each package owns API objects and an execution thread. Handles and callbacks from a package are invalid after it is closed or reloaded.
- Minecraft reads and writes run on the owning game thread; script callbacks run on the script thread. Asynchronous results use callbacks, with failures reported through an error argument or a thrown exception.
- Only installed packages can call the behavior exposed by those packages. Server scripts must validate messages, forms, and user input received from clients.
- Configuration, world events, and client features depend on the logical side and optional engine capabilities. Install the required entry and engine on the side that needs them.

## Related guides

- [Data-driven formats](data-driven/schema.md): define blocks, items, and animation content in JSON.
- [World displays and blueprints](world-display.md): add models, blueprints, and panels to scenes.
- [World-space lights](world-lights.md): use point, area, and volumetric lights in scenes and model assets.
- [Build and verification](verification.md): check modules and a real client run.
