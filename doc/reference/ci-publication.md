# CI 构建与 Maven 发布

`build-nightly-lattice` 从同一提交构建发布族，按 nightly channel 验证并上传至 `https://maven.kycraft.cn/maven/nightly/`。入口支持手动触发，并在每天 20:17 UTC（中国时间 04:17）定时运行；定时执行要求入口工作流位于 GitHub 默认分支。

## 工作流与制品接口

入口为 `.github/workflows/build-nightly-lattice.yml`，内部调用 `reuse-distribution.yml`。其他调用方可以通过 `workflow_call` 传入 channel、serial、publish 与 trusted；publish 默认为 false，trusted 默认为 false。三平台原生构建与三平台 JNI 校验都使用动态矩阵：`prepare` 只在 ubuntu 上计算并恢复原生缓存，未命中的平台才进入 `reuse-native-build.yml` 矩阵；`assemble` 之后由 ubuntu 的 `reuse-jni-cache.yml` 恢复/生成证据，未命中的平台才进入 `reuse-native-check.yml` 矩阵。合并与门禁按命名模式收集原生/JNI 制品，消费者证据与最终发行包仍通过不可变 artifact ID 跨作业传递。客户端启动矩阵受作业整体状态门控。

```mermaid
flowchart LR
    P[准备版本] --> J[JVM 构建与离线 Maven 导出]
    P --> N[三平台并行构建原生库]
    J --> A[合并最终库与清单]
    N --> A
    A --> C[独立 Maven 消费者]
    A --> I[最终 JAR 三平台 JNI 校验]
    A --> G[四种客户端启动组合]
    C --> V[校验全部证据]
    I --> V
    G --> V
    V --> M[上传 Reposilite 并合并元数据]
    M --> R[公开 HTTPS 与 Maven 消费者复核]
```

| 可复用文件 | 职责 |
| --- | --- |
| `reuse-prepare.yml` | 读取 Gradle 发布策略；冻结提交、版本、channel、仓库与 build ID（nightly/internal 文件名使用短源码 SHA）；在 ubuntu 上计算三平台原生指纹、恢复命中的原生缓存、校验 manifest 并上传正常命名的原生制品，输出动态矩阵缺失平台列表 |
| `reuse-build-jvm.yml` | 构建、验证并导出到临时文件 Maven 仓库，不持有生产凭据 |
| `reuse-native-build.yml` | 由 prepare 输出的动态矩阵展开；用 CMake 构建单个 Box3D 平台，写出带指纹与来源元数据的 manifest，并在可信的 nightly/internal 运行中保存精确键缓存 |
| `reuse-assemble.yml` | 按命名模式收集三平台原生制品，更新 JAR 校验和并冻结清单 |
| `reuse-consumer-check.yml` | 在独立 fixture 中解析 library、公开 inject 与插件 marker，编译资源与 shader |
| `reuse-jni-cache.yml` | 在 assemble 之后于 ubuntu 上计算三平台 JNI 验证证据指纹，恢复并校验未过期且来源可信的证据，上传为正常命名的 `reused` 证据制品，输出需要新鲜验证的缺失平台动态矩阵 |
| `reuse-native-check.yml` | 由 jni-cache 输出的动态矩阵展开；通过最终 JAR 内的生产加载器加载 JNI，然后创建、推进并销毁世界，成功后在可信的 nightly/internal 运行中保存精确键证据缓存 |
| `reuse-client-startup-check.yml` | 由调用方矩阵展开为 none、create、iris、create-iris 四种 Linux Xvfb/Mesa 启动检查 |
| `reuse-verification-gate.yml` | 要求消费者证据匹配同一清单摘要、提交与版本；fresh JNI 证据沿用原校验；`reused` 证据由 gate 从当前通用 JAR 重算指纹并校验库 sha256、来源可信与 30 天 TTL，同时执行不解码的静态二进制检查，写出逐平台 fresh/reused 回执 |
| `reuse-publish-maven.yml` | 上传固定文件、校验重试、合并元数据并写出发布回执 |
| `reuse-repository-check.yml` | 不使用写凭据，通过公开 HTTPS 比较字节并重新编译 Maven 消费者 |

