# CI 构建与 Maven 发布

`build nightly for kasugalib` 使用 nightly channel，从同一提交构建整个发布族，经验证后上传到 `https://maven.kycraft.cn/maven/nightly/`。可手动执行，也配置了北京时间每日 04:17 的 schedule；schedule 只有在入口位于 GitHub 默认分支时才生效。

## 工作流与数据接口

事件入口为 `.github/workflows/build-nightly-kasugalib.yml`，调用 `reuse-distribution.yml`。其他入口可通过 `workflow_call` 传入 channel、serial 和 publish，复用同一发布管线；publish 默认 false。三平台 native 构建和 JNI 检查各由一个 matrix job 展开；assembly 与 gate 按命名 pattern 汇总 native/JNI artifact，consumer 证据和最终 distribution 仍通过不可变 artifact ID 传递。四种客户端启动组合由 matrix job 的整体成功状态验收。

```mermaid
flowchart LR
    P[准备版本] --> J[JVM 构建及离线 Maven 导出]
    P --> N[三平台 native 并行构建]
    J --> A[组装最终 library 和发布清单]
    N --> A
    A --> C[独立 Maven 消费]
    A --> I[三平台最终 JAR JNI 检查]
    A --> G[四种客户端启动组合]
    C --> V[核对全部验证证据]
    I --> V
    G --> V
    V --> M[Reposilite 上传及索引合并]
    M --> R[公开 HTTPS 下载和 Maven 消费核对]
```

| 可复用文件 | 职责 |
| --- | --- |
| `reuse-prepare.yml` | 从 Gradle policy 获取版本，冻结源码 SHA、channel、仓库和 build ID；nightly/internal 文件名版本使用短源码 SHA |
| `reuse-build-jvm.yml` | 构建／检查并导出到临时文件 Maven 仓库，不使用生产凭据 |
| `reuse-native-build.yml` | 一个平台的 Box3D CMake 构建，由调用方 native matrix 展开，拒绝缺失库 |
| `reuse-assemble.yml` | 按 artifact pattern 收集三个 native matrix 结果、替换主 JAR 原生资源、更新 checksum、冻结 manifest |
| `reuse-consumer-check.yml` | 独立 fixture 解析主库、公开 inject 和插件 marker，编译资源及 shader |
| `reuse-native-check.yml` | 用最终 JAR 的生产 native 加载路径创建、推进和销毁世界，由调用方 JNI matrix 展开 |
| `reuse-client-startup-check.yml` | 由调用方 matrix 展开为 none、create、iris、create-iris 四个 Linux Xvfb/Mesa 启动检查 |
| `reuse-verification-gate.yml` | consumer/JNI 证据必须匹配同一 manifest digest、源码和版本；JNI 与客户端 matrix 必须全部成功 |
| `reuse-publish-maven.yml` | 固定文件上传、幂等核对、metadata 合并和 publication receipt |
| `reuse-repository-check.yml` | 无写入凭据访问公开仓库，核对字节并重新编译 Maven consumer |

所有游戏检查的测试探针属于独立 fixture，不进入 library JAR。客户端到达主菜单、Kasuga context 已运行且预期适配被装配后，以进程退出状态表达该 matrix 分支成功；日志、崩溃报告和原始结果仍作为 diagnostics 上传。超时、提前退出或缺少成功结果均失败。此检查不代表完整游玩或所有硬件驱动验收。

JVM 构建使用单个 Gradle worker 和 2 GiB 测试堆，测试进程在 OOM 时退出，单个测试任务设置 15 分钟超时。普通 Create JUnit 运行时隔离 Loconautics：其持久化监听器要求真实 overworld，而 NeoForge 临时测试服务器没有世界；开发运行仍保留该模组，测试用例完整保留。

## 组织 secret

nightly 入口显式接收组织中已配置的 `KUAYUE_MAVEN_USERNAME` 和 `KUAYUE_MAVEN_PASSWORD`，分别对应 Reposilite token 的 name 和 secret，以 HTTP Basic 使用；通过 `reposilite-name/token` 逐层传到发布节点。构建和测试节点没有 Maven 写入凭据。

组织 secret 的访问策略必须允许 KasugaLibNext 仓库。Reposilite route 必须覆盖目标仓库下的 `lib/kasuga/`、`kasuga/build/` 和 `builder/kasuga/` 三个路径，发布节点需要 rw 以核对上传结果；无需 MANAGER 权限。

## 发布保证与重试

发布节点只上传已验证 artifact 中的字节，不重跑 Gradle 构建。主坐标仍为 `lib.kasuga:kasuga-lib:<完整版本>`，Maven 主 JAR 与下载附件相同。所有最终文件名中的版本均不含 GitHub Run ID 和 Attempt；这些溯源字段保留在 POM 元数据和 CI 证据中。服务器自动为上传内容生成 md5、sha1、sha256、sha512 sidecar，CI 不把这些自动生成文件当作固定文件上传。generator 不发布；Gradle 插件及四个 marker 一起发布。

已有文件内容一致时复用，不一致时失败；409、连接超时和 Cloudflare 524 等网关错误必须下载核对，不能直接当作成功。服务器可能已保存文件但未及时返回响应，核对一致即可继续。失败 receipt 记录部分发布状态，重试复用同一 plan、bundle 和证据，补齐缺失文件。普通失败不自动删除远端版本。

Reposilite 标准 PUT 不提供多制品事务，上传途中可能部分可见。全部固定版本文件完成后，发布器合并 `maven-metadata.xml`，保留旧版本；不能把临时仓库中只有本次版本的索引覆盖到远端。每个仓库组的发布串行，Kasuga Maven 路径应由这个 CI 统一写入，避免其他系统并行修改索引。建议保留 `redeployment=false`。

## 手动执行与本地检查

```bash
gh workflow run build-nightly-kasugalib.yml --repo KasugaLibGroup/KasugaLibNext --ref dev/build
python3 -m unittest discover -s .github/ci -p 'test_*.py'
actionlint .github/workflows/reuse-*.yml .github/workflows/build-nightly-kasugalib.yml
```

入口在 dev/build 的文件 push 事件只用于 GitHub 发现新 workflow，不进行发布；手动执行会完成整条 nightly 管线。开发分支上的验证不改变默认分支，也不会自动建立 PR 或合并。
