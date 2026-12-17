# Installation and Deployment

This page is for server owners, modpack authors, and release packagers. It explains how to build deployable artifacts from source, install the right JARs into `mods/`, handle optional mods and native libraries, and configure dedicated servers and clients.

## 1. Pre-Flight Checklist

| Item | Requirement |
| --- | --- |
| Minecraft | `1.21.1` |
| Mod Loader | NeoForge `21.1.268` or newer (`[21.1.268,)`) |
| Runtime Java | Java 21 |
| Core Artifact | `lattice-library-1.0.0-release-all.jar` (the `-all` Shadow JAR) |
| Optional Create Adapter | Create `6.0.10-280` + Flywheel `1.0.6` + Ponder `1.0.82+mc1.21.1` + Registrate `MC1.21-1.3.0+67` (see Section 3) |

> **Do not replace the aggregate with the ordinary thin library or duplicate internal-module JARs**
>
> - Do not install the locally built ordinary thin library JAR. The Maven main artifact `lattice-<full-version>.jar` is the complete aggregate even without an `-all` suffix; identify it by its publication source rather than the filename alone.
> - Do not install individual sub-module JARs (such as `lattice-core-*.jar` or `lattice-modelling-*.jar`) alongside `lattice`; FML/JPMS module resolution will fail on split packages or duplicate mod IDs.