客户端探针是独立 fixture，不进入 library。到达标题界面后，它验证运行中的 Lattice 上下文与期望适配器，并通过进程退出状态报告成功。日志、崩溃报告与原始结果保留为诊断制品。超时、提前退出或缺失成功结果会使该矩阵分支失败。这不代表完整游戏玩法或全部硬件驱动。

JVM 构建使用单个 Gradle worker 与 2 GiB 测试堆，测试进程 OOM 时直接退出，并将每个测试任务限制为 15 分钟。Create 的 JUnit 运行时排除 Loconautics：其持久化监听器需要一个真实世界，而 NeoForge 临时测试服务器不提供。开发运行保留该附属模组，所有测试用例保持启用。

## Maven 镜像与瞬时下载重试

CI 的 `setup-lattice` 将 `.github/ci/maven-mirror.gradle` 复制到 Gradle 用户目录的 init.d，以 beforeSettings / beforeProject 注册仓库声明回调，在 settings 插件及 buildscript classpath 解析前把 Google Maven Central 镜像插入原 Central/Plugin Portal 的紧邻前方，保留原仓库回退与更早的自定义仓库优先级。镜像沿用原仓库的 content/configuration/attribute 过滤，并叠加自身的 exclusiveContent 排除，不扩大坐标范围；wrapper 的 repository descriptor copy API 保留后续声明的过滤。配置只存在于 CI Gradle 用户目录，`LATTICE_CI_GRADLE_INIT_SCRIPT` 让 TestKit 嵌套构建加载同一脚本。Python 入口只重试明确的依赖解析/下载异常段及其网络原因，最多 3 次并退避；测试或编译失败中的网络关键词不触发重试。

## 组织密钥

nightly 入口显式将 `KUAYUE_MAVEN_USERNAME` 与 `KUAYUE_MAVEN_PASSWORD` 映射为 Reposilite 的令牌名与令牌值作为 HTTP Basic。可复用调用链只向发布作业转发 `reposilite-name` / `reposilite-token`。构建与测试节点不接收 Maven 写凭据。

组织密钥的可访问范围必须包含 `KasugaLibGroup/KasugaLibNext` 仓库。Reposilite 路由必须覆盖所选仓库下的 `cn/kycraft/lattice/`、`lattice/build/` 与 `builder/lattice/`。发布器需要读写权限以校验上传，但不需要 MANAGER 权限。

## 发布保证与重试

发布器直接上传已验证的制品字节，不再运行 Gradle。主坐标保持 `cn.kycraft.lattice:lattice:<完整版本>`，Maven 与下载 JAR 字节一致。最终文件名不包含 GitHub Run ID 或 Attempt；POM build ID 稳定于源码 SHA，Run ID/Attempt 只保留在 CI 验证和发布回执中。服务器为上传内容生成 md5、sha1、sha256 与 sha512 sidecar，因此 CI 不把服务器生成的校验文件视作固定上传内容。Generator 保持内部；Gradle 插件实现与各插件 marker 一并发布。

内容相同的已有文件会复用，不同则失败。遇到 409、连接超时或网关错误（如 Cloudflare 524）需要重新下载比较。服务器可能在响应超时前已经保存请求体；内容一致即可继续发布。失败的回执记录部分发布状态；重试使用相同计划、发行包与证据上传缺失文件。失败不会自动删除已发布版本。

标准 Reposilite PUT 不提供跨制品的事务，因此上传期间文件可能部分可见。固定文件完成后，发布器合并 `maven-metadata.xml` 并保留历史版本。仅包含本次构建的离线索引不得覆盖仓库历史。发布按仓库组串行化，本 CI 应是 Lattice 坐标的唯一写入方，以避免跨系统的元数据竞争。保持 `redeployment=false`。

## 原生库与 JNI 证据缓存

三平台（`linux-x86_64`、`windows-x86_64`、`macos-aarch64`）共用同一套精确键缓存逻辑，原生库缓存与 JNI 验证证据缓存彼此独立：

