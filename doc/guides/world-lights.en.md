# World-Space Lights

`WorldLights` provides dynamic point lights, rectangular area lights, spotlights and shaped volumes on the client. Each light belongs to a specific `ClientLevel` and uses the existing `EffectRenderPipeline` for visibility culling, ticking, removal, and cleanup on world switches.
No lights are created by default; when no lights are visible, the scene is neither copied nor shaded by the lighting pass.

```java
EffectHandle<WorldLight> lamp = WorldLights.spawn(level,
        LightSource.point(10, 65, 10).temperature(2700).intensity(30).range(14).build());
EffectHandle<WorldLight> panel = WorldLights.spawn(level,
        LightSource.area(10, 69, 10, 4, 2).rotation(0, 90)
                .temperature(4500).intensity(8).range(16).build());
EffectHandle<WorldLight> mist = WorldLights.spawn(level,
        LightSource.volumetric(13, 65, 10).temperature(9000).intensity(120)
                .range(4).medium(0.12f, 0.2f).build());
```

Import `cn.kycraft.lattice.rendering.lighting.LightSource`, `cn.kycraft.lattice.rendering.effect.EffectHandle`, and `WorldLights` / `WorldLight` from `cn.kycraft.lattice.rendering.effect.builtin.light`.
Spawn lights after client registration completes; `WorldLights.ready()` reports whether the resource shader is ready.
Rendering and updates are client-only; the server does not load these classes.

## Spotlights and custom shapes

```java
EffectHandle<WorldLight> spot = WorldLights.spawn(level,
        LightSource.spot(10, 74, 10).rotation(0, 90).cone(10, 18)
                .temperature(3200).intensity(750).range(20).medium(.05f, .1f).build());
```

`rotation(0, 0)` faces local +Z. Positive yaw turns toward +X and pitch 90° aims down.
`cone(inner, outer)` takes half-angles measured from the axis, defaulting to 15° and 25°.
The core is fully lit, with a smooth transition to zero illumination and extinction at the outer edge.
Use `0 ≤ inner ≤ outer < 90` with `outer > 0`. Equal angles give a hard edge. `medium(0, 0)` keeps only the surface spot.
`baseRadius(radius)` offsets the cone from its apex so the beam starts with an aperture matching the lamp lens, a truncated frustum that removes the pinpoint artifact at the emitter; it stays pure ALU with zero-step cone culling and composes with projected masks and shadows. When the light rides a model or scene, the aperture scales with the same bounding-sphere factor as the range (non-uniform scale uses the same conservative factor). Spots with an aperture move the shadow camera to the virtual apex, so blockers in the widened rim still enter the shadow map.

Keep `surfaceLighting(true)` on a locomotive's main headlight: the beam must visibly brighten the rails and ballast it hits, not just cast a column in the air. Leave `range` headroom beyond the intended throw so the far footprint does not fade early; tune the fog down with `density` and the direct footprint up with `intensity` independently. Reserve `surfaceLighting(false)` for scatter-only effects and marker lamps.

Use `cn.kycraft.lattice.rendering.lighting.LightMask` for a projected pattern or a 3D density field.
This example projects a cross and creates a separate ring of scattering medium.

```java
LightMask cross = LightMask.projected(128, (u, v) -> Math.min(Math.abs(u), Math.abs(v)) < .15 ? 1 : 0);
WorldLight beam = spot.effect();
beam.source(beam.source().toBuilder().mask(cross).build());

LightMask ring = LightMask.volume(40, (x, y, z) ->
        Math.max(0, 1 - Math.hypot(Math.hypot(x, y) - .55, z) / .12));
EffectHandle<WorldLight> halo = WorldLights.spawn(level,
        LightSource.volumetric(4, 68, 12).mask(ring).range(5).intensity(600).medium(.2f, 0).build());
```

