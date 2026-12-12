# Nebula Warp Flight Demo

Nebula is a full rendering demo in `contentTesting`: an OBJ starship flies through a volumetric nebula, passing through charging, jump, warp, and exit stages while the camera gradually pulls back from a close-up to a wide shot. It demonstrates how Kasuga's post-processing graph, managed MRT, OBJ/MTL loading, GPU resources, shader parameters, and a shared animation clock work together. It is not shipped in the release library JAR.

## Running and Recording

**Homecoming** runs for 100 seconds. Start or replay it with `/kasuga_nebula cinematic` in a private singleplayer development world. Use `/kasuga_nebula` for ordinary flight. The cinematic controls the jump timing. The station, Enterprise and Shuttle Seven share a clock, depth buffer and nebula lighting across the entire Minecraft sequence.

| Seconds | Action |
| --- | --- |
| 0–18 | Track along the terminal and observation gallery. Seven moves out at 11.5 s. |
| 18–35 | Follow the shuttle through the trusses as the ship comes into view. |
| 35–58 | Skim the registry, bridge and saucer rim. At 49.4 s pass below the sensor dome and main deflector. Sweep past the collector at 52.25 s and the pylon root at 55.55 s. |
| 58–73 | Seven settles at 71.3 s. Four upper and four lower panels slide on separate rails and seal the arched bay by 73 s. |
| 73–90 | Amber impulse outlets light at 74.9 s. The ship departs at 75.4 s. The port comes into full view at 77.6 s. Track the ship from below and abeam at 83.7 s, then return to the aft quarter at 87.4 s. |
| 90–100 | Charging starts with the stern about 1.33 km clear of the port. The fins deploy in close-up from 90.375 to 92.625 s. Back on the aft quarter, the hull stretches at 93.3 s as the vertical field of view opens from 28° to 68° with a brief shake. The lens settles at 40°. The camera keeps moving forward as the ship recedes, with its wake visible to the last frame. |

Run from the repository root with JDK 21, Python 3.9 or later, `ffmpeg` with `libx264`, and `ffprobe` on `PATH`. The first launch downloads the development dependencies. Once cached, you can add `--offline`. This command records 6,000 frames at 3840 × 2160 and 60 fps.

```sh
python3 scripts/nebula-sim.py --cinematic --fresh-world --test --record-seconds 100 \
  --width 3840 --height 2160 --fps 60 --film-samples 4 --allow-slow-render --timeout-seconds 43200 \
  --captions-zh examples/nebula-sim/homecoming/nebula-homecoming.zh.srt \
  --captions-en examples/nebula-sim/homecoming/nebula-homecoming.en.srt \
  --output build/nebula-homecoming
```

The fresh world stays in the output directory. `nebula-sim.mp4` holds the silent client capture. `Nebula-Homecoming.mp4` preserves that video stream and includes English stereo AAC and two selectable subtitle tracks, both off by default. A full take also saves 24 framebuffer PNGs, including the rendezvous at 31.5 s, the saucer skim at 35 s, the deflector at 50.8 s and the open bay at 67.5 s.

The console and `progress.json` show the captured frame count, throughput and estimated recording time remaining. Add `--progress-window` for a separate desktop window. Wait for `Complete` after muxing and verification. Check `render.log` and `ffmpeg.log` in the output directory for diagnostics.

The 725 × 339.20 × 166.97 m ship uses the Kelvin silhouette as a design reference. The engineering hull spans 18 cross sections. Its keel rises 23.9 m from the deepest section to the flight deck end. The 48.6 m deflector sits on a separate spindle. At the stern, the hangar face is about 242 m forward of the warp outlets. The arch spans 47.1 m at its widest point. The approach, landing marks, camera and bay lighting share the new threshold at model Z = −0.182. The landing point is 27.5 m inside.

For a silent pickup of the final ten seconds, use `--picture-only --first-frame 5400 --record-seconds 10 --fps 60` and remove audio and caption arguments. Only simulation advances over the preceding 5,400 frames. Fixed steps set playback speed. The `--allow-slow-render` flag permits rendering below real time.

One metre corresponds to one Minecraft block in the film. `NebulaCinematic` uses double precision for world positions around the berth at `(0, 513.62, 576)` in the End. The GPU receives relative positions. These meshes are drawn through the world render callback and occupy no solid blocks. The `worldScale` value of 32 refers to ordinary flight. `cinematicScale` records the anchor, ship length and landing position reconstructed from live GPU uniforms.

