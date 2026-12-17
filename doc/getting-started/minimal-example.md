# 最小示例工程

本页保留本地 composite 接入、依赖配置和注册入口的关键片段。环境版本见[依赖与运行环境](dependencies.md)；Java API 的完整签名见 [Javadoc](https://lib.kycraft.cn/docs/reference/README)。

## Maven 消费替换方式

下文保留原有 Composite Build 示例。若没有同级 Lattice 源码，按 [Maven 消费配置](dependencies.md#maven-制品接入无需本地源码) 添加仓库；将本示例的 `includeBuild` 移除，并将依赖块里的 `cn.kycraft.lattice:lattice`替换为：

```groovy
repositories { maven { url = uri('https://maven.kycraft.cn/maven/releases/') } }
dependencies {
    // 示例格式；必须选已经发布的版本。
    implementation('cn.kycraft.lattice:lattice:1.0.0-release') { transitive = false }
}
```

其余 Java 注册代码和运行时 `modId="lattice"` 依赖声明不变。若选择预发布版本，同步最低版本范围为 `[1.0.0-alpha.0,)`。

## 目录

```text
examplemod/
├── settings.gradle
├── build.gradle
└── src/main/
    ├── java/com/example/examplemod/ExampleMod.java
    ├── resources/assets/examplemod/lang/en_us.json
    └── templates/META-INF/neoforge.mods.toml
```

## Gradle 接入

开发时用 composite build 将依赖替换到本地仓库：

```groovy
rootProject.name = 'examplemod'
includeBuild('../KasugaLibNext') {
    dependencySubstitution {
        substitute module('cn.kycraft.lattice:lattice') using project(':modules:library')
        substitute module('cn.kycraft.lattice:inject') using project(':modules:inject')
    }
}
```

其余 NeoForge 插件和版本号按[依赖与运行环境](dependencies.md)配置。`build.gradle` 的关键项如下：

```groovy
plugins {
    id 'java-library'
    id 'net.neoforged.moddev' version '2.0.107'
}
java.toolchain.languageVersion = JavaLanguageVersion.of(21)
neoForge { version = project.neo_version }

dependencies {
    implementation('cn.kycraft.lattice:lattice:1.0.0') {
        transitive = false
    }
}
```

仅在启用可选的 Create 适配时加入 Create、Ponder、Flywheel 和 Registrate。匹配版本见[依赖与运行环境](dependencies.md)。

`neoforge.mods.toml` 至少声明 NeoForge、Minecraft 和 Lattice 依赖：

```toml
modLoader="javafml"
loaderVersion="${loader_version_range}"
license="${mod_license}"

[[mods]]
modId="${mod_id}"
version="${mod_version}"
displayName="${mod_name}"

[[dependencies.${mod_id}]]
modId="neoforge"
type="required"
versionRange="[${neo_version},)"
side="BOTH"

[[dependencies.${mod_id}]]
modId="minecraft"
type="required"
versionRange="${minecraft_version_range}"
side="BOTH"

[[dependencies.${mod_id}]]
modId="lattice"
type="required"
versionRange="${lattice_version_range}"
side="BOTH"
```

## 注册内容

在 `@Mod` 类中声明注册项，并在构造器注册根节点。省略的 imports 和成员配置见对应 API 的 Javadoc：

```java
private static final Registry REGISTRY = LatticeRegistry.getRegistryOf("examplemod");
private static final CreativeTabReg TAB = new CreativeTabReg("example_tab")
        .title(Component.translatable("itemGroup.examplemod.example_tab"))
        .icon(() -> new ItemStack(ITEM.getEntry()))
        .setParent(REGISTRY);
private static final ItemReg<Item> ITEM = ItemReg.of("example_item", Item::new)
        .tabTo(TAB).setParent(REGISTRY);
private static final BlockReg<Block> BLOCK = BlockReg.of("example_block", Block::new)
        .withDefaultBlockItem("example_block").setParent(REGISTRY);

public ExampleMod(IEventBus modEventBus, ModContainer modContainer) {
    REGISTRY.register(modEventBus);
    if (FMLEnvironment.dist == Dist.CLIENT) REGISTRY.registerClient(modEventBus);
}
```

`getEntry()` 应在注册事件完成后调用；不要在静态初始化阶段解引用注册对象。客户端注册只在客户端物理侧执行。

本地化文件 `assets/examplemod/lang/en_us.json`：

```json
{
  "itemGroup.examplemod.example_tab": "Example Mod",
  "item.examplemod.example_item": "Example Item",
  "block.examplemod.example_block": "Example Block"
}
```

## 构建和运行

```bash
./gradlew build
./gradlew runClient
```

进入创造模式后，示例标签页应显示示例物品和方块。服务端运行可用 `./gradlew runServer`。

## 可选：Micronaut DI

小型模组只用 `Registry` API 时不需要自行创建 Micronaut 上下文。需要配置绑定或模块化注入时，再按[依赖说明](dependencies.md)加入 `inject` 和注解处理器，并在 `@Mod` 构造器初始化上下文：

```java
private static final ApplicationContext CONTEXT = ModApplicationContext.create(ExampleMod.class);
ModApplicationContext.init(CONTEXT, modEventBus, modContainer);
```

更多接入流程见[数据驱动上手](../guides/data-driven/intro.md)、[Proxy Kernel 接入](../guides/proxy-integration.md)和[模型指南](../guides/modelling.md)。