- `projected` applies to spots. The outer cone maps to the unit disk. A square grid of 2–256 samples per side uses bilinear interpolation.
- `volume` applies to volumetric lights. Local coordinates divided by `range` map to the unit sphere. A grid of 2–64 samples per axis uses trilinear interpolation.
- The callback runs at creation across the entire `[-1, 1]` square or cube and must return values in `[0, 1]`. The mask modulates direct lighting, scattering and extinction. Reuse one instance across lights to share its upload. Each mask takes a two-texel header (kind and tight bounds) followed by one RGBA32F texel per four samples. Volume masks compute the tight bounds of their non-zero voxels automatically; the shader clips integration rays against them.
- Scene and bone transforms rotate both the axis and the pattern. Nonuniform scale and shear preserve the transformed aim, handedness and original cone angles while scaling range by a bounding sphere.

Scene scripts accept `type: "spot"`, `innerAngle` and `outerAngle`. Blockbench `lattice.lights` uses `type: "spot"`, `inner_angle` and `outer_angle` with orientation from the Locator and bone. Define custom masks in Java.

Run `scripts/run-headless-client.sh -PlatticeFilm=spotlight -PlatticeRendererMods=false -PlatticeClientDirectory=run/spotlight` to [record the demo](film-capture.en.md).

![Two tracking beams, a projected flower and a ring of scattering medium](images/world-lights/aperture.jpg)

### When masks exceed buffer capacity

The renderer reserves six texels per visible light first, then packs complete masks in collection order. It skips a mask that does not fit for that view. The light retains its intensity, direction, cone and scattering settings. Smaller masks later in the list can still use the remaining space. If the records alone exceed capacity, the renderer keeps as many complete records as fit, starting with the first.

A 64³ volume mask takes 65,538 texels including its two-texel header. With one light, a 65,536-texel buffer yields the original spherical volume. A 65,544-texel buffer fits the entire mask and light. Spots revert to their original cones. Multiple carriages can share storage by reusing one `LightMask` instance.

### Model and train window shadows

Spots cast shadows by default. Disable them with `.shadows(false)` in Java or `"shadows": false` in scripts and model JSON. Each view assigns 512×512 shadow maps to the first four visible spots that request shadows and have positive intensity. Additional spots still illuminate surfaces and scatter light.

A single model face casts from either side. The renderer samples both texture and vertex alpha at each hit. Clear pixels transmit light, opaque pixels block it, and translucent pixels transmit `1 − alpha`. Masked materials use their alpha cutoff. The nearest two translucent layers multiply their transmittances. The nearest opaque hit is stored separately so a wall behind glass still blocks light. Shadows affect both direct light and volumetric scattering.

The image below uses an unmasked spot behind one rotating `.bbmodel` face. Record it with `scripts/run-headless-client.sh -PlatticeFilm=rose -PlatticeRendererMods=false -PlatticeClientDirectory=run/rose`.

![Opaque frame with alternating clear and translucent petals](images/world-lights/rose.jpg)

The Create adapter uses the interpolated pose and cached block geometry of assembled contraptions. Windows transmit light according to their block textures independently of weather filtering. Both captures below use the same carriage, camera and lamp.

| Shadows enabled | Shadows disabled |
| --- | --- |
| ![Window shadows across the aisle](images/world-lights/train-on.jpg) | ![Same view without shadows](images/world-lights/train-off.jpg) |

![Skylight panes and beams projected onto the aisle](images/world-lights/train-sky.jpg)

## Parameters and Updates

### Placing in a Scene and Moving

`WorldLightTarget` is a `WorldDisplayTarget` and can be added alongside models and UI into a nested `WorldDisplayScene`.
Mount the scene to the world with the existing `SceneModels`; node positions, area light orientations, and dimensions inherit the scene and mount transforms.

