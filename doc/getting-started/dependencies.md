# 依赖与运行环境

本页列出 KasugaLibNext 的基础运行环境、构建工具链、仓库坐标、模块划分与可选运行时依赖，均以当前仓库源码与 Gradle 构建配置为准。

## 运行环境与工具链版本

下表来自根目录 `gradle.properties`、`build.gradle`、`gradle/wrapper/gradle-wrapper.properties` 与 `modules/library/src/main/templates/META-INF/neoforge.mods.toml`：

| 项目 | 要求 / 锁定版本 | 来源 |
| --- | --- | --- |
| Java | Java 21（`JavaLanguageVersion.of(21)`） | `build.gradle` |
| Gradle | `8.14.3`（Wrapper `gradle-8.14.3-bin.zip`） | `gradle/wrapper/gradle-wrapper.properties` |
| Minecraft | `1.21.1`（范围 `[1.21.1]`） | `gradle.properties` |
| Mod Loader | NeoForge `21.1.268`（`javafml`，FML 范围 `[1,)`） | `gradle.properties`、`neoforge.mods.toml` |
| ModDevGradle | `net.neoforged.moddev` `2.0.107` | `build.gradle` |
| Parchment 映射 | MC `1.21.1` / `2024.11.17` | `gradle.properties` |
| Shadow 插件 | `com.gradleup.shadow` `9.0.2` | `modules/library/build.gradle` |
| Lombok | `1.18.42`（子工程编译期自动注入） | `build.gradle`、`gradle.properties` |

> **不支持 Fabric**：仓库中所有模组工程仅配置了 `net.neoforged.moddev` 与 `javafml`。
>
> **关于版本目录**：本仓库未使用 `gradle/libs.versions.toml`；所有共享版本属性集中定义在根目录 `gradle.properties`（个别扩展子模块也在各自 `build.gradle` / `gradle.properties` 中声明 NeoForge `21.1.268`）。

## 模组标识与发布产物

聚合模组 `:modules:library` 在运行期注册的 NeoForge 元数据如下：

| 字段 | 值 | 说明 |
| --- | --- | --- |
| `modId` | `kasuga_lib` | 运行时模组 ID（`KasugaLib.MODID`） |
| `displayName` | `KasugaLib Next` | 显示名称 |
| `group` | `lib.kasuga` | Gradle `mod_group_id` |
| `version` | `<基础版本>-<channel 后缀>` | `mod_version=1.0.0` 是基础版本；默认生成 `1.0.0-nightly-local`，模组元数据使用完整版本 |
| 默认归档名 | `kasuga-lib-<完整版本>-all.jar` | 发布约定将聚合工程映射为 `kasuga-lib`；`shadowJar` 带 `all` 分类器 |

> **聚合主包不能用普通 library 瘦 JAR 替代**：core/modelling 等内部模块也不应与聚合主包重复加载。独立公开 inject 是另一套原包名 API，按下游需求保留；独立 utils 与聚合主包的同名包则需要避免重复进入运行时。

### 当前仓库与发布状态

源码复合构建和 Maven 制品消费均受支持。主坐标为 `lib.kasuga:kasuga-lib:<完整版本>`，主附件是无 classifier 的完整 Shadow 聚合 JAR；Maven 文件名为 `kasuga-lib-<完整版本>.jar`，没有 `-all` 仍是聚合包。

默认服务器为 `https://maven.kycraft.cn`。六个 channel 路由到四个仓库：

| channel | 仓库路径 | 基础版本 `1.0.0` 的示例 |
| --- | --- | --- |
| nightly | `/nightly/` | `1.0.0-nightly-abcdef123456` |
| alpha | `/snapshot/` | `1.0.0-alpha.3` |
| beta | `/snapshot/` | `1.0.0-beta.3` |
| rc | `/snapshot/` | `1.0.0-rc.3` |
| internal | `/internal/` | `1.0.0-internal-abcdef123456` |
| release | `/release/` | `1.0.0-release` |

