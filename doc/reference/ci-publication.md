# CI 构建与 Maven 发布

`build-nightly-lattice` 从同一提交构建发布族，按 nightly channel 验证并上传至 `https://maven.kycraft.cn/maven/nightly/`。入口支持手动触发，并在每天 20:17 UTC（中国时间 04:17）定时运行；定时执行要求入口工作流位于 GitHub 默认分支。

## 工作流与制品接口

入口为 `.github/workflows/build-nightly-lattice.yml`，内部调用 `reuse-distribution.yml`。其他调用方可以通过 `workflow_call` 传入 channel、serial 与 publish；publish 默认为 false。一个矩阵作业展开三平台原生构建，另一个展开 JNI 校验；合并与门禁按命名模式收集原生/JNI 制品，消费者证据与最终发行包仍通过不可变 artifact ID 跨作业传递。客户端启动矩阵受作业整体状态门控。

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
| `reuse-prepare.yml` | 读取 Gradle 发布策略；冻结提交、版本、channel、仓库与 build ID，nightly/internal 文件名使用短源码 SHA |
| `reuse-build-jvm.yml` | 构建、验证并导出到临时文件 Maven 仓库，不持有生产凭据 |
| `reuse-native-build.yml` | 用 CMake 构建单个 Box3D 平台（由调用方矩阵展开），并校验期望库文件存在 |
| `reuse-assemble.yml` | 按命名模式收集三平台原生制品，更新 JAR 校验和并冻结清单 |
| `reuse-consumer-check.yml` | 在独立 fixture 中解析 library、公开 inject 与插件 marker，编译资源与 shader |
| `reuse-native-check.yml` | 由调用方 JNI 矩阵展开；通过最终 JAR 内的生产加载器加载 JNI，然后创建、推进并销毁世界 |
| `reuse-client-startup-check.yml` | 由调用方矩阵展开为 none、create、iris、create-iris 四种 Linux Xvfb/Mesa 启动检查 |
| `reuse-verification-gate.yml` | 要求消费者/JNI 证据匹配同一清单摘要、提交与版本，并要求完整 JNI 与客户端矩阵成功 |
| `reuse-publish-maven.yml` | 上传固定文件、校验重试、合并元数据并写出发布回执 |
| `reuse-repository-check.yml` | 不使用写凭据，通过公开 HTTPS 比较字节并重新编译 Maven 消费者 |

客户端探针是独立 fixture，不进入 library。到达标题界面后，它验证运行中的 Lattice 上下文与期望适配器，并通过进程退出状态报告成功。日志、崩溃报告与原始结果保留为诊断制品。超时、提前退出或缺失成功结果会使该矩阵分支失败。这不代表完整游戏玩法或全部硬件驱动。

JVM 构建使用单个 Gradle worker 与 2 GiB 测试堆，测试进程 OOM 时直接退出，并将每个测试任务限制为 15 分钟。Create 的 JUnit 运行时排除 Loconautics：其持久化监听器需要一个真实世界，而 NeoForge 临时测试服务器不提供。开发运行保留该附属模组，所有测试用例保持启用。

## 组织密钥

nightly 入口显式将 `KUAYUE_MAVEN_USERNAME` 与 `KUAYUE_MAVEN_PASSWORD` 映射为 Reposilite 的令牌名与令牌值作为 HTTP Basic。可复用调用链只向发布作业转发 `reposilite-name` / `reposilite-token`。构建与测试节点不接收 Maven 写凭据。

组织密钥的可访问范围必须包含 `KasugaLibGroup/KasugaLibNext` 仓库。Reposilite 路由必须覆盖所选仓库下的 `cn/kycraft/lattice/`、`lattice/build/` 与 `builder/lattice/`。发布器需要读写权限以校验上传，但不需要 MANAGER 权限。

## 发布保证与重试

发布器直接上传已验证的制品字节，不再运行 Gradle。主坐标保持 `cn.kycraft.lattice:lattice:<完整版本>`，Maven 与下载 JAR 字节一致。最终文件名不包含 GitHub Run ID 或 Attempt；这些来源信息保留在 POM 元数据与 CI 证据中。服务器为上传内容生成 md5、sha1、sha256 与 sha512 sidecar，因此 CI 不把服务器生成的校验文件视作固定上传内容。Generator 保持内部；Gradle 插件实现与各插件 marker 一并发布。

内容相同的已有文件会复用，不同则失败。遇到 409、连接超时或网关错误（如 Cloudflare 524）需要重新下载比较。服务器可能在响应超时前已经保存请求体；内容一致即可继续发布。失败的回执记录部分发布状态；重试使用相同计划、发行包与证据上传缺失文件。失败不会自动删除已发布版本。

标准 Reposilite PUT 不提供跨制品的事务，因此上传期间文件可能部分可见。固定文件完成后，发布器合并 `maven-metadata.xml` 并保留历史版本。仅包含本次构建的离线索引不得覆盖仓库历史。发布按仓库组串行化，本 CI 应是 Lattice 坐标的唯一写入方，以避免跨系统的元数据竞争。保持 `redeployment=false`。

## 手动执行与本地检查

```bash
gh workflow run build-nightly-lattice.yml --repo KasugaLibGroup/KasugaLibNext --ref dev/pipeline
python3 -m unittest discover -s .github/ci -p 'test_*.py'
actionlint .github/workflows/reuse-*.yml .github/workflows/build-nightly-lattice.yml
```

入口文件在 `dev/pipeline` 上的 push 事件会向 GitHub 注册新工作流且不执行发布。手动触发运行完整 nightly 流水线。开发分支验证不会改变默认分支，也不会创建 PR 或合并。