```java
WorldDisplayScene scene = new WorldDisplayScene();
WorldLightTarget light = scene.add(new WorldLightTarget(
        LightSource.point(0, 3, 0).temperature(2700).intensity(30).build()));

SceneModels models = SceneModels.open(level);
SceneModels.Entry mount = models.add(scene, new Vec3(10, 64, 10));

light.moveBy(2, 0, 0);                      // Move one light in node-local coordinates
light.position(new Vec3(0, 4, 0));          // Set one light's local position
scene.transform(new Matrix4f().translation(3, 0, 0).rotateY(0.5f));
mount.position(new Vec3(20, 64, 10));       // Move the whole world mount
scene.visible(false);                       // Hide lights across the subtree
scene.visible(true);
scene.remove(light);                        // Close this node and remove its light
models.close();                             // Close the mount, scene, and all child lights
```

Call all of these APIs on the client render thread. `WorldDisplayScene` and `WorldLightTarget` live in `cn.kycraft.lattice.rendering.models.mc.scene.display`; `SceneModels` lives in `cn.kycraft.lattice.scene`.
`light.position(...)` and `light.moveBy(...)` edit the source position before the light node's own transform. With the default identity node transform, those axes match the parent scene's axes.
`mount.follow(host)` can reuse a `SceneHost` to follow moving objects; each camera view only samples the current pose without advancing scene time.
When a scene closes, a node is removed, or a host disappears, the mount's lifecycle cleans up the lights. Hiding removes the rendered light instances and re-mounts them when made visible again.

Area lights preserve full rotation (including roll) and panel scale. Under non-uniform scale or shear, the falloff range and spherical medium use a bounding-sphere approximation while the emitting rectangle keeps the full affine transform. Standalone lights spawned via `WorldLights.spawn` also expose `moveTo(x, y, z)` / `moveBy(x, y, z)` on `WorldLight` (`handle.effect()`).

| Parameter | Semantics |
| --- | --- |
| World coordinates | Double-precision block coordinates. The current camera position is subtracted before GPU upload to preserve local precision far from origin |
| `temperature(kelvin)` | Optional approximate color temperature in 1000–40000 K; white when omitted |
| `color(new LightColor(r, g, b))` | Linear RGB tint directly; overrides or is overridden by `temperature` (last setter wins) |
| `intensity(value)` | Non-negative relative intensity; 0 disables emission. Not calibrated in lumens or candelas |
| `range(blocks)` | Positive finite radius; smoothly attenuates to 0 at the boundary. Also acts as the medium radius for volumetric lights |
| Area size | Rectangle width and height in blocks; intensity represents radiance per unit area, so enlarging the panel increases total output |
| `rotation(yaw, pitch)` | Degrees; zero faces `+Z` and pitch `+90` points downward. The rectangle's width axis rotates with yaw |
| `twoSided(true)` | Emits from both faces of the rectangle (single-sided by default); creates no visible fixture geometry |
| `medium(density, anisotropy)` | Non-negative scattering/extinction coefficient for spotlights and volumes. Anisotropy in `[-0.9, 0.9]` |
| `rainDensity(value)` | Medium density at full world rain strength. Defaults to the density set by `medium`. Rain affects scattering and extinction only |
| `gaussianBeam(true)` | Gaussian radial falloff for the spot footprint and shaft, with a five-block softening radius for near-source scattering |
| `baseRadius(radius)` | Spotlight aperture radius at the emitter in blocks, default 0 (point apex). Match the lamp lens to turn the cone into a truncated frustum with pure ALU cost, no 3D mask and no voxel undersampling |
| `surfaceLighting(bool)` | Whether the light shades surfaces, default true. Set false to keep only volumetric scattering and avoid blowing out nearby surfaces on HDR displays |

`LightSource` is immutable; replace it atomically on update so ticking and rendering never observe partially mutated state:

```java
LightSource current = lamp.effect().source();
lamp.effect().source(current.toBuilder().position(12, 65, 10).intensity(40).build());
lamp.remove(); // or lamp.effect().close()
panel.remove();
mist.remove();
```

