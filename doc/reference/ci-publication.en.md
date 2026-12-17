# CI Builds and Maven Publication

`build-nightly-lattice` builds the publication family from one commit using the nightly channel, verifies it, and uploads it to `https://maven.kycraft.cn/maven/nightly/`. It supports manual dispatch and a daily schedule at 20:17 UTC (04:17 China time); scheduled execution requires the entry workflow to be on the GitHub default branch.

## Workflows and Artifact Interfaces

The entry is `.github/workflows/build-nightly-lattice.yml`, which calls `reuse-distribution.yml`. Other callers can pass channel, serial, publish and trusted via `workflow_call`; publish and trusted default to false. Native builds and JNI checks both use dynamic matrices: `prepare` computes and restores native caches only on ubuntu, and only missed platforms enter the `reuse-native-build.yml` matrix; after assembly the ubuntu `reuse-jni-cache.yml` restores or creates evidence and only missed platforms enter `reuse-native-check.yml`. Assembly and the gate collect native/JNI artifacts by naming pattern, while consumer evidence and the final distribution still cross jobs through immutable artifact IDs. The client startup matrix is gated by its overall job status.

```mermaid
flowchart LR
    P[Prepare version] --> J[JVM build and offline Maven export]
    P --> N[Build three native platforms in parallel]
    J --> A[Assemble final library and manifest]
    N --> A
    A --> C[Independent Maven consumer]
    A --> I[Final JAR JNI checks on three platforms]
    A --> G[Four client startup combinations]
    C --> V[Verify all evidence]
    I --> V
    G --> V
    V --> M[Reposilite upload and metadata merge]
    M --> R[Public HTTPS and Maven consumer verification]
```

| Reusable file | Responsibility |
| --- | --- |
| `reuse-prepare.yml` | Read the Gradle policy; freeze commit, version, channel, repository and build ID (short source SHA in nightly/internal versions); compute three native fingerprints on ubuntu, restore hit caches, validate manifests and upload normally named native artifacts, then output the missed-platform matrix |
| `reuse-build-jvm.yml` | Build, verify and export into a temporary file Maven repository without production credentials |
| `reuse-native-build.yml` | Expand from the prepare dynamic matrix; build one Box3D platform with CMake, write a manifest with fingerprint and provenance, save the exact-key cache after success on trusted nightly/internal runs, and require the expected library |
| `reuse-assemble.yml` | Collect the three native matrix artifacts by naming pattern, update JAR checksums and freeze a manifest |
| `reuse-consumer-check.yml` | Resolve library, public inject and plugin markers; compile resources and shaders in a separate fixture |
| `reuse-jni-cache.yml` | After assembly, run on ubuntu to compute three evidence fingerprints, restore and validate unexpired trusted evidence, upload normally named `reused` evidence artifacts, and output the dynamic matrix of platforms needing fresh verification |
| `reuse-native-check.yml` | Run from the jni-cache dynamic matrix; load JNI through the final JAR's production loader, then create, step and destroy a world, saving the exact-key evidence cache after success on trusted nightly/internal runs |
| `reuse-client-startup-check.yml` | Expand through the caller matrix into none, create, iris and create-iris Linux Xvfb/Mesa startup checks |
| `reuse-verification-gate.yml` | Require consumer evidence to match the same manifest digest, commit and version; keep original checks for fresh JNI evidence; for `reused` evidence recompute the fingerprint from the current aggregate JAR and verify library sha256, trusted provenance and 30-day TTL, plus a non-executing static binary check on ubuntu; write a per-platform fresh/reused receipt |
| `reuse-publish-maven.yml` | Upload fixed files, verify retries, merge metadata and write a publication receipt |
| `reuse-repository-check.yml` | Use public HTTPS without write credentials, compare bytes and compile a Maven consumer again |

The client probe is a separate fixture and is excluded from the library. After reaching the title screen, it verifies the running Lattice context and expected adapters, then reports success through the process exit status. Logs, crash reports and the raw result remain available as diagnostics artifacts. Timeout, premature exit or a missing success result fails that matrix branch. This does not represent full gameplay or every hardware driver.

The JVM build uses one Gradle worker and a 2 GiB test heap, exits test processes on OOM and limits each test task to 15 minutes. Create JUnit runtime isolates Loconautics because its persistence listener requires an overworld, which NeoForge ephemeral test servers do not provide. Development runs retain the addon, and all test cases remain enabled.

## Maven Mirror and Transient Download Retries

CI `setup-lattice` copies `.github/ci/maven-mirror.gradle` into the Gradle user home init.d directory. beforeSettings / beforeProject register repository declaration callbacks before settings plugins and buildscript classpaths resolve. The Google Maven Central mirror is inserted immediately before the original Central/Plugin Portal repository, preserving its fallback and the priority of earlier custom repositories. It retains original content/configuration/attribute filters plus its own exclusiveContent exclusions; the wrapper repository descriptor copy API preserves filters declared later without broadening available coordinates. This only affects the CI Gradle user home. `LATTICE_CI_GRADLE_INIT_SCRIPT` also applies it to nested TestKit builds. Python retries at most 3 times with backoff only for explicit dependency resolution/download failure sections with network causes; network words in test or compilation failures never trigger retries.

