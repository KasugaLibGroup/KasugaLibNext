# Minecraft Model Components v1

The v1 key below belongs to the standalone Blockbench plugin, not the Minecraft namespace. Use `lattice:` for Lattice resource IDs; keep the model extension key unchanged.

The Blockbench editing and preview plugin is maintained in the standalone repository [Lattice-BlockBenchPlugin](https://github.com/KasugaLibGroup/Lattice-BlockBenchPlugin); the data format and game-side loading behavior described here remain maintained in Lattice.

Adds a `lattice` object to existing model JSON files. This object does not replace the base model structure: native geometry, textures, hierarchy, display transforms, animations, and related data are still emitted verbatim by the original codecs. Removing `lattice` leaves the exact same base model; ordinary readers do not need to understand these components to load static geometry. Specific tools using strict validators that reject unknown fields need to be verified separately for acceptance.

| Model | Field location | Bone source |
|---|---|---|
| `.bbmodel` | Root `lattice` | Native outliner groups |
| Java block/item JSON | Root `lattice` | Extension `bones`; base `elements` unchanged |
| Bedrock geometry JSON | Each `minecraft:geometry[i].lattice` | Native bones + empty control bones from the extension |

```json
{
  "elements": [],
  "textures": {},
  "lattice": {
    "version": 1,
    "bones": [],
    "bindings": [],
    "emitters": []
  }
}
```

The example above shows placement only; complete editable projects, Java/Bedrock examples, and the JSON Schema live in `examples/model-components/`. Unknown fields inside the extension are preserved by the plugin. When the extension is absent, the legacy model loading path is used; unknown versions are preserved verbatim and blocked from editing in the plugin, and the game loader raises a version error.

## Bones and References

Each bone entry contains `id` (a stable project-local identifier; Blockbench uses UUIDs), `name` (the native bone name for this export), `parent` (parent ID or `null`), `pivot` (absolute rest pivot), and `components`. References are resolved by ID; during game loading they map to the `Bone` instances created for that load and are not cached across models. Names and IDs must be unique, and parent chains must be acyclic. Renaming a bone keeps references pointing to the original UUID.

All three extension targets use **Blockbench coordinates**: lengths in pixels, angles in degrees, and +Y up. The game entry converts pixels to 1/16 blocks and angles to radians. Bedrock native pivots negate X in the existing Bedrock loader; extension data is already in Blockbench coordinates and is not negated again. Rigid-body and particle-emitter `position` values are local offsets relative to their bound bone, and `rotation` values are local ZYX Euler angles. Java groups provide translation pivots only; native cube rotations continue to be expressed via `elements[].rotation`.

Java `bindings` map **zero-based indices** of the finally exported `elements` to bone IDs: `{"element":0,"bone":"arm-id"}`; `null` or an omitted binding follows the synthetic root. The mapping is generated in the codec's actual outliner traversal order rather than guessing by name, position, or `Cube.all` order. When inheriting a parent model's elements, its extension can be inherited; if a child model defines its own elements, the parent extension's index mappings are not inherited.

## Inverse Kinematics (IK)

IK is stored in a root-level `lattice.ik`: `asset` holds the skeleton-independent IK definition and `role_bindings` maps roles to bone IDs in this model. Create an IK asset in the plugin's IK sidebar; the plugin exports this structure and the game strictly parses and mounts it on the same skeleton.

```json
"ik": {
  "asset": {
    "format_version": 1,
    "units": {"length": "pixel", "angle": "degree"},
    "roles": ["base", "tip", "goal"],
    "chains": [{
      "id": "arm",
      "root": "base",
      "links": [{
        "role": "base", "type": "HINGE",
        "axis": [0, 0, 1], "reference_direction": [1, 0, 0],
        "min": -90, "max": 90
      }],
      "effector_role": "tip",
      "target_id": "goal_target",
      "solver": {
        "algorithm": "lattice:dls",
        "iterations": 32, "damping": 0.05,
        "max_translation_step": 4, "characteristic_length": 8,
        "variable_scales": [1], "seed_strategy": "current",
        "position_tolerance": 0.01, "orientation_tolerance": 0.01,
        "max_rotation_step": 45, "total_step_budget": 1056
      }
    }],
    "targets": [{
      "id": "goal_target", "mode": "POSITION",
      "source_kind": "BONE", "source_role": "goal"
    }],
    "diamonds": []
  },
  "role_bindings": {"base": "base", "tip": "top", "goal": "target"}
}
```

`links` are ordered from base to tip and must be contiguous ancestors of the effector bone, excluding the effector itself; a BONE target may lie on a driven bone itself or inside its subtree (including an empty control group parented under a driven bone), as long as the inter-chain dependency graph is acyclic and `asset.chains` is declared in topological order: if chain X's BONE target source bone is a driven bone of chain Y or any descendant of one, then X depends on Y and Y must appear before X in `asset.chains`; self-loops and cycles of any length are rejected, while unreferenced BONE targets do not create dependency edges. Each batch evaluates chains in `asset.chains` order and commits each chain before resolving later targets, so a downstream chain sees the newly committed pose of an upstream chain in the same frame (including the BONE target source bone, the target bone parent frame used by `constant_channels`, and the skeleton-root parent frame for root targets). Previously valid assets whose targets lie outside every driven bone subtree behave exactly as before. The game strictly validates `asset` format version, units, roles, chains, targets, and solver settings; lengths and tolerances are in pixels and angles in degrees, converted once to blocks and radians on load. Evaluation follows animation → IK → physics → attachments. The editor uses CCD and the game uses its solver backend, so exact pose-for-pose parity is not guaranteed near singular poses. Legacy per-bone `components.ik` and top-level `diamonds` remain readable for compatibility; new content should use `lattice.ik`.

### Per-channel Constant Sources on Targets

A `source_kind: "BONE"` target whose `mode` is not `LEGACY_DIRECTION` may optionally follow the goal bone on only some channels and take the rest from a fixed pose stored in the asset:

```json
"targets": [{
  "id": "goal_target", "mode": "POSE",
  "source_kind": "BONE", "source_role": "goal",
  "source_offset": {"position": [0, 0, 0], "orientation": [0, 0, 0, 1]},
  "constant_channels": {"px": false, "py": true, "pz": false, "rx": true, "ry": true, "rz": true},
  "constant_pose": {"position": [160, 320, 0], "orientation": [0, 0, 0.6, 0.8]},
  "mask": {"px": true, "py": true, "pz": true, "rx": true, "ry": true, "rz": true},
  "weights": {"position": 1, "orientation": 1}
}]
```

- `constant_channels` is a six-key boolean object (same shape as `mask`). When `px/py/pz` is `true`, that position axis comes from `constant_pose`; otherwise it follows the goal bone.
- Orientation is treated as one unit: `rx/ry/rz` must be all `true` (all three axes take `constant_pose.orientation`) or all `false` (follow the goal bone); mixed values are rejected.
- If any channel is `true`, `constant_pose` is required; otherwise `constant_pose` must be omitted. An all-`false` `constant_channels` is equivalent to omitting it.
- `source_offset` still applies to bone-derived channels; constant channels come entirely from `constant_pose`.
- `mask`/`weights` still only say whether a channel participates in the solve; they do not choose between constant and bone-following sources.
- Units match every JSON pose: positions in pixels and orientations as unit quaternions. For BONE `constant_channels`, `constant_pose` uses the same coordinate frame as the goal bone's (the bone bound to `source_role`) own position/rotation — the goal bone's parent frame (converted to solve space with the parent's current committed working absolute frame; when the goal bone is the skeleton root, the root's parent frame reconstructed from the current root absolute frame and the root bone's current local pose, not the static `rigToSolve`). Upstream chains committed earlier in the same batch are visible to this parent frame in the same frame. The target therefore follows the goal bone's parent when that parent moves/rotates (in typical exports the goal bone sits under the synthetic root, so this is the model placement frame) and does not follow the goal bone's own local motion within its parent. The existing `source_kind: "CONSTANT"` keeps its old convention: the rest frame of the IK skeleton root's parent (solve-space pose = `rigToSolve * constant_pose`, with `rigToSolve = preAbsolute[skeletonRoot] * inverse(bindLocal[skeletonRoot])`).

## Diamond Closure and Active Inputs

`asset.diamonds` in `lattice.ik` closes the endpoints of two IK chains onto a shared pin:

```json
"diamonds": [
  {"id": "valve-gear", "first_chain_id": "branch-a", "second_chain_id": "branch-b",
   "iterations": 64, "tolerance": 0.01}
]
```

`first_chain_id` and `second_chain_id` reference chain IDs in the same asset. Each chain may belong to at most one closure, and the two chains must be distinct. `iterations` is `1–256`, and `tolerance` is `0.000001–16` pixels. In the plugin's IK sidebar, expand "Advanced Settings" ("高级设置") and click "Diamond Closure Constraints…" ("菱形闭环约束…") to select branches and modify or remove closures, with Undo/Redo support. The midpoint of the two branch targets serves as the initial closure point, then the two fixed-length branches are solved alternately.

Crank rotation angles, slider strokes, and combination-lever cutoff positions may first be written actively by animations or a logic-side `PoseDriver`. IK then adjusts the permitted rotational degrees of freedom while preserving those active translations; do not simultaneously write rotation tracks to passive connecting rods. Setting both `min` and `max` of a pivot link to `[0,0,0]` locks its animated pose so only subsequent links rotate. Combination-lever position can come from an acceleration controller as an independent input instead of being back-solved from the closure.

The private QJ demo uses `qj.running` numeric keyframes: a 2-second wheel cycle, a cutoff input varying independently over 8 seconds, two diamond closures, and main-rod IK. Formulas in the original project are sampled into numeric tracks in the editor before export; the current game `.bbmodel` loader does not evaluate Molang formulas. Endpoints and visible geometry of this model must be compared through external fixtures; generic CCD and the game solver still do not guarantee element-by-element parity for arbitrary linkages.

## Rigid Bodies and Joints

At most one `components.physics` per bone:

```json
{
  "shape": "capsule", "mode": "rotation",
  "size": [1, 4, 1], "position": [0, 4, 0], "rotation": [0, 0, 0],
  "mass": 1, "linear_damping": 0.2, "angular_damping": 0.2,
  "friction": 0.5, "restitution": 0,
  "collision_group": 0, "non_collision_mask": 0,
  "parent_body": "parent-bone-id",
  "joint": {"rotation_min": [-45, -45, -45], "rotation_max": [45, 45, 45], "rotation_spring": [0, 0, 0]},
  "stiffness": 80, "gravity": [0, -156.8, 0]
}
```

`shape` is `sphere`, `box`, or `capsule`: spheres take `size.x` as radius, boxes take half-extents along all three axes, and capsules take `size.x` as radius and `size.y` as cylinder length (total height `y + 2x`). `mode` is `kinematic` (follows animation), `dynamic` (writes back position and rotation), or `rotation` (writes back rotation only). The game uses the existing `SkeletonDynamics`/Box3D integration; `parent_body` specifies the connected parent rigid body, anchored at this bone's pivot. Joints use the spherical cone/twist approximation supported by the current backend and do not claim full 6-DOF limits.

`stiffness` and per-bone `gravity` apply only to Blockbench spring previews, with `gravity` in pixels/s². They are meant for inspecting secondary bone inertia and damping; exact collision and parent-joint response are governed by the game runtime, where gravity comes from the active physics scene settings.

## Lights

Blockbench's "Lattice: Place Light" ("Lattice：放置光源") action creates a native Locator. Lights are stored in an optional `lights` array at the same level as `emitters`:

```json
"lights": [{
  "id": "lamp-id", "name": "lamp", "bone": "tail-id",
  "position": [0, 16, 0], "rotation": [0, 0, 0],
  "type": "area", "enabled": true, "color": "#55aaff",
  "intensity": 12, "range": 256, "width": 32, "height": 16,
  "two_sided": false, "density": 0.08, "anisotropy": 0
}]
```

Types are `point`, `area`, `volumetric`, and `spot`. A spot at zero rotation points along `+Z`; set `inner_angle` and `outer_angle` to cone half-angles in degrees (defaults: 15° and 25°). The outer angle must be greater than zero and less than 90°, and the inner angle can be zero but cannot exceed the outer angle. Set `"shadows": false` to disable model shadow casting for that spot. Colors are sRGB HEX and are converted to linear RGB on load. Optional `temperature` accepts `1000–40000` K; when present it overrides `color`, and deleting that field restores the HEX color. `position` is relative to the bound bone, and `rotation` uses local ZYX degrees; an area light at zero rotation faces `+Z` with its rectangular surface in the XY plane. `range`, `width`, and `height` are in pixels (`16` = `1` block). Medium density is per block, and anisotropy ranges from `-0.9` to `0.9`.

For a `spot`, `base_radius` gives the aperture radius in pixels. Set `"beam_profile": "gaussian"` to fade both the shaft and the surface footprint from the center out and soften scattering near the aperture. Use `"surface_lighting": false` for a scatter-only glow.

Spots and volumes accept `rain_density` (0–100 per block). The renderer interpolates linearly from `density` to `rain_density` using the world's rain strength. For example, `"density": 0.0006, "rain_density": 0.00195` makes the shaft more visible in rain. Omitting `rain_density` uses `density` in all weather.

Model instances automatically install the light module, sample bone transforms after the existing post-physics attachment update, and reuse `WorldLights`. Lights follow the model's root position and bone animation; unloading, resource reload, destruction, and world changes clean up their effect handles. Legacy models without `lights` keep their existing path. See [World-Space Lights](world-lights.en.md) for surface lighting and volumetric range, occlusion, and limitations.

## Particle Emitters

Particle emitters are zero-volume native Locators in the outliner that move with their parent bone and produce no triangles on export. Parameters are stored in the extension's `emitters` array:

```json
{
  "id": "emitter-id", "name": "exhaust", "bone": "tail-id",
  "position": [0, 8, 0], "rotation": [0, 0, 90],
  "enabled": true, "rate": 30, "max_particles": 256, "space": "world",
  "particle": {
    "texture": "minecraft:particle/flame",
    "lifetime": 1, "speed": 8, "spread": 15,
    "size": 1, "color": "#ff8844", "gravity": [0, -4, 0]
  }
}
```

`bone` may be `null` to indicate model root space. Emission points along the locator's local `+Y`, `spread` is the emission cone half-angle, speed and acceleration are in pixels/s and pixels/s², and `lifetime` is in seconds. `world` particles move independently after emission with acceleration in model world space; `local` particle coordinates and acceleration follow the emitter. Both the editor and the game use the specified color and texture ID; the game runtime updates on a fixed step and cleans up on model instance destruction, resource reload, and world changes.

Each emitter allows at most 4096 particles and an emission rate of at most 10000/s; fixed-step simulation caps catch-up when resuming from background stalls to prevent emitting a long backlog of particles at once. Saving, exporting, Undo, switching projects, and unloading all stop preview playback and release temporary resources; preview transforms are never written back into the model's authored bone rotations.