### Port communications and mix

A maintenance page opens the film, followed by a tug and its dispatcher. Two channel tones at 8.48 s lead into Seven's clearance at 9.12 s. Six synthesized English voices share ten cues, with matching English and Chinese subtitles. A 19 Hz high-pass filter removes near-DC energy. Rolling off the side signal below 77 Hz keeps the deep bass centred. Impulse and warp have separate bass envelopes, with a brief dip just before the jump.

Playback and recording use the [bundled 48 kHz stereo mix](../../modules/modelling/src/contentTesting/resources/assets/kasuga_demo/sounds/nebula/homecoming.ogg). The client stops playback on restart or exit. To replace the export soundtrack, pass `--audio-master /path/to/mix.wav` with a mix aligned to time zero that covers the entire recording.

Use JDK 21 and Python 3. The recorder also needs `ffmpeg` and `ffprobe` on `PATH`. Install `nbtlib==2.0.4` only for the copied-world workflow below.

```sh
python3 -m venv build/nebula-venv
build/nebula-venv/bin/pip install nbtlib==2.0.4
build/nebula-venv/bin/python scripts/nebula-sim.py --world /absolute/path/to/test-world
```

Without `--fresh-world`, the script copies the selected save into the isolated client directory, defaulting to `build/nebula-sim/client/saves/nebula-sim`. The default source is `modules/modelling/run/client/saves/New World`. The private integrated server temporarily moves the player above The End. Normal exit restores their position, dimension, orientation, game mode, flight and HUD.

| Input / Command | Behavior |
| --- | --- |
| `/kasuga_nebula` | Start or restart the showcase |
| `/kasuga_nebula warp` / `Space` | Enter warp charging during cruise phases that allow manual trigger |
| Hold right mouse button + drag | Adjust the follow camera's orbit orientation |
| `/kasuga_nebula stop` / `Esc` | Stop and restore player state |
| `F3+T` | Rebuild shaders, models, and textures through the resource reload chain |

The demo draws no top-left control panel and keeps the lightning discharge frequency at `0.25 Hz` by default. The camera pulls back between 10.5 and 15 seconds; the wide shot uses scene time and does not wrap with the 15-second warp cycle.

Full client verification and 15-second offline 4K60 export:

```sh
build/nebula-venv/bin/python scripts/nebula-sim.py --test --record-seconds 15 \
  --width 3840 --height 2160 --fps 60 --allow-slow-render \
  --timeout-seconds 1800 --output build/nebula-kasuga-migration-4k60
```

The CLI prints `NEBULA_RENDER_PROGRESS 0%..100%` and outputs `nebula-sim.mp4`, PNG frames, and `report.json`. All 900 frames use the same simulation clock, advancing `1/60` second per frame; 60 FPS is the video timebase. `--allow-slow-render` only disables the dev-machine GPU duration gate; frame, timing, and lifecycle checks still run.

## Code and Resource Entry Points

The Java demo lives in `modules/modelling/src/contentTesting/java/test/kasuga/modelling/demo/nebula/`, and its unit tests live in `modules/modelling/src/test/java/test/kasuga/modelling/demo/nebula/`.

| Class | Responsibility |
| --- | --- |
| `NebulaDemo` | Registers the shader/graph and manages the player session, per-frame input, and resource generation |
| `NebulaPipeline` | Declares the targets, passes, and read/write dependencies used at runtime; topology tests call the same factory method |
| `NebulaStarshipRenderer` | Uses the library's OBJ loader and GPU objects to submit geometry to the passed-in graph target |
| `NebulaTextures` | Generates noise atlases and uploads dynamic scene data to `TBOBuffer` |
| `NebulaSimulation` / `NebulaWarpSequence` | Unified timeline, lightning simulation, manual trigger, and warp FSM |
| `NebulaFlight` | Starship trajectory, wake, local coordinates, and camera curves |
| `NebulaClientSmokeTest` | Real-GPU pixel checks, reload, cleanup, and fixed-step capture acceptance |

Resources are under `modules/modelling/src/contentTesting/resources/assets/kasuga_demo/`: `models/constitution_starship.obj` with matching MTL/PNGs, `shaders/core/nebula_starship.{vert,frag}`, `nebula_volume.{json,vsh,fsh}`, and `shaders/include/`. The OBJ, MTL, textures, and geometry shaders are all loaded via Minecraft's `ResourceManager`, supporting resource pack overrides.

## Render Pipeline

