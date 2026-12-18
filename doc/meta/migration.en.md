# Migration Guide

This page summarizes breaking changes and migration paths across `Lattice` data-driven registration, module packaging, rendering backends, and physics/model subsystems.

## Switching to Lattice

This is a hard cutover. Rebuild consumers and remove old development JARs. No mod-ID aliases or saved-world conversions are provided; back up existing saves before testing.

- Use `lattice` as the NeoForge dependency ID, `lattice:` for library resources, and `cn.kycraft.lattice` for Java imports. Keep your own mod's namespace.
- Update Gradle plugin IDs to `builder.lattice.*`. In a composite, substitute `cn.kycraft.lattice:lattice` with `:modules:library`; the bundled file is `lattice-library-<version>-all.jar`. The checkout folder need not be renamed.
- Move library assets and data to `assets/lattice/` and `data/lattice/`. Move a consumer's index to `data/<namespace>/lattice/data_driven/`. Update launch properties and TestKit selectors to `lattice.*`.
- The Blockbench [Model Components v1](../guides/mc-model-components.en.md) extension switches to `lattice`, with embedded IK at `lattice.ik` and solver IDs `lattice:dls` and `lattice:caliko`; protocol version remains `1`. Old extension keys and solver IDs are no longer read. Editor fields use `lattice_bone`, `lattice_components`, `lattice_emitter`, `lattice_light` and `lattice_metadata`.
- Live preview switches together with the editor plugin to `resourcepacks/lattice_live/`, `.lattice-sync.json` and `/lattice_models live`, without old-name compatibility. Re-export models and update development resource packs.

## 1. Data-Driven: Migrating from v1 (`JsonTreeBuilder`) to v2 (`DataDrivenBuildPipeline`)

