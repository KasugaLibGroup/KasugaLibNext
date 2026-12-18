# Minimal Example Project

This page keeps the key snippets for local composite builds, dependencies, and registration. See [Dependencies and Runtime Environment](dependencies.md) for version setup and the [Javadoc browser](https://lib.kycraft.cn/docs/reference/README) for complete Java API signatures.

## Maven Consumption Alternative

The source composite example remains below. Without sibling Lattice sources, configure the [Maven repository](dependencies.en.md#maven-artifact-integration-no-local-sources), remove `includeBuild`, and replace the `cn.kycraft.lattice:lattice` dependency with:

```groovy
repositories { maven { url = uri('https://maven.kycraft.cn/maven/releases/') } }
dependencies {
    // Example format; choose an already published version.
    implementation('cn.kycraft.lattice:lattice:1.0.0-release') { transitive = false }
}
```

Keep the Java registration code and runtime `modId="lattice"` dependency. For prereleases, use a matching minimum such as `[1.0.0-alpha.0,)`.

## Layout

```text
examplemod/
├── settings.gradle
├── build.gradle
└── src/main/
    ├── java/com/example/examplemod/ExampleMod.java
    ├── resources/assets/examplemod/lang/en_us.json
    └── templates/META-INF/neoforge.mods.toml
```

## Gradle setup

For local development, substitute the library artifacts with the composite build:

```groovy
rootProject.name = 'examplemod'
includeBuild('../KasugaLibNext') {
    dependencySubstitution {
        substitute module('cn.kycraft.lattice:lattice') using project(':modules:library')
        substitute module('cn.kycraft.lattice:inject') using project(':modules:inject')
    }
}
```

Configure the NeoForge plugin and versions as described in [Dependencies and Runtime Environment](dependencies.md). The essential `build.gradle` entries are:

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

Only the optional Create adapter needs Create, Ponder, Flywheel, and Registrate. See [dependencies](dependencies.en.md) for matching versions.

At minimum, `neoforge.mods.toml` declares NeoForge, Minecraft, and Lattice:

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

## Register content

Declare registrations in your `@Mod` class and register the root in its constructor. Imports and member options are omitted; see the API Javadoc for their full signatures:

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

Call `getEntry()` after the registration event; do not dereference entries during static initialization. Run client registration only on the client physical side.

A minimal `assets/examplemod/lang/en_us.json`:

```json
{
  "itemGroup.examplemod.example_tab": "Example Mod",
  "item.examplemod.example_item": "Example Item",
  "block.examplemod.example_block": "Example Block"
}
```

## Build and run

```bash
./gradlew build
./gradlew runClient
```

In Creative mode, the example tab should contain the item and block. Use `./gradlew runServer` to launch a server.

## Optional: Micronaut DI

A small mod using only the `Registry` API does not need its own Micronaut context. For configuration binding or modular injection, add `inject` and its annotation processor as described in [Dependencies and Runtime Environment](dependencies.md), then initialize the context in the `@Mod` constructor:

```java
private static final ApplicationContext CONTEXT = ModApplicationContext.create(ExampleMod.class);
ModApplicationContext.init(CONTEXT, modEventBus, modContainer);
```

Continue with [Data-Driven Getting Started](../guides/data-driven/intro.md), [Proxy Kernel integration](../guides/proxy-integration.md), or the [Modelling guide](../guides/modelling.md).