```mermaid
flowchart LR
  A[starship_geometry_pass] --> B[Camera MRT 3 × RGBA16F + depth]
  A --> L[Reflective shadow map 1024² / 2048²]
  A --> I[Irradiance 6 × 1]
  B --> C[nebula_march]
  L --> C
  I --> C
  D[TBOBuffer + noise atlases] --> C
  C --> E[Full resolution RGBA16F]
  E --> X[Glow 1/4]
  X --> Y[Halo 1/16]
  X --> F[nebula_present]
  Y --> F
  E --> F
  F --> G[MAIN]
```

`PostProcessTargetDescriptor.colorAttachments(...)` declares three half-float attachments; `useDepth(true)` provides sampleable depth. The target pool adapts the library's `FrameBuffer` through `MultiAttachmentRenderTarget`, allocating at the actual output dimensions. The geometry renderer owns neither its own FBO nor a second target pool.

| G-buffer Slot | Contents |
| --- | --- |
| color 0 | Linear base color RGB and emissive strength |
| color 1 | World normal XYZ and object index, 0 for the ship, 1 for the shuttle, 2 for the station |
| color 2 | metallic / roughness / AO / emission |
| depth | Sampleable depth for integration up to the first hit. `cinematicTargets` records the live depth precision and attachment sizes |

`NebulaPipeline` declares six managed targets. The camera and core-light views share the same animated vertices. `nebula_march` reads both views and the moving probe through Kasuga color and depth samplers. For Homecoming it writes linear HDR radiance. Two half-float downsampling passes extract the highlights and spread them across progressively wider areas. `nebula_optics.fsh` combines the filtered light, rolls off highlights, applies the display curve once and dithers before output to SDR. Classic flight and debug passes skip both filters and use `copyColor` to present display-mapped frames.

`--film-samples 4` doubles the G-buffer width and height and raises the reflective shadow map from 1024² to 2048². Four subpixels resolve depth, material, lighting and volume independently. The linear HDR average feeds the optics passes. Before charging, pixels where all four depth tests miss use one sky ray. From charging through warp, every pixel uses four rays. The default is `--film-samples 1`. The four-sample UHD camera attachments alone use about 886 MiB at 7680 × 4320. The `recordGpu` timer excludes the final optics, readback and encoding.

Low-level resources are managed by `GlslProgram`, `VertexArrayObject`, `VBOBuffer`, `TBOBuffer`, `GpuTexture2D`, and the target pool. The demo layer retains only the GL calls needed for draw state, timing, and diagnostics; generic allocation, binding restoration, and release are handled in the library. After a resource reload, the shader handle's `generation` triggers OBJ/PBR/noise reconstruction; on stop, the current targets are released via the graph's physical target IDs and reallocated on demand on restart. Deletion checks run immediately after release to avoid false positives from GL name reuse.

### Cinematic post-processing and measurement

The `nebula_optics` parameter block exposes three independent controls for the cinematic.

| Parameter | Default | Range | Effect |
| --- | --- | --- | --- |
| `EdgeStrength` | 1 | 0 to 1 | Single-frame spatial anti-aliasing. Compressed luminance guides contour search and coverage estimation. Blending happens in linear HDR. |
| `BloomStrength` | 1 | 0 to 2 | Warm local halation, a broad halo and a horizontal streak around intense sources. Zero still runs both downsampling passes to keep the test path consistent. |
| `GrainStrength` | 0.009 | 0 to 0.035 | Monochrome grain concentrated in the midtones. |

Grain advances at 24 samples per second of simulation time. Freezing or revisiting a frame reproduces the same pattern. The final pass applies a slight vignette, highlight desaturation, cool shadows and warm highlights. Display RGB is multiplied by 0.90 before grain and dithering. Bloom targets are one quarter and one sixteenth of each screen dimension. Edge smoothing and grain share the final pass and require no history buffer. Thin distant trusses may still shimmer if they fall between samples.

`cinematic-materials-off.png` disables the separate detail layers while retaining the common MTL inputs. Compare it with `cinematic-optics-on.png` using the channel changes in `cinematicMaterialDifference`. The smoke test saves `cinematic-optics-on.png`, `cinematic-aa-off.png` and `cinematic-grain-off.png` at 44.75 s, then `cinematic-bloom-on.png` and `cinematic-bloom-off.png` at 92 s. `cinematicPauseDifference` compares repeated draws on pause. After two warmup frames per view, `opticsWallBridge`, `opticsWallBridgeNoAA` and `opticsWallCharge` report independent medians over 11 samples for the two bloom passes together, the final resolve and the total. These wall times include driver submission and GPU synchronization. Playback and recording skip those waits.