The legacy flat directory layout and single-source registration flow have been superseded by the v2 multi-source strict pipeline (see [Troubleshooting and Migration](../explanation/data-driven/08-troubleshooting-migration.md) and [Data-Driven Registration](https://lib.kycraft.cn/en/docs/reference/README?type=cn.kycraft.lattice.registration.data_driven.TypeHandler) for detailed checklists):

| Area | Legacy Pattern (Deprecated / Restricted) | Current v2 Pattern |
| --- | --- | --- |
| Index manifest path | `data/<modid>/kasugalib/*.json` (legacy directory is no longer read) | `data/<namespace>/lattice/data_driven/<name>.json` |
| Manifest top-level keys | `"sources": [...]` | `"on_register": [...]` (registration phase) and `"on_reload": [...]` (reload phase), relative to `data/<namespace>/`, disjoint |
| Reload discovery | Single manifest or implicit scanning | `state_machines/` retains directory glob discovery; `animation_clips/` must be listed explicitly in `"on_reload"` |
| Registration entry | Default single-source `JsonTreeBuilder` scan | Install a host provider via `DataDrivenRegistrationProviders.install(modId, ...)` backed by `DataDrivenBuildPipeline` (`BuildOptions.STRICT` recommended) |
| Definition identities | Bare `id` or `minecraft:id` remapped to host mod ID | `STRICT` mode requires explicit `"namespace:path"` (bare IDs trigger `INVALID_IDENTITY`; `minecraft:` targets the literal vanilla namespace) |
| Handler & factory setup | Relied on implicit static loading | Explicitly call `JsonTreeBuilder.ensureHandlersRegistered()` and `FsmBlockEntityFactories.registerBuiltin()` before first prepare; custom `TypeHandler`s declare `STRICT_PREFLIGHT` and exactly one role (`REGISTRY_CLAIMS` or `NON_REGISTRATION`) |
| Claim conflicts | Relied on late registry exceptions | Collect code registrations beforehand via `RegistryClaimSnapshot.collect(hostRoot)` and gate publishing on `BuildResult` / `BuildDiagnostic` |

> Single-JAR mods with no multi-pack overrides or strict preflight requirements can still use `JsonTreeBuilder`, but must still adopt the new `lattice/data_driven/` layout and `on_register`/`on_reload` keys.

## 2. Module Layout, Packaging, and Build Migrations

Recent architecture and build updates introduced the following structural and classloading rules:

- **Unique per-subproject JAR names** (root `build.gradle`):
  - Every subproject uses `base { archivesName = "lattice-${project.name}" }`; do not override subproject archive names to `lattice`, which causes ModDev JPMS module layers to merge unrelated jars and trigger `NoClassDefFoundError`.
- **Maven publication and version prefixes** (`gradle/publication-channel.gradle`):
  - The main publication family uses `cn.kycraft.lattice:lattice` (unclassified Shadow aggregate JAR), `cn.kycraft.lattice:inject`, `cn.kycraft.lattice:utils`, `cn.kycraft.lattice:resource-compiler`, `cn.kycraft.lattice:shader`, plus `lattice.build:gradle-plugin` and its plugin markers. Generator remains internal and is not published.
  - Publication versions derive from the base `mod_version` plus a channel suffix (`nightly`/`internal` use the 12-character source SHA, e.g. `1.0.0-nightly-abcdef123456`; alpha/beta/rc use `snapshot_serial`; release is `1.0.0-release`). Stable source identities remain in the POM's `lattice.buildId` / `lattice.sourceSha` properties; Run ID/Attempt remain in CI receipts.
  - Destinations are `https://maven.kycraft.cn/maven/{nightly,snapshots,releases,internal}/`, configured through `latticeMaven*Url` and matching credential properties; old per-module `file://.../repo` destinations are removed. New tasks `publishLatticeToMavenLocal` / `publishLatticeChannel` cover local and remote publication, and `-PlatticeLibraryArtifact` publishes an already assembled final JAR.
- **CI publication and verification pipeline** (`.github/workflows/reuse-*.yml`, `.github/ci/pipeline.py`):
  - `build.yml` calls the reusable distribution pipeline, and `build-nightly-lattice.yml` handles scheduled and manual nightly runs. The pipeline covers JVM build, three-platform Box3D native builds, assembly, independent Maven consumer, JNI matrix, client startup matrix, public repository read-back verification and Reposilite publication.
  - Three-platform native libraries and JNI verification evidence use exact-key caches: the ubuntu pre-check computes fingerprints, restores hits and uploads normally named native/evidence artifacts, and only missed platforms enter the matching dynamic matrix. Only trusted `nightly`/`internal` runs reuse caches, `release` forces fresh builds and verification, and evidence reuse has a 30-day TTL.
- **Single package owner for `cn.kycraft.lattice.utils`**:
  - `modules/library`'s `shadowJar` (`-all`) bundles `modules/utils` and relocates `io.micronaut`, `jakarta.*`, and `cn.kycraft.lattice.inject` under `cn.kycraft.lattice.vendors.*`.
  - Downstream NeoForge mods depending on both `cn.kycraft.lattice:lattice` (`Bundling.SHADOWED`) and `cn.kycraft.lattice:inject` must exclude standalone `cn.kycraft.lattice:utils` from runtime classpaths to avoid JPMS `ResolutionException` at startup (see the `KuaYue` configuration in [Consumers](users.md)).
- **Iris compatibility isolated to `:modules:iris-compat` (`c39864f4`)**:
  - Iris/Sodium mixins (`WorldViewIris*`), `IrisVertexBuffer`, and `CameraIrisSession` moved out of `modules/modelling` into `modules/iris-compat` (`lattice_iris.mixins.json`, `IrisCameraMixinPlugin`, `IrisRenderingIntegration`), while legacy `IrisConstants` in `modules/modelling` was deleted and replaced by `IrisModelFormats`, `IrisRenderingIntegration`, and `IrisWorldFramebuffer`.
  - `modelling` retains only `IrisIntegration` and `CompatCapability` probing; distribution artifacts include `iris-compat` classes while excluding `libs:iris` and `libs:sodium`.
- **Legacy modelling UI moved to opt-in `:modules:old` (`293ac7b5`)**:
  - `modules/modelling/old` moved to `modules/old` and is omitted by default; pass `-PlatticeIncludeOld=true` only to inspect historical prototype sources.
- **Global Lombok (`050cf87d`)**:
  - Root `build.gradle` applies `org.projectlombok:lombok:1.18.42` globally to every Java subproject's source sets.
- **Render core / OpenGL backend split** ([Rendering Backend Integration Reference](https://lib.kycraft.cn/en/docs/reference/README)):
  - Graphics-API-neutral UML model, scheduling, `UploadRing`, and `FrameOutputRouter` live in `modules/render-core`; OpenGL classes (`GpuUploadRing`, `MacTboUploadDevice`, `FrameTexture`, `FramePreviewWindow`) live in `modules/render-opengl`. New graphics backends depend only on `render-core`.

## 3. Model, Physics, and Coordinate Migrations

- **Unified dynamics & Box3D physics** ([PMX and glTF Ragdoll Configuration](../guides/mmd-ragdoll.md)):
  - Physics bodies and pose constraints remain under `Skeleton.getDynamics()`; IK chains and diamond closures mount on `Skeleton.getIkRig()` and execute through the per-instance `IkRuntime`.
  - Vendored Box3D C17 (`lattice_box3d`) replaced the legacy fluid-force experiments: legacy `simulation.solver_iterations`, `max_angular_speed`, `limit_stiffness`, and `sleeping.delay_seconds` remain readable in JSON for compatibility only without altering Box3D solving; prefer swing/twist limits (`max_swing_degrees`, `min_twist_degrees`, `max_twist_degrees`) over legacy `rotation_min_degrees` / `rotation_max_degrees`.
- **Floating origin for large coordinates**:
  - Avoid storing far-away world translations inside float `Transform` / `Matrix4f` values. Use `MinecraftRagdollDeployments.Request` with double `Vector3d worldOrigin`, `*World(...)` ragdoll interaction APIs, and `SceneModels.Entry.position(Vec3)` ([Blueprint and Nestable World Display](../guides/world-display.md)).
- **Proxy blocks and Blockbench loader boundaries** ([Modelling Module](../guides/modelling.md)):
  - Prefer generic `proxy_model` / `proxy_model_be` data-driven factories with `ProxyComposition` / `ScopedPlaybackCommandApplier` over custom block/BE boilerplate.
  - Keep `.bbmodel` pixel-UV normalization and intrinsic Z→Y→X Euler ordering isolated inside `KsgBbModelLoader`; never inject pixel UV normalization or Bedrock sign flips into shared `FlatModelData`.

## 4. Scoped Resource Platform and VFS

- For assets shared across registration, resource packs, and scripts, migrate ad-hoc file reads to `ResourceSystem`, `ResourceSources`, `ResourceSnapshot`, and `VirtualFileSystem` (`VfsPath`, `MountTableVfs`, `VfsPackResourcesBridge`) so registration and runtime pack layers share frozen snapshots ([Unified Resource Platform](https://lib.kycraft.cn/en/docs/reference/README?type=cn.kycraft.lattice.core.resource.ResourceSystem), [VFS](https://lib.kycraft.cn/en/docs/reference/README?type=cn.kycraft.lattice.core.vfs.VirtualFileSystem)).
- When binding lifecycle events, use `ResourceEvent.HOST_BOOTSTRAP` (`host_bootstrap`); earlier drafts occasionally referred to `bootstrap`, which is not a valid enum value.