## Organization Secrets

The nightly entry explicitly maps `KUAYUE_MAVEN_USERNAME` and `KUAYUE_MAVEN_PASSWORD` to the Reposilite token name and secret for HTTP Basic. The reusable call chain forwards these as reposilite-name/token only to publication. Build and test nodes receive no Maven write credentials.

Organization secret access must include the KasugaLibGroup/KasugaLibNext repository. Reposilite routes must cover `cn/kycraft/lattice/`, `lattice/build/` and `builder/lattice/` under the selected repository. The publisher requires rw to verify uploads, without MANAGER privileges.

## Publication Guarantees and Retries

The publisher uploads verified artifact bytes without running Gradle again. The primary coordinate remains `cn.kycraft.lattice:lattice:<full-version>`, with identical Maven and download JAR bytes. No final filename includes the GitHub Run ID or Attempt; POM build IDs are stable for the source SHA, while Run ID/Attempt remain only in CI verification and publication receipts. The server generates the md5, sha1, sha256 and sha512 sidecars for uploaded content, so CI does not treat those generated files as fixed uploads. Generator stays internal; the Gradle implementation and plugin markers are published together.

Identical existing files are reused; different files fail. A 409, connection timeout or gateway error such as Cloudflare 524 requires a download comparison. The server may have stored the body before the response timed out; matching content allows publication to continue. A failed receipt records partial publication; retries use the same plan, bundle and evidence to upload missing files. Failures do not automatically delete published versions.

Standard Reposilite PUT has no transaction across publications, so files may be partially visible during upload. After fixed files are complete, the publisher merges maven-metadata.xml and preserves prior versions. An offline index containing only this build must not replace repository history. Publication is serialized per repository group, and this CI should be the sole writer for Lattice coordinates to avoid metadata races across systems. Keep redeployment=false.

## Native and JNI Evidence Caching

The three platforms (`linux-x86_64`, `windows-x86_64`, `macos-aarch64`) share one exact-key caching contract. Native-library caching and JNI verification-evidence caching are independent:

- **Native input fingerprint `native_input_hash`**: computed from the files under `modules/modelling/src/main/native/` that actually participate in compilation (`lattice_box3d_jni.c`, C/H/inl under `box3d/src/**` and `box3d/include/**`, all CMakeLists.txt), platform identity, compile/link configuration (`Release` build type, library name `lattice_box3d`, macOS `CMAKE_OSX_ARCHITECTURES=arm64`, classifier) and `NATIVE_INPUT_SCHEMA=2`, including the actual parameters and task implementation inside the `LATTICE NATIVE CLASSIFIER` / `LATTICE NATIVE BUILD` sections of `modules/modelling/build.gradle`; unrelated edits outside those sections do not invalidate caches. `README.md`, `BOX3D_SOURCES.json` and `box3d/LICENSE` are excluded (they do not change the binary; upstream integrity remains enforced by `verifyBox3DUpstream`). Cache key: `lattice-native-<platform>-v1-<hash>`.
- **Evidence fingerprint `evidence_fingerprint(platform, bundle_jar)`**: computed from the assembled aggregate JAR's native library bytes for that platform, JNI binding class bytes (`NativeBox3D.class` and `Box3DBackend.class`), probe content under `.github/ci/fixtures/native/**` (ignoring `build`/`.gradle`) and the `VERIFICATION_VERSION` / fingerprint schema constants. Cache key: `lattice-evidence-<platform>-v1-<fingerprint>`.
- Both caches use exact keys only, with no `restore-keys`; only successful jobs save caches, and exact keys are immutable.
- Windows native and JNI evidence caches are saved on Windows runners and restored by the ubuntu prepare/jni-cache jobs, so those steps explicitly set `actions/cache`'s `enableCrossOsArchive: true` and use a Windows-only `v2` key suffix (Linux/macOS stay on `v1` without cross-OS mode, leaving existing caches valid); legacy Windows `v1` entries count as expired misses.

### Trust Boundary and TTL

Only trusted triggers can read or write caches: scheduled nightly runs and `workflow_dispatch` on trusted repository branches. The `build.yml` push/PR path passes `trusted: false` explicitly, and `pull_request` is also rejected inside the reusable jobs. Cache reuse is enabled only for `nightly` and `internal` channels; `release` and other formal channels always force fresh native builds and fresh JNI verification.