## Model and Materials

`KsgObjLoader.loadFlatMesh` reuses the existing OBJ/MTL processors and outputs a triangulated vertex stream for custom geometry shaders. Negative indices, groups/objects, and `usemtl` follow the shared parsing chain. Missing normals fall back to generated face normals, and missing UVs default to zero. The 725 m ship has 119,850 triangles, the 9.83 m shuttle has 1,670, and the 3,215 × 2,898 × 2,883 m station has 133,510. They share the material files, textures, and static vertex buffer. The 16-float vertex layout contains `position` (3), `normal` (3), `UV` (2), `baseColor/opacity` (4), and `emissionStrength/roughness/materialKind/padding` (4). Metallic values are supplied by a data texture.

| MTL Directive | Nebula Usage |
| --- | --- |
| `map_Kd` | Imagegen base color, decoded as sRGB |
| `map_Bump` | Tangent-space normal data map |
| `map_Pr` | Demo-specific packed metallic / roughness / AO data map |
| `map_Ke` | Emissive data map |
| `Ke` / `Pr` | Material emissive color / scalar roughness |

In this demo, `map_Pr` carries a packed data texture. That channel layout is a Nebula shader convention and does not imply that other OBJ renderers interpret it the same way. Texture names come from the MTL. The base color generation prompt is in [imagegen-material-prompt.txt](../../examples/nebula-sim/imagegen-material-prompt.txt), and the remaining data textures are generated by the [asset script](../../scripts/generate-nebula-starship-obj.py).

The saucer spans 47% of overall ship length. The nacelles taper from broad shoulders to canted elliptical nozzles. In OBJ coordinates the collector hubs sit at `x=±0.116, y=0.098` and the exhaust origins at `(±0.116, 0.054, -0.560)`. The rotors turn in opposite directions. Charge opens the split covers and extends the pistons. Both the camera and reflective shadow map use the same vertex motion, keeping the hull UVs in the bind pose. The collector refracts the view onto a second winding below the cover. Its moving vanes share the cover's highlight. Rebuild all three meshes and their shared MTL with `python3 scripts/generate-nebula-starship-obj.py`. The generated images stay intact.

The [ten 1254 × 1254 sRGB detail sheets](../../modules/modelling/src/contentTesting/resources/assets/kasuga_demo/models/) cover the hull, maintenance panels, nacelles, berth, radiators, flight deck, bulkheads, conduits and insulation. `GpuTexture2D.png` accepts an optional anisotropy level. The sRGB sheets request 4× filtering, clamped to the device limit, with a trilinear fallback.

| Surface | Mapping |
| --- | --- |
| Saucer and pressure vessel | Radial Aztec courses 8.4 m apart, with 2.8 and 3.8 cm joints. The secondary hull uses a 20 m triplanar sheet. The pylon mapping follows the spar |
| Engine and cable trays | Titanium wraps the elliptical section. Each tray unwraps along the pipe run |
| Port and hangar | Module, radiator, flight deck and foil repeat lengths of 32, 12, 8 and 6 m |
| Glazing | Rays hit the side or rear walls of virtual rooms 3.25 or 4.4 m deep. Interior parallax fades with pixel coverage |

Named materials follow the physical geometry. Mip-filtered luminance gradients drive shallow relief, roughness and occlusion. The four MTL slots still supply the common color and data maps.

### Lighting and limits

The six world-aligned lobes use Kasuga's `DiffuseIrradiance` ordering and squared directional weights. Each frame `nebula_irradiance.fsh` samples 96 directions, marching 16 steps for each ray in the lobe's hemisphere. The camera and the probe share the density field and distant dust. `nebula_hull_lighting.glsl` combines GGX and Schlick reflection, 16-tap filtered shadows, one diffuse bounce from the reflective shadow map and near-field depth occlusion. Cinematic mode uses up to 144 volume steps, 48 bounce samples and 32 occlusion samples. Ordinary flight uses 72, 24 and 16 respectively. Shadow taps use receiver-plane bias. Nearby visible emissive windows and guide lights contribute to the contact samples. Off-screen emitters are missing from this estimate. The bay adds four overhead luminaires, a moving soft shadow and screen-space lamp reflections on the deck. This approximates GI. Hidden reflectors and higher bounces are missing. The atmosphere is integrated up to the first surface hit.