- **原生库输入指纹 `native_input_hash`**：由 `modules/modelling/src/main/native/` 下真正参与编译的文件（`lattice_box3d_jni.c`、`box3d/src/**` 与 `box3d/include/**` 的 C/H/inl、各级 CMakeLists.txt）、平台标识与编译配置（`Release` 构建类型、库名 `lattice_box3d`、macOS 的 `CMAKE_OSX_ARCHITECTURES=arm64`、classifier）以及 `NATIVE_INPUT_SCHEMA=2` 常量组成，还包括 `modules/modelling/build.gradle` 中 `LATTICE NATIVE CLASSIFIER` / `LATTICE NATIVE BUILD` 标记区间的实际参数和任务实现；区间外无关修改不失效缓存。`README.md`、`BOX3D_SOURCES.json` 和 `box3d/LICENSE` 不参与指纹（二进制不变；上游完整性仍由 `verifyBox3DUpstream` 保证）。缓存键为 `lattice-native-<platform>-v1-<hash>`。
- **验证证据指纹 `evidence_fingerprint(platform, bundle_jar)`**：由当前组装后的通用 JAR 内该平台原生库字节哈希、JNI 绑定相关类字节（`NativeBox3D.class` 与 `Box3DBackend.class`）、`.github/ci/fixtures/native/**` 探针内容（忽略 `build`/`.gradle`）以及 `VERIFICATION_VERSION` / 指纹 schema 常量组成。缓存键为 `lattice-evidence-<platform>-v1-<fingerprint>`。
- 两个缓存都只使用精确键，不使用 `restore-keys`；只有成功作业才保存缓存，精确键不可覆盖。
- Windows 的 native 与 JNI 证据缓存由 Windows runner 保存、由 ubuntu 的 prepare/jni-cache 恢复，因此这些步骤显式开启 `actions/cache` 的 `enableCrossOsArchive: true`，并使用仅限 Windows 的 `v2` 键后缀（Linux/macOS 保持 `v1` 且不使用跨 OS 模式，现有缓存不受影响）；旧的 Windows `v1` 条目视为过期未命中。

### 信任边界与 TTL

只有可信触发能读写缓存：`schedule` 的 nightly，以及受信任仓库分支上的 `workflow_dispatch`。`build.yml` 的 push/PR 路径显式传 `trusted: false`，`pull_request` 事件在可复用作业内也被拒绝。缓存复用仅对 `nightly`、`internal` 通道启用；`release` 及其它正式通道始终强制新鲜原生构建与新鲜 JNI 验证。

动态矩阵为空（全部平台缓存命中）时，`reuse-distribution.yml` 中 `assemble` 及下游 `consumer`、`jni-cache`、`client`、`jni`、`verification`、`publish`、`repository-check` 都使用基于 `needs.*.result` 的显式 `if` 条件（配合 `!cancelled()`），不会因被跳过的 `native` 祖先触发 GitHub 隐式 `success()` 而整片跳过造成假绿；真实失败或取消仍会阻断下游与发布。
JNI 证据复用有 30 天 TTL（从最初新鲜验证的 `verified_at` 起算）。过期、schema/verification_version 不符、指纹不符、库 sha256 不符、来源不可信、缺少来源字段或缓存文件损坏都按未命中处理并回到新鲜平台校验。命中恢复的原生/证据都会重新校验 manifest、期望指纹与库 sha256；不合法则视为未命中。需要新鲜构建或校验却因 runner 排队失败或被取消时，流程失败而不会用旧证据顶替。

### 命中恢复、动态矩阵与回执