When a dynamic matrix is empty (all platform caches hit), `assemble` and its downstream `consumer`, `jni-cache`, `client`, `jni`, `verification`, `publish` and `repository-check` jobs in `reuse-distribution.yml` use explicit `needs.*.result`-based `if` conditions with `!cancelled()`, so a skipped `native` ancestor no longer triggers GitHub's implicit `success()` and silently skips the whole chain as a false green; real failures or cancellations still block downstream work and publication.
JNI evidence reuse has a 30-day TTL counted from the original fresh verification `verified_at`. Expired, schema/verification_version mismatch, fingerprint mismatch, library sha256 mismatch, untrusted source, missing provenance fields or corrupted cache files are treated as misses and fall back to fresh platform verification. Restored native/evidence caches revalidate the manifest, expected fingerprint and library sha256; invalid entries count as misses. If fresh verification or a build is required but runner queueing fails or is cancelled, the pipeline fails instead of substituting old evidence.

### Hits, Dynamic Matrices and Receipt

- The ubuntu `prepare` node computes all three fingerprints and keys once, restores hit native caches, validates `native_input_hash`/`sha256`/provenance, adds `reused: true` plus source run link, commit and verification time, and uploads normally named `native-<run_id>-<run_attempt>-<platform>` artifacts. Only missed platforms enter the dynamic `fromJSON` matrix mapping `linux-x86_64 → ubuntu-24.04`, `windows-x86_64 → windows-2022`, `macos-aarch64 → macos-15`.
- `assemble` verifies each platform manifest's `native_input_hash` equals the current expected value and the dylib sha256 equals the manifest value; it no longer rejects reused libraries using the old `source_sha`/`version` equality rule. Packaging provenance is recorded in the final `manifest.json` `natives` field.
- After assembly, the ubuntu job computes `evidence_fingerprint` and looks up three evidence caches: valid hits emit `reused` evidence JSON (`mode: reused`, `success: true`, `fingerprint`, platform library `sha256`, source run link/commit/time, `source_trusted`, `source_repository`, `verification_version` and schema) uploaded as normally named `jni-evidence-...-<platform>` artifacts without starting platform runners; misses enter the dynamic matrix for fresh verification on the matching system and save the evidence cache after success. Linux, Windows and macOS share the same reuse logic.
- The verification gate keeps `source_sha`/`version`/`bundle_sha256`/`success` checks for fresh evidence. For `reused` evidence it recomputes the fingerprint from the current aggregate JAR and validates the fingerprint, library hash, trusted provenance and 30-day TTL, plus a non-executing static binary check implemented in Python on ubuntu (ELF/Mach-O/PE headers, 64-bit platform architecture and JNI symbol marker (a static, non-executing check)). `verification.json` adds a `native` field marking per-platform `mode` (`fresh`/`reused`), `source_run_url`, `source_commit`, `fingerprint`, `age_seconds` and `verified_at`; publication and repository-check keep consuming this receipt.
- If an entry is still present after the 30-day TTL, the immutable exact key cannot be overwritten, so it is treated as an expired miss and fresh verification runs; fresh results still pass the gate. Native configuration/source changes invalidate native caches; final library bytes, binding or probe changes invalidate JNI evidence.

### Removed Duplicate Pipelines

`build.yml` now keeps only the single `distribution` call (`trusted: false`, covering push and PR); the old `build` three-platform matrix and `package-universal` job were removed. Their aggregate-JAR validation capability (structure, version, rendering classes, shaders, three-platform natives and platform patterns) moved into the reusable `check_jar`. `render-harness.yml`'s `portable-harness-build` moved from a Windows/macOS matrix to ubuntu only (it only compiles entry points and runs logic tests without host-OS dependence); `mesa-regression` remains.

## Manual Execution and Local Checks

```bash
gh workflow run build-nightly-lattice.yml --repo KasugaLibGroup/KasugaLibNext --ref dev/pipeline
python3 -m unittest discover -s .github/ci -p 'test_*.py'
actionlint .github/workflows/reuse-*.yml .github/workflows/build-nightly-lattice.yml
```

Push events for the entry file on dev/pipeline register the new workflow with GitHub and do not publish. Manual dispatch runs the full nightly pipeline. Development branch validation does not alter the default branch or create a PR or merge.

## Repeated Publication and Selective Reruns

Fixed POMs exclude changing run/attempt values. Gradle JARs disable file timestamps and use reproducible order; Python normalizes ZIP metadata/timestamps and sorts base/native entries. Identical versions and inputs therefore reuse identical fixed Maven bytes. Schema 2 invalidates all three native caches once; existing different bytes at the same version remain conflicts.

Native/JNI patterns collect all attempts of the same run and keep separate directories. Assemble/gate validate every candidate, select the latest valid one per platform, and reject duplicate valid records within an attempt. `artifact_run_id` / `artifact_run_attempt` are separate from cached source provenance. Fresh JNI with an earlier manifest can carry forward only within the same run/source/version after matching the current library hash and binding/probe fingerprint. Old failures, wrong inputs or untrusted cross-run evidence cannot replace a failed job status. Preflight and PUT read-back GETs retry network errors, 429 and 5xx at most 4 times; 401/403 fail immediately, while 404 still means absent.