A cinematic smoke run freezes the bridge shot at 44.75 s and records `cinematic-gi-on.png`, `cinematic-gi-off.png` and `cinematicGiDifference` in the report. The difference is measured only inside the matching hull mask. The startup GPU timing covers geometry and the volume march on the reference rig. The separate `recordGpu` query covers geometry, the reflective shadow map, irradiance and volume integration during capture. Both timings exclude cinematic optics, readback and encoding.

## Dynamic Data and Parameters

Dynamic data uses `samplerBuffer DataSampler`, bound after shader apply via `FullscreenPassBuilder.bufferSampler`. The TBO uses the first slot after Minecraft's reserved 2D sampler units (currently unit 12); shared sampler JSON entries must not be treated as ordinary `getUniform()` uniforms.

The layout spans 384 `vec4` entries (`64 × 6 × 16 = 6144` bytes), uploaded in full every frame. The logical row layout is only for packing clarity; the shader reads entries with `texelFetch(DataSampler, y * 64 + x)` (`y` as row, `x` as column).

| Range (`vec4` index) | Contents |
| --- | --- |
| 0–23 / 24–25 | Stern wake history positions / lightning point lights; 26–63 zero-padded |
| 64–127 / 128–191 | Lightning segment start + energy / end + width |
| 192–223 / 224–255 | Culled stars / near-camera dust motes, zero-padded |
| 256–319 / 320–383 | Twin-engine particle heads + brightness / tails + radius |

`RenderShaderDescriptor`'s `ShaderParameterSchema` / `ShaderParameterBlock` manages seven scalar parameters: `InteractionStrength`, `IndirectStrength`, `SmokeStrength`, `CoreStrength`, `DetailStrength`, `GlobalFlash`, and `ShipScale`. Time, matrices, and per-frame counts are still set via uniforms; they are scene inputs rather than persisted user parameters.

## Camera, FSM, and Clock

Only `AnimationTimeline` advances scene time: interactive mode is driven by 20 Hz ticks, while recording mode disables tick advance and drives it per frame via `captureFrame(fps)`. Cloud motion, starship trajectory, wake, lightning, and camera all read the same clock.

`StateMachine<DoubleSupplier>` guards read the warp cycle time directly to handle `CRUISE`, `CHARGING`, `JUMP`, `WARP`, `EXIT`, `READY`, and cross-phase seeks; the FSM does not own a second playback clock. Manual triggering only adjusts the warp offset without resetting the flight trajectory or the ending camera pull-back.

Phase-driven camera motion uses `CameraAnimationClip.Track`, `Keyframe`, and the shared `Easing.quinticHermite`, sharing knot velocities and accelerations. The ending lens reveal uses a `CameraAnimationPlayer` following the scene timeline to widen the baseline 66° FOV to 74°; sampling never advances the clock. This custom Hermite easing is constructed in Java and currently has no matching custom-parameter JSON codec.

The camera retains procedural tracking and warp-specific offsets, producing a `WorldCameraView`. Both the geometry and volume passes share its `forward`, `inverseView`, and `projection` matrices so yaw/pitch/roll, FOV, and local coordinates match without rendering a second copy of the Minecraft world.

## Verification and Boundaries

```sh
./gradlew :modules:modelling:compileContentTestingJava \
  :modules:modelling:modelUnitTest \
  --tests 'test.kasuga.modelling.demo.nebula.*' \
  --tests 'lib.kasuga.rendering.effect.post.*' \
  --tests 'lib.kasuga.rendering.models.uml.dynamic.math.EasingTest' \
  --tests 'lib.kasuga.rendering.output.camera.*'
./gradlew :modules:modelling:renderGlTest
```

JVM tests cover the real graph declaration, MRT formats, OBJ/MTL loading, envelope bounds, timing, FSM transitions, and camera curves. For every 24 fps frame before charging, the camera clearance test measures distance to the static ship and station meshes. The first skim position is about 5.38 m above the saucer. The client smoke test verifies sampler bindings, pixel luminance, hull mask coverage, core/GI/texture/smoke A/B checks, near-to-wide camera motion, resize, reload `generation`, repeated start/stop, disconnect, and player state restoration.

The [example README](../../examples/nebula-sim/README.md) preserves earlier acceptance records. Homecoming runs here on an Apple M3 Max using Java 21, Minecraft 1.21.1 and NeoForge 21.1.268. The launcher disables optional renderer mods in its test client. Other GPUs, Iris/Sodium and external shader packs need separate verification.
