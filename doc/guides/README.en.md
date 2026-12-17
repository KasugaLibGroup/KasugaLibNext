# Guides

This section holds recipes and examples for readers arriving with a concrete task: verifying builds, swapping outfits, composing world displays and lights, running offscreen multi-camera output, integrating model content and the Proxy Kernel, and walking through data-driven and Create multi-bogey carriage workflows.

Java method signatures and member descriptions live in [Javadoc](https://lib.kycraft.cn/en/docs/reference/README). These guides retain integration workflows, reusable examples, and data formats that need explanation.

| Page | Content |
| --- | --- |
| [Build and Verification Entries](verification.md) | Gradle tasks, standalone GL, client acceptance, and evidence boundaries |
| [Real-Asset Wardrobe Swap and MC Equipment Example](wardrobe-example.md) | RibbonDress texture/model swap, MC held items, client screenshots, and performance comparison |
| [Content Integration: Block and Item Model Resources](model-content.md) | blockstate variant rules, the placeholder model's role, the two item-model forms, three-step BEWLR setup, and the display transform table |
| [Integrating Content With the Proxy Kernel](proxy-integration.md) | Define ports, assemble a composition, register a session, attach automatically, manage lifecycle, and troubleshoot |
| [Blueprints and Nestable World Displays](world-display.md) | `WorldDisplayTarget`, `ModelDisplayTarget`, blueprint import, world panels, and nested display scenes |
| [World-Space Lights](world-lights.md) | Dynamic point lights, rectangular area lights, spherical volumetric lights, color temperature, and live-world demos |
| [Model Collision, Chunk Lifecycle, and Distant Rendering](world-model-collision-and-lod.md) | Animated entity collision, chunk unload/reattach lifecycle, Create contraption LOD, and verification entry points |
| [Offscreen Output and Multi-Camera Rendering](offline-rendering.md) | API, startup, and operating reference; standalone windows and FBO consumption |
| [Nebula Warp Flight Demo](nebula-demo.md) | Managed MRT, OBJ/PBR, volumetric smoke, shared camera clock, and 4K60 recording |
| [Website film capture](film-capture.en.md) | Dustlight, Gravity Reversal, Tidal and Homecoming: stages, frame clock, shader packs and FFmpeg output |
| [Data-driven getting started: from an empty directory to a moving block](data-driven/intro.md) | From an empty directory to a block that moves: the two phases, the minimal path, and common errors |
| [Path 1: adding content with data-driven files (organization and best practices)](data-driven/guide-content.md) | Add blocks, items, groups, state machines, and animation clips with JSON alone, without writing Java |
| [Extension guide: what you have to write Java for (How-to)](data-driven/guide-extension.md) | Custom TypeHandlers and adding capabilities to data-driven |
| [Multi-Bogey Train Carriages](create/multi-bogey-carriage.md) | Switches and configs, building a multi-bogey structure, curve tracking and derailing, and changing defaults from other mods |
| [Carriage Vertical Posture](create/carriage-posture.md) | The posture event, config limits, server-authoritative values, and client smoothing |
| [In-Game Tests With Testkit](testkit.md) | Single-instance and multiplayer skeletons, fixture saves, assertions and evidence, report reading, and common failures |
| [Modelling and asset formats](modelling.md) | Choosing model formats, loading, and runtime use |
| [Minecraft model components](mc-model-components.md) | Blockbench export data and game-side loading contract |
| [Shader DSL](shader-dsl.md) | Java and GraalJS shader definitions and build workflow |
| [Data-driven formats and extensions](data-driven/schema.md) | JSON schemas, block-state properties, shapes, and state-machine formats |
| [MMD and glTF ragdolls](mmd-ragdoll.md) | Asset configuration and in-game integration |
| [Built-in effects](builtin-effects.md) | Post-processing, water effects, spatial audio, and diagnostics |
| [PBR materials](pbr.md) | PMX material conversion and runtime use |
| [Game scripting](game-scripting.md) | Script packages, game-content registration, and behavior callbacks |