这些是版本格式示例，接入时必须选择仓库中已经发布的完整版本；配置了服务器地址不代表示例版本已经上传。版本与发布入口见 [库打包参考](../reference/library-packaging.md#maven-发布入口与制品)。

## 模块结构与坐标映射

`settings.gradle` 包含以下子工程与构建插件工程：

### 1. 聚合模组与运行期内部模块

`:modules:library` 通过 `builder.kasuga.monorepo` 插件的 `useModProject(...)` 将以下模块汇总进 `kasuga_lib` 单一模组层（`kasuga-lib-<version>-all.jar`）：

| 子工程 | 职责概览 | 说明 |
| --- | --- | --- |
| `:modules:library` | 聚合与 Shadow 打包入口 | 产出完整 `kasuga-lib-*-all.jar` |
| `:modules:core` | 注册 DSL（`Reg` / `Registry`）、生命周期、资源平台、VFS、RPC、存档等 | 依赖 `Builder` 代码生成与 `kasuga_lib.mixins.json` |
| `:modules:data-driven` | JSON 数据驱动注册与 `/reload` 重载管线 | 见 [数据驱动注册专题](../reference/data-driven/README.md) |
| `:modules:modelling` | 客户端模型加载、动画 FSM、骨骼物理/IK、渲染调度、特效与多机位 | 含 Box3D JNI 桥接与 `KasugaLibMixinPlugin` |
| `:modules:iris-compat` | 可选 Iris/Sodium 兼容适配层 | 通过 ASM 字节码探测门控 `kasuga_lib_iris.mixins.json` |
| `:modules:create` | Create 铁路/动态结构/转向架与 Sable 适配 | 含 `kasuga_lib_create.mixins.json` |
| `:modules:scripting` | 脚本包发现、沙箱与生命周期宿主（`PackageSystem`） | 不直接绑定 JS 引擎，引擎由伴生模组提供 |
| `:modules:inject` | 基于 Micronaut `4.9.10` 的 DI、`@Configurable`、`@BeanOnlyIn` | 在 `-all.jar` 内重定位至 `lib.kasuga.vendors.inject` |
| `:modules:utils` | Gson 绑定、Glob/Path 匹配与注解基础工具 | Shadow 打入 `-all.jar` |
| `:modules:formula` | 纯 JVM 表达式与命名空间求值引擎 | 见 [Formula 模块](../reference/formula/README.md) |
| `:modules:shader` | 类型化 Shader DSL、IR 与 GLSL 生成器 | 见 [Java Shader DSL 参考](../reference/shader-dsl.md) |
| `:modules:geometry` | 平台无关几何、AABB 与碰撞基础类型 | 通过源集与 Shadow 合并进入主包 |
| `:modules:render-core` | 图形 API 无关的渲染核心、Caliko IK、glTF/PMX 模型定义 | `checkGraphicsApiIsolation` 强制零 MC/LWJGL 依赖 |
| `:modules:render-opengl` | 基于 LWJGL `3.3.3` 的共享 OpenGL 实现 | — |
| `:modules:annotations` | 运行期注解占位模块（`FMLModType=GAMELIBRARY`） | 当前无 Java 源码 |
| `:modules:multiversion` | 多版本/冒烟测试宿主壳模块 | 无 `main/java` 源码 |

> **Shadow 重定位注意**：`modules/library/build.gradle` 会将 `io.micronaut`、`jakarta.inject`、`jakarta.annotation` 与 `lib.kasuga.inject` 重定位至 `lib.kasuga.vendors.*`（并嵌入 `de.javagl:jgltf-model:2.0.4`、`de.javagl:jgltf-impl-v2:2.0.4`、`caliko-1.3.8.jar`、`com.google.zxing:core:3.5.3`）。因此下游模组如果自己也要在编译/开发期使用 `@Context` 与 `ModApplicationContext`，需额外声明 `:modules:inject` 与 Micronaut 依赖；若仅使用 `KasugaLibRegistry` 与 `Reg` API，则无需配置 Micronaut。

### 2. 独立工具链、Gradle 插件与可选扩展模块

| 工程路径 | 产物 / 插件 ID | 用途 |
| --- | --- | --- |
| `./modules/gradle-plugin` | `builder.kasuga.monorepo`<br>`builder.kasuga.generator`<br>`builder.kasuga.resource-compiler`<br>`builder.kasuga.shader` | `useModProject`、JSON 深合并、`@RegGenerator` 代码生成、`compileResources`、`generateKasugaShaders` |
| `:modules:generator` | 内部工程，不发布 Maven 制品 | JavaExec 注册/RPC 模板生成器（依赖 JavaParser `3.27.1`） |
| `:modules:resource-compiler` | `lib.kasuga:kasuga-lib-resource-compiler` | `ResourceCompilerMain` 资源编译与 `JsonMergeTransformer` |
| `:modules:shader-graal` | `lib.kasuga:shader-graal` | 可选 GraalVM Polyglot/JS `24.1.2` Shader DSL 前端（纯 JVM 可运行） |
| `:external:slp:javet` | `lib.kasuga.slp.javet`（`modId`: `kasuga_lib_javet`） | 可选 Javet `5.0.1` V8 JavaScript 脚本引擎支持模组 |
| `:external:uip:ldlib` | `lib.kasuga.uip.ldlib`（`modId`: `kasuga_lib_ldlib2`） | 可选 LDLib2 `2.2.44` 世界空间 UI 提供方 |
| `:external:uip:ldlib-compose` | `lib.kasuga.uip.compose`（`modId`: `kasuga_lib_ldlib_compose`） | 可选 LDLib2 Compose `21.0.0.1:all`（Kotlin `2.1.20`、NeoForge `21.1.268`） |
| `:external:uip:modernui` | `lib.kasuga.uip.modernui`（`modId`: `kasuga_lib_modernui`） | 可选 ModernUI `eMf1VSQd` 模型预览演示接入 |

> `:modules:old` 为旧版 UI 原型归档目录，未作为功能模块纳入当前开发。

## Gradle 下游接入配置

### Composite Build 接入（源码联调）

保留原有源码接入方式：下游工程与 `KasugaLibNext` 为同级目录。在下游 `settings.gradle` 中配置：

```groovy
pluginManagement {
    includeBuild('../KasugaLibNext/modules/gradle-plugin')
    repositories { gradlePluginPortal() }
}

includeBuild('../KasugaLibNext') {
    dependencySubstitution {
        substitute module('lib.kasuga:kasuga_lib') using project(':modules:library')
        substitute module('lib.kasuga:kasuga-lib') using project(':modules:library')
        substitute module('lib.kasuga:kasuga-lib-inject') using project(':modules:inject')
        substitute module('lib.kasuga:kasuga-lib-utils') using project(':modules:utils')
        substitute module('lib.kasuga:kasuga-lib-resource-compiler') using project(':modules:resource-compiler')
        substitute module('lib.kasuga:kasuga-lib-shader') using project(':modules:shader')
        substitute module('lib.kasuga:formula') using project(':modules:formula')
    }
}
```

在下游 `build.gradle` 中选择 Shadow 变体；旧 `kasuga_lib` 坐标作为显式替换别名继续可用：

```groovy
import org.gradle.api.attributes.Bundling

dependencies {
    implementation('lib.kasuga:kasuga_lib:1.0.0') {
        attributes {
            attribute(Bundling.BUNDLING_ATTRIBUTE, objects.named(Bundling, Bundling.SHADOWED))
        }
        transitive = false
    }
}
```

### Maven 制品接入（无需本地 Kasuga 源码）

以 release 仓库为例，在下游 `gradle.properties` 中指定同一套制品的完整版本：

```properties
# 示例格式；替换为服务器中已经发布的版本。
kasugaVersion=1.0.0-release
```

在下游 `build.gradle` 中增加仓库与主库依赖：

```groovy
repositories {
    maven {
        url = uri('https://maven.kycraft.cn/release/')
        content { includeGroup 'lib.kasuga' }
    }
    mavenCentral()
}

def kasugaVersion = providers.gradleProperty('kasugaVersion').get()
dependencies {
    implementation("lib.kasuga:kasuga-lib:${kasugaVersion}") {
        transitive = false
    }
}
```

Maven 主附件已经是聚合包，不需要在此请求 `Bundling.SHADOWED`，也不需要 `:all` classifier。alpha/beta/rc 对应 `/snapshot/`，其他 channel 按上表选择路径。下游自己的 `neoforge.mods.toml` 仍须声明运行时依赖 `modId="kasuga_lib"`；使用预发布版本时，最低范围可用 `[1.0.0-alpha.0,)`，不要用 `[1.0.0,)` 排除同基础版本的 alpha/beta。

若还要使用 Kasuga 构建插件，在下游 `settings.gradle` 的第一个块中配置插件仓库和实现坐标：

```groovy
pluginManagement {
    def kasugaVersion = providers.gradleProperty('kasugaVersion').get()
    repositories {
        maven { url = uri('https://maven.kycraft.cn/release/') }
        gradlePluginPortal()
    }
    resolutionStrategy {
        eachPlugin {
            if (requested.id.id.startsWith('builder.kasuga.')) {
                useModule("kasuga.build:gradle-plugin:${kasugaVersion}")
            }
        }
    }
}
```

随后在下游 `build.gradle` 的 `plugins` 块中按需应用 `builder.kasuga.resource-compiler` 或 `builder.kasuga.shader`。它们会自动解析同版本的工具制品；主库依赖不会自动应用构建插件。使用资源编译器时，源目录为 `resources/`，还需把 `src/compiled/resources` 加入 `sourceSets.main.resources`；shader 插件自动挂载生成资源。详情见 [Gradle 插件参考](../reference/gradle-and-codegen.md)。generator 是 Kasuga 内部工具，不需要下游 Maven 依赖。

### 下游自行使用 DI 时

源码模式与 Maven 模式都继续使用公开的 `lib.kasuga.inject` API，额外声明原包名 inject 与 Micronaut。不要直接改用 `lib.kasuga.vendors.*`；聚合包内部的 DI 类型已经重定位，与下游原版 Micronaut 类型不同。

```groovy
def kasugaVersion = providers.gradleProperty('kasugaVersion').getOrElse('1.0.0')
dependencies {
    implementation("lib.kasuga:kasuga-lib-inject:${kasugaVersion}") { transitive = false }
    implementation('io.micronaut:micronaut-inject:4.9.10') {
        exclude group: 'org.slf4j', module: 'slf4j-api'
    }
    additionalRuntimeClasspath('io.micronaut:micronaut-inject:4.9.10') {
        exclude group: 'org.slf4j', module: 'slf4j-api'
    }
    additionalRuntimeClasspath('io.micronaut:micronaut-aop:4.9.10') {
        exclude group: 'org.slf4j', module: 'slf4j-api'
    }
    annotationProcessor 'io.micronaut:micronaut-inject-java:4.9.10'
}
```

在同一脚本中复用前面已定义的 `kasugaVersion`，不要重复声明变量。`transitive=false` 可避免通过 inject 再把独立 utils 加入运行时；library 已包含 utils，同名包重复加载会造成 JPMS 冲突。

### KuaYue 的来源切换

KuaYue 用 `kasugaDependencyMode=on/off/auto` 切换这两种方式：on（local 为别名）强制同级源码，off 强制 Maven，auto 检测完整同级工程后选择。只有显式 `kasugaMavenLocal=true` 才使用本机 Maven Local；远程模式使用 `kasugaMavenUrl` 和已发布的 `kasugaVersion`，插件版本默认跟随主库。CI 显式选择 on 并关闭 Maven Local，不继承本地探针。该开关属于 KuaYue 的设置脚本，不是任意下游自动拥有的 Gradle 参数。

KuaYue 默认使用 `auto`，并关闭 Maven Local。验证本机发布产物时，显式传入 `-PkasugaDependencyMode=off -PkasugaMavenLocal=true -PkasugaVersion=<本机已发布版本>`；服务器消费关闭 Maven Local，并设置实际仓库与已发布的完整版本。

## 第三方 Maven 仓库与版本

构建与运行完整 `KasugaLibNext`（及其 `:modules:library` / `:modules:create` / `:external:*`）时用到的 Maven 仓库与版本如下：

| 仓库 URL | 用途与版本 | 声明位置 |
| --- | --- | --- |
| `mavenCentral()` / `gradlePluginPortal()` | Micronaut `4.9.10`、LWJGL `3.3.3`、JOML `1.10.5`、DataFixerUpper `8.0.16`、Gson `2.10.1`、Guava `32.1.2-jre`、jgltf `2.0.4`、ZXing `3.5.3`、Javet `5.0.1`、GraalVM `24.1.2` 等 | 各模块 `build.gradle` |
| `https://maven.neoforged.net/releases` | NeoForge `21.1.268`、`testframework`、`render-core` / `render-opengl` | `modules/render-core/build.gradle`、ModDevGradle |
| `https://libraries.minecraft.net` | Minecraft 共享库 | `modules/render-core/build.gradle` |
| `https://maven.createmod.net` | Create `6.0.10-280`、Ponder `1.0.82+mc1.21.1`、Flywheel `1.0.6` | `modules/library/build.gradle`、`modules/create/build.gradle` |
| `https://maven.ithundxr.dev/snapshots` | Registrate `MC1.21-1.3.0+67` | `modules/library/build.gradle`、`modules/create/build.gradle` |
| `https://maven.squiddev.cc`（限定组 `cc.tweaked`） | CC:Tweaked `cc-tweaked-1.21.1-forge:1.116.1` | `modules/library/build.gradle`、`modules/create/build.gradle` |
| `https://maven.ryanhcode.dev/releases`（限定组 `dev.ryanhcode.sable-companion`） | Sable Companion `sable-companion-common-1.21.1:1.6.0`（`compileOnly`） | `modules/create/build.gradle` |
| `https://maven.firstdark.dev/snapshots` | LDLib2 `2.2.44`、`ldlib2-compose-1.21.1:21.0.0.1:all` | `external/uip/ldlib*/build.gradle` |
| `https://api.modrinth.com/maven` | ModernUI `maven.modrinth:modern-ui:eMf1VSQd` | `external/uip/modernui/build.gradle` |
| 本地 `flatDir`（`modules/modelling/libs`、`modules/iris-compat/libs`） | 开发期可选编译/本地运行：Sodium `0.8.14-beta.2`、Iris `1.8.14-beta.1`（不打入发布 JAR） | `modules/modelling/build.gradle`、`modules/iris-compat/build.gradle` |

## 必需与可选运行时依赖对照

| 组件 / 模组 | 状态 | 机制与说明 |
| --- | --- | --- |
| Minecraft `1.21.1` + NeoForge `[21.1.268,)` | 必需 | 由 `neoforge.mods.toml` 强制声明 |
| Create `6.0.10-280` + Ponder + Flywheel + Registrate | 可选 Auto Compat | Create 配置用 `requiredMods=["create"]` 门控，插件在缺失时跳过所有 Create mixin；依赖 Create 类型的客户端事件类在 `@CreateModBeans` / 客户端条件成立后注册。macOS ARM64 已验证有/无 Create 且无 Iris 的启动；其他平台与世界内功能仍需验收 |
| `kasuga_lib_javet`（`external/slp/javet`） | 可选 | 提供 JavaScript（Javet `5.0.1`）脚本引擎；仅在加载声明 `javascript` 的脚本包时必需。首次运行会由 `JavetDownloader` 拉取平台 V8 原生库至 `<gameDir>/native-libraries/javet/` |
| Iris `1.8.14-beta.1` + Sodium `0.8.14-beta.2` | 可选（仅客户端） | `kasuga_lib_iris.mixins.json` 设为 `required: false`，`IrisCameraMixinPlugin` 与 `IrisCompat` 在启动时做 ASM ABI 探测，不兼容或缺失时自动回退 |
| Voxy / Sable | 可选 | `VoxyCompat` 与 `Create` Sable 适配器均按 `ModList` / 类存在性探测启用 |
| Box3D 原生库（`kasuga_box3d`） | 可选原生加速 | 随平台 `native/<os>-<arch>/` 打包进 JAR；构建机缺少 `cmake` 或目标平台缺失对应原生库时，`NativeBox3D.availableOrWarn()` 仅禁用布娃娃/刚体物理而不影响其余功能 |
| `org.jgrapht:jgrapht-core:1.5.2` | 若用到图模块需自备 | `:modules:core` 将其列入 `shadowLibrary`，但 `:modules:library` 的 `shadowLibrary` 未重新声明该库（当前 `kasuga-lib-*-all.jar` 不含 `org/jgrapht`）；若下游模组使用 `lib.kasuga.content.graph.*` 需显式引入（如 `KuaYue/modules/core/build.gradle` 的做法） |

## 下一步

- 搭建第一个可运行的模组：阅读 [最小示例工程](minimal-example.md)
- 构建产出 JAR 或部署到客户端 / 服务端 / 整合包：阅读 [安装与部署](installation.md)
- 查看各系统生命周期与侧别边界：阅读 [生命周期与初始化顺序](../reference/lifecycle.md) 与 [侧边模型](../reference/sidedness.md)