Color temperature uses [Tanner Helland's approximation fit](https://tannerhelland.com/2012/09/18/convert-temperature-rgb-algorithm-code.html) and converts the result to linear RGB; it is an artistic tint rather than a spectral simulation.

## Rendering Path and Boundaries

Reuses the existing shader registration, post-process graph, scene color/depth copy, fullscreen draw, and `TBOBuffer`.
Collection and shading run at `POST_PROCESS` priorities 700 and 701, before the built-in water pass.
The default path evaluates all light types in one fullscreen pass and uploads the visible lights.
Each camera view uses its own matrices, world, position, and output dimensions; rendering never advances light time.

The shader files are at `assets/lattice/shaders/core/lighting/world_lights.{json,vsh,fsh}`, loaded from resources and compatible with the standard resource reload flow. No new GLSL is embedded in Java code.

This is screen-depth dynamic lighting: it illuminates vanilla blocks and Lattice models that write to scene depth, reconstructing surface normals from neighboring depth samples.
Scene color approximates surface albedo without separate PBR channels or indirect bounces. Translucent surfaces without separate depth and normals cannot receive independent shading.
Spotlight casters include Lattice models and cached block meshes submitted to the shadow pass. Static vanilla chunks can receive shadows but do not cast them. An active Iris shader pack disables this shadow pass.
These lights do not change vanilla block lighting values and do not affect mob spawning or game logic. When a shader pack is enabled, its depth and color conventions must be verified separately.

By default, volumetric lights integrate across 24 steps at half resolution through a spherical medium with smooth radial density, extinction, and the Henyey–Greenstein phase function; the integration range is clamped to the visible scene depth along each ray and supports the camera being inside the medium. It is not a billboard.
Step samples are stratified per pixel with interleaved gradient noise and always stay inside the clipped interval, keeping low step counts smooth. Volumes with 3D masks clip each ray to the tight bounds of their non-zero voxels first, so sparse masks skip the empty majority of the sphere.
Multiple volumes add their scattered light and optical depths without solving multi-scattering between overlapping media.
Area lights use 16 samples. With at least eight visible lights or any volume with positive density, the renderer tries 64×64 pixel tiles, preserving light order within each tile. Point lights, spots and volumes use the projected sphere silhouette. Spotlights also clip the ray to a pyramid enclosing the cone before integration. Area lights project both transformed half axes and include the light range on each clip axis. Lights crossing the eye plane cover every tile. Dense lists or lists exceeding texture buffer capacity fall back to direct iteration.

### Adjusting volumetric quality

```java
WorldLights.setVolumeQuality(new WorldLights.VolumeQuality(24, true));
```

This setting applies to every view. The first argument selects 1–128 integration steps per ray. The second enables a scattering buffer at half width and half height. The composite filters nearby samples by depth and integrates again when an edge has no suitable neighbors. Surface lighting stays at full resolution. Lower step counts and half resolution can soften details. The default is `new WorldLights.VolumeQuality(24, true)`; pass `new WorldLights.VolumeQuality(48, false)` for the full-quality path. Add `-PlatticeTestHalfVolume=true` to the client command below to try the example settings.

## Demo and Verification

```sh
./gradlew :modules:modelling:modelUnitTest :modules:modelling:renderGlTest --offline
./gradlew :modules:modelling:runClientHeadless \
  -PlatticeTestWorldLights=true \
  -PlatticeClientDirectory=run/world-lights-demo --offline
```

Each client run automatically creates a disposable `world-light-demo-<timestamp>` world, builds a test room near spawn, and captures 30 images across two camera views (`960×600` and `480×300`) covering baseline, warm/cool point lights, intensity, area light, volumetric light, combined lights, single-light movement, parent scene movement, hide, restore, close, and Blockbench exported lights before and after bone rotation and model close.
Images and `report.json` are written to `debug/world-lights/` inside the specified client directory, and the client exits automatically upon completion.
Use a dedicated run directory; this demo modifies its test world.

The standalone GL regression uses the production shaders and production buffer layout to verify color temperature, attenuation, intensity, panel orientation, two-sided emission, volumetric depth occlusion, insertion order, and removal restoration, saving low-resolution pixel verification images.