See [Maven dependency consumption](dependencies.en.md#maven-artifact-integration-no-local-sources) for the main artifact and downstream Gradle setup. The source command below uses base `1.0.0` and release channel; local native compilation covers only the host platform.

## 2. Building Deployable Artifacts from Source

Maven publishing targets `maven.kycraft.cn`; see [library packaging](../reference/library-packaging.en.md#maven-publication-entry-points-and-artifacts) for publication entry points. From the repository root (with JDK 21), build the aggregate mod JAR with:

```bash
./gradlew :modules:library:assemble -Pchannel=release
```

Copy the resulting shaded artifact into your client or server `mods/` directory:

- `modules/library/build/libs/lattice-library-1.0.0-release-all.jar`

To run the full compile, JVM unit test, Javadoc, and plugin verification suite (without launching a real Minecraft world):

```bash
./gradlew renderingReleaseCheck
```

See [Build and Verification Entries](../guides/verification.md) for the scope of each Gradle verification task.

## 3. Required and Optional Mods in `mods/`

### 3.1 Create and Its Dependencies

Create is optional Auto Compat. Without it, NeoForge skips the Create Mixin config through `requiredMods=["create"]`, and the plugin checks availability before inspecting curve APIs. The JSON's `required: true` and injection checks remain strict for installed Create compatibility, without requiring players to install Create.

FML no longer automatically reflects Create-dependent client subscribers. `CreateClientEvents` loads them only after Create/client bean conditions pass. Rendering registration uses the mod bus; tick, unload and logout handlers use the game bus.

For the adapter, install matching Create `1.21.1 / 6.0.10-280` and its Ponder/Flywheel/Registrate dependencies. macOS ARM64 startup was checked with the main JAR alone and with full Create (including nested dependencies), both without Iris, through texture loading and continued execution. This does not establish dedicated-server, other-platform or complete in-world acceptance.

### 3.2 Javet JavaScript Engine (`lattice_javet`)

Install `lattice_javet` (`external/slp/javet`) only if your modpack, datapack, or dependent mods load script packages (`package.toml`) targeting the `javascript` engine.

> **Packaging caveat**: Unlike `modules/library/build.gradle`, `external/slp/javet/build.gradle` currently leaves `shadowJar` on the default `runtimeClasspath` configuration. As a result, `:external:slp:javet:shadowJar` produces a ~116 MB `lattice-javet-1.0.0-all.jar` that bundles `net.minecraft.*` and `lattice` classes and **must not be dropped into a production `mods/` folder as-is**. Meanwhile, the thin `lattice-javet-1.0.0.jar` omits `com.caoccao.javet:javet:5.0.1` and `org.apache.httpcomponents:httpclient:4.5.13`. Before shipping in a modpack, package only `javet` and `httpclient` with the Javet adapter classes without bundling Minecraft or `lattice`.

**Offline / air-gapped V8 native deployment**:

1. At runtime `JavetDownloader` looks under `<gameDir>/native-libraries/javet/` for the host's V8 native library (`libjavet-v8-<os>-<arch>.*`).
2. If absent, first startup attempts to download `javet-<runtime>-<os>-<arch>-5.0.1.jar` from `maven.aliyun.com` or `repo1.maven.org` and extract the native binary.
3. For offline servers, pre-extract the matching native library from `com.caoccao.javet:javet-v8-<os>-<arch>:5.0.1` into `<gameDir>/native-libraries/javet/`.
4. Dedicated-server escape hatch: if a server must boot without `lattice_javet` while scripts declare `javascript`, set `ignore_scripting_errors = true` in `config/lattice-server.toml` (logs a `WARN` instead of throwing).

### 3.3 Optional Client / Companion Mods

| Mod | Side | Behavior |
| --- | --- | --- |
| **Iris** (`1.8.14-beta.1`) & **Sodium** (`0.8.14-beta.2`) | Client-only | `lattice_iris.mixins.json` is non-required; `IrisCameraMixinPlugin` and `IrisCompat` probe Iris/Sodium ABIs at startup and cleanly fall back to native rendering when absent or incompatible |
| **Voxy** | Client-only | `VoxyCompat` checks `ModList.get().isLoaded("voxy")` automatically |
| **Sable** | Both (optional) | Enables Sable scene hosts and `enable_sable_weather_filter` only when Sable is installed |
| **LDLib2** (`2.2.44`) / **ModernUI** | Optional | Required only when installing the matching `external/uip/*` companion integration mod |

## 4. Box3D Native Library and Cross-Platform Packaging

Ragdoll and rigid-body physics ([PMX and glTF Ragdoll Configuration](../reference/mmd-ragdoll.md)) run on the vendored Box3D C17 engine via the `lattice_box3d` JNI library. `NativeBox3D` extracts `/native/<os>-<arch>/<mappedName>` from the JAR:

- Building locally with `./gradlew :modules:library:assemble` compiles only the **build host's OS/architecture** when `cmake` is on `PATH` (for example `native/macos-aarch64/liblattice_box3d.dylib` on Apple Silicon).
- If `cmake` is missing on `PATH`, Gradle logs a warning and omits the native binary; at runtime `NativeBox3D.availableOrWarn()` disables Box3D physics gracefully while all non-physics modelling and rendering features keep working.
- **Cross-platform distribution**: To support Linux x86_64, Windows x86_64, and macOS ARM64 from a single JAR, follow [the current CI distribution pipeline](../reference/ci-publication.en.md), where `reuse-distribution.yml` calls `reuse-assemble.yml`, or build manually: compile `buildBox3D` on each OS, merge all `native/<os>-<arch>/` directories at the top level of the JAR and verify each native file plus SHA-256. To publish an already assembled final JAR, pass `-PlatticeLibraryArtifact=/path/to/final.jar` to the formal publication entry so Shadow does not overwrite it.

## 5. Server/Client Configuration and Headless Launches

Via `@Configurable`, Lattice registers NeoForge `ModConfigSpec` files under `config/`:

| Config File | Key Settings and Defaults | Notes |
| --- | --- | --- |
| `config/lattice-server.toml` | `ignore_scripting_errors = false` | Controls whether missing script engines on a dedicated server log a warning instead of throwing (`ScriptingServerApplication`) |
| `config/lattice-common.toml` | `enable_multi_bogey_carriage = false`<br>`enable_carriage_y_offset = false`<br>`max_bogey_offset = 1.0`<br>`max_carriage_y_offset = 0.5`<br>`derailed_on_bogey_offset_overflow = false`<br>`enable_contraption_lod = true`<br>`enable_contraption_weather_filter = true`<br>`enable_sable_weather_filter = true` | Create train, multi-bogey carriage, contraption LOD, and indoor weather-filter toggles (`CreateConfig`, registered when Create is loaded) |
| `config/lattice-client.toml` | `ignore_block_entity_renderer = false`<br>`enable_weather_filter = true`<br>`included_entity_types = []`<br>`excluded_entity_types = []` | Client BER registration guard (`ClientRenderingRegistry`) and 3D indoor weather filter (`WeatherFilterConfig`) |

For the full option catalog, see [Configuration Options](../reference/configuration.md) and [PBR](../reference/pbr.md).

### Dedicated Servers and Headless Clients

- **Dedicated servers (`DEDICATED_SERVER`)**: No OpenGL context or display server is needed. `LatticeMixinPlugin` and `IrisCameraMixinPlugin` skip all client mixins, and `@BeanOnlyIn.Client` beans are not instantiated.
- **Headless / CI preview clients**: When running a client without a visible window (`runClientHeadless`), NeoForge's early splash window must be disabled beforehand (`earlyWindowControl = false` in `config/fml.toml`), and `-Dlattice.headless=hidden` (desktop hidden window) or `-Dlattice.headless=egl` (Linux EGL pbuffer) must be set. See [Offscreen Output and Multi-Camera Rendering](../guides/offline-rendering.md).

## 6. Modpack Reloading and Diagnostic Commands

Keep the two phases distinct when maintaining modpacks (see [Data-driven getting started](../guides/data-driven/intro.md)):

- **Registration phase (requires restart)**: `on_register` entries under `data/<namespace>/lattice/data_driven/*.json` are read from mod JARs only at startup; edits require restarting both server and client.
- **Reload phase and client assets (hot-reloadable)**: `on_reload` entries (`state_machines/`, `animation_clips/`) come from the pack stack and update on `/reload`; client `assets/<namespace>/models/model_proxy.json` and model/texture packs reload on `F3 + T`.

Built-in diagnostic commands (`/lattice_data` requires permission level 2):

- `/lattice_data errors` / `/lattice_data errors <mod>` — inspect registration and reload error buckets.
- `/lattice_proxy list` — list registered `proxy_model` / `proxy_model_be` entries.
- `/lattice_effects` / `/lattice_pbr status` — inspect client effect pipelines and PMX→PBR state.
