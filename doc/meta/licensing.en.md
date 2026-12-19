# License and Redistribution

[Lattice](../../LICENSE.txt) uses the MIT License for project code, assets and documentation, including the local JNI bridge. Keep the copyright and permission notices with copies or substantial portions. Mod metadata declares MIT.

Vendored [Box3D](../../modules/modelling/src/main/native/box3d/LICENSE) retains its own MIT license (© 2026 Erin Catto). When bundling or repackaging Lattice, preserve the [third-party notices](../../modules/modelling/THIRD_PARTY_NOTICES.md) and the licenses of included dependencies.

## Bundled Third-Party Components and Notices

The repository includes explicit third-party license and notice files for:

| Component | License | Repository and JAR Locations | Notes |
| --- | --- | --- | --- |
| Box3D (commit `336263320469e5e9febfe18697ab562488f7e97a`) | MIT License (`Copyright (c) 2026 Erin Catto`) | Sources under `modules/modelling/src/main/native/box3d/`, license in `box3d/LICENSE`; packaged into `META-INF/THIRD_PARTY_NOTICES.md` and `META-INF/licenses/box3d-LICENSE.txt` | Upstream directory is kept immutable (`:modules:modelling:verifyBox3DUpstream`) and statically linked into `lattice_box3d` |
| Caliko `1.3.8` | MIT License (`Copyright (c) 2016-2020 Alastair Lansley / Federation University Australia`) | `modules/render-core/libs/caliko-1.3.8.jar` and `caliko-LICENSE.txt`; packaged into `META-INF/licenses/caliko-LICENSE.txt` in `render-core`, `modelling`, and `library` JARs | Unmodified official `1.3.8` core JAR (SHA-256 recorded in `modules/render-core/libs/README.md`) |
| JetBrains Mono font | SIL Open Font License 1.1 | `modules/modelling/src/contentTesting/resources/assets/lattice_demo/font/OFL-JetBrainsMono.txt` | Resides in `contentTesting` only; excluded from production JARs |

## `shadowJar` Embedding vs. External Runtime Dependencies

The Gradle build explicitly separates embedded libraries from external dependencies:

1. **Aggregate distribution `modules/library` (`shadowJar` `-all`)**:
   - Aggregates `core`, `modelling`, `iris-compat`, `render-core`, `render-opengl`, `create`, `data-driven`, `scripting`, `inject`, `utils`, `shader`, and `formula` into one NeoForge mod JAR (`mod_id=lattice`).
   - Uses `MicronautServiceShadowTransformer` and Shadow relocations to relocate `io.micronaut`, `jakarta.inject`, `jakarta.annotation`, and `cn.kycraft.lattice.inject` under `cn.kycraft.lattice.vendors.*`.
   - Embeds `de.javagl:jgltf-model:2.0.4`, `de.javagl:jgltf-impl-v2:2.0.4`, `caliko-1.3.8.jar`, and `com.google.zxing:core:3.5.3` (`modules/core`'s `-all` JAR also embeds `org.jgrapht:jgrapht-core:1.5.2`).
   - Note: These Maven dependencies (Micronaut, jgltf, ZXing, JGraphT, etc.) do not have separate upstream `LICENSE`/`NOTICE` text files checked into the repository; any authorized distribution of shaded `-all` artifacts must preserve `META-INF/THIRD_PARTY_NOTICES.md` and `META-INF/licenses/` and verify the upstream terms of those Maven libraries.
2. **Explicitly excluded or optional external components**:
   - **Iris and Sodium**: `modules/modelling/build.gradle` explicitly excludes `libs:iris:.*` and `libs:sodium:.*` from `shadowJar`; runtime integration goes through `modules/iris-compat`.
   - **Sable / Aeronautics, Create, CC:Tweaked, LDLib2, LDLib2 Compose, ModernUI**: Supplied by the user mod environment or optional adapter mods; not embedded in `lattice-library`.
   - **Javet V8 natives** (`external/slp/javet`): The adapter declares the Java `javet:5.0.1` dependency (and `httpclient:4.5.13`), while platform V8 shared libraries are fetched at runtime by `JavetDownloader` into `<gameDir>/native-libraries/javet/` rather than bundled inside the mod JAR.
   - **Shader DSL · V8** (`modules/shader-v8`): Declares Javet as a Maven dependency. The host supplies the matching V8 native library; neither is shaded into `lattice-library`.
   - **GraalPy** (`external/slp/graalpy`): The companion mod’s `shadowJar` bundles `polyglot`, `python-language`, `truffle-runtime` and their dependencies. The platform-specific `python-isolate-<os>-<arch>` archive is distributed separately.
3. **JPMS module-layer split-package constraint**:
   - Under ModDevGradle / FML's JPMS module layer, two JARs on the runtime module path cannot export the same Java packages. Downstream mods consuming `lattice-library`'s shadowed `-all` JAR alongside `lattice-inject` must exclude standalone `cn.kycraft.lattice:utils` from runtime classpaths to avoid startup `ResolutionException` (see the `KuaYue` setup in [Consumers](users.md)).