- ubuntu 的 `prepare` 一次计算三平台指纹与缓存键，恢复命中平台的原生缓存并校验 `native_input_hash`/`sha256`/来源字段，补充 `reused: true` 与来源运行链接、commit、验证时间，再上传为正常命名的 `native-<run_id>-<run_attempt>-<platform>` 产物。只有未命中平台进入动态 `fromJSON` 矩阵，按 `linux-x86_64 → ubuntu-24.04`、`windows-x86_64 → windows-2022`、`macos-aarch64 → macos-15` 映射到对应 runner。
- `assemble` 校验每个平台 manifest 的 `native_input_hash` 等于当前期望值、dylib 文件 sha256 等于 manifest 记录值；不再用 `source_sha`/`version` 必须等于本次运行的旧规则拒绝复用库。打包 provenance 记录在最终 `manifest.json` 的 `natives` 字段。
- `assemble` 后的 ubuntu 作业计算 `evidence_fingerprint` 并查三平台证据缓存：合法命中时写出 `reused` 证据 JSON（含 `mode: reused`、`success: true`、`fingerprint`、该平台库 `sha256`、来源运行链接/commit/时间、`source_trusted`、`source_repository`、`verification_version` 与 schema）并上传为正常命名的 `jni-evidence-...-<platform>` 产物，不启动平台 runner；未命中平台进入动态矩阵在对应系统重新校验，成功后保存证据缓存。Linux 与 Windows 与 macOS 使用同一套复用逻辑。
- 验证 gate 对 fresh 证据保持原有 `source_sha`/`version`/`bundle_sha256`/`success` 校验；对 `reused` 证据自己从当前通用 JAR 重算指纹并校验指纹、库哈希、来源可信与 30 天 TTL，同时在 ubuntu 上用纯 Python 做不解码执行的静态检查（ELF/Mach-O/PE 头、64 位与平台架构、JNI 符号标记（静态检查，不执行））。`verification.json` 增加 `native` 字段，逐平台标明 `mode`（`fresh`/`reused`）、`source_run_url`、`source_commit`、`fingerprint`、`age_seconds` 与 `verified_at`；发布与 repository-check 继续消费该回执。
- 若缓存条目在 30 天后仍存在，精确键不可覆盖，届时会按过期未命中处理并执行新鲜校验；fresh 结果仍通过 gate。原生配置/源码变更使原生缓存失效；最终库字节、绑定或探针变更使 JNI 证据缓存失效。

### 已删除的重复流水线

`build.yml` 现在只保留单一的 `distribution` 调用（`trusted: false`，覆盖 push 与 PR），旧的 `build` 三平台矩阵和 `package-universal` 作业已删除；原有通用 JAR 检查能力（聚合 JAR 结构、版本、渲染类、shader、三平台原生产物与平台模式）已移入可复用流水线的 `check_jar`。`render-harness.yml` 的 `portable-harness-build` 从 Windows/macOS 矩阵改为只在 ubuntu 运行（它只做编译入口与逻辑测试，不依赖宿主系统）；`mesa-regression` 保留。

## 手动执行与本地检查

```bash
gh workflow run build-nightly-lattice.yml --repo KasugaLibGroup/KasugaLibNext --ref dev/pipeline
python3 -m unittest discover -s .github/ci -p 'test_*.py'
actionlint .github/workflows/reuse-*.yml .github/workflows/build-nightly-lattice.yml
```

入口文件在 `dev/pipeline` 上的 push 事件会向 GitHub 注册新工作流且不执行发布。手动触发运行完整 nightly 流水线。开发分支验证不会改变默认分支，也不会创建 PR 或合并。

## 重复发布与选择性重跑

固定 POM 不包含变化的 run/attempt；Gradle JAR 禁用文件时间戳、固定文件顺序，Python 对 base/native entry 统一 ZIP 时间和元数据并排序，同版本、同输入的固定 Maven 文件可按字节复用。首次采用 schema 2 会使三平台原生缓存一次性失效；不覆盖同版本的已有不同字节文件。

原生与 JNI 下载 pattern 收集同 run 的所有 attempt，并保留独立目录；assemble/gate 逐项校验，按平台选择最新有效候选，拒绝同 attempt 的重复有效记录。`artifact_run_id` / `artifact_run_attempt` 与缓存来源分开记录。先前 attempt 的 fresh JNI 若对应旧 manifest，只在同 run/同源码版本且重算当前库哈希、绑定/探针指纹完全匹配时沿用；旧失败、错误输入或不可信跨 run 证据不会代替真实失败作业的状态。发布前预检及 PUT 后回读的 GET 对网络错误、429、5xx 最多重试 4 次，401/403 直接失败，404 仍表示不存在。
