# CI Builds and Maven Publication

`build-nightly-lattice` builds the publication family from one commit using the nightly channel, verifies it, and uploads it to `https://maven.kycraft.cn/maven/nightly/`. It supports manual dispatch and a daily schedule at 20:17 UTC (04:17 China time); scheduled execution requires the entry workflow to be on the GitHub default branch.

## Workflows and Artifact Interfaces

The entry is `.github/workflows/build-nightly-lattice.yml`, which calls `reuse-distribution.yml`. Other callers can pass channel, serial and publish via `workflow_call`; publish defaults to false. One matrix job expands the three native builds and another expands the JNI checks; assembly and the gate collect native/JNI artifacts by naming pattern, while consumer evidence and the final distribution still cross jobs through immutable artifact IDs. The client startup matrix is gated by its overall job status.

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
| `reuse-prepare.yml` | Read the Gradle policy; freeze commit, version, channel, repository and build ID, using the short source SHA in nightly/internal file versions |
| `reuse-build-jvm.yml` | Build, verify and export into a temporary file Maven repository without production credentials |
| `reuse-native-build.yml` | Build one Box3D platform with CMake, expanded by the caller's native matrix, and require the expected library |
| `reuse-assemble.yml` | Collect the three native matrix artifacts by naming pattern, update JAR checksums and freeze a manifest |
| `reuse-consumer-check.yml` | Resolve library, public inject and plugin markers; compile resources and shaders in a separate fixture |
| `reuse-native-check.yml` | Run from the caller's JNI matrix; load JNI through the final JAR's production loader, then create, step and destroy a world |
| `reuse-client-startup-check.yml` | Expand through the caller matrix into none, create, iris and create-iris Linux Xvfb/Mesa startup checks |
| `reuse-verification-gate.yml` | Require consumer/JNI evidence to match the same manifest digest, commit and version, and require the complete JNI and client matrices to succeed |
| `reuse-publish-maven.yml` | Upload fixed files, verify retries, merge metadata and write a publication receipt |
| `reuse-repository-check.yml` | Use public HTTPS without write credentials, compare bytes and compile a Maven consumer again |

The client probe is a separate fixture and is excluded from the library. After reaching the title screen, it verifies the running Lattice context and expected adapters, then reports success through the process exit status. Logs, crash reports and the raw result remain available as diagnostics artifacts. Timeout, premature exit or a missing success result fails that matrix branch. This does not represent full gameplay or every hardware driver.

The JVM build uses one Gradle worker and a 2 GiB test heap, exits test processes on OOM and limits each test task to 15 minutes. Create JUnit runtime isolates Loconautics because its persistence listener requires an overworld, which NeoForge ephemeral test servers do not provide. Development runs retain the addon, and all test cases remain enabled.

## Organization Secrets

The nightly entry explicitly maps `KUAYUE_MAVEN_USERNAME` and `KUAYUE_MAVEN_PASSWORD` to the Reposilite token name and secret for HTTP Basic. The reusable call chain forwards these as reposilite-name/token only to publication. Build and test nodes receive no Maven write credentials.

Organization secret access must include the KasugaLibGroup/KasugaLibNext repository. Reposilite routes must cover `cn/kycraft/lattice/`, `lattice/build/` and `builder/lattice/` under the selected repository. The publisher requires rw to verify uploads, without MANAGER privileges.

## Publication Guarantees and Retries

The publisher uploads verified artifact bytes without running Gradle again. The primary coordinate remains `cn.kycraft.lattice:lattice:<full-version>`, with identical Maven and download JAR bytes. No final filename includes the GitHub Run ID or Attempt; those provenance fields remain in POM metadata and CI evidence. The server generates the md5, sha1, sha256 and sha512 sidecars for uploaded content, so CI does not treat those generated files as fixed uploads. Generator stays internal; the Gradle implementation and plugin markers are published together.

Identical existing files are reused; different files fail. A 409, connection timeout or gateway error such as Cloudflare 524 requires a download comparison. The server may have stored the body before the response timed out; matching content allows publication to continue. A failed receipt records partial publication; retries use the same plan, bundle and evidence to upload missing files. Failures do not automatically delete published versions.

Standard Reposilite PUT has no transaction across publications, so files may be partially visible during upload. After fixed files are complete, the publisher merges maven-metadata.xml and preserves prior versions. An offline index containing only this build must not replace repository history. Publication is serialized per repository group, and this CI should be the sole writer for Lattice coordinates to avoid metadata races across systems. Keep redeployment=false.

## Manual Execution and Local Checks

```bash
gh workflow run build-nightly-lattice.yml --repo KasugaLibGroup/KasugaLibNext --ref dev/pipeline
python3 -m unittest discover -s .github/ci -p 'test_*.py'
actionlint .github/workflows/reuse-*.yml .github/workflows/build-nightly-lattice.yml
```

Push events for the entry file on dev/pipeline register the new workflow with GitHub and do not publish. Manual dispatch runs the full nightly pipeline. Development branch validation does not alter the default branch or create a PR or merge.
