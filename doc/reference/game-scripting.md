# 游戏脚本 API

游戏包的入口可以直接使用全局对象 `Game`。方块、实体和物品 API 接受已经注册的类型 ID。脚本包可以在进程启动时用 `GameRegistry` 声明新类型，并在进入世界后为这些类型绑定行为。原版和其他模组的内容也可以通过 `Game` 查询、修改和订阅事件。

## 安装与生命周期

在已安装的资源包、数据包或模组资源下使用 `scripts/package.toml`，并设置包名 `name`。客户端和服务端通过网络消息协作时，两端的脚本包使用相同的 `name`。只用服务端表单时，客户端安装 KasugaLib 即可显示表单。客户端的 `Game` 由本地安装的包获得。

```toml
name = "@example/workshop"
engine = "kasuga_lib_javet:javet"

[entry]
server = ["server"]
client = ["client"]
```

两个入口文件分别是 scripts/server.js 和 scripts/client.js。[entry] 的 common 也会在各自的端执行。单人集成服务器运行 server 入口。Game.side() 返回 "client" 或 "server"。

在入口里取得 `Game.blocks()`、`Game.worlds()`、`Game.entities()`、`Game.items()`、`Game.effects()`、`Game.events()`、`Game.network()`、`Game.forms()`、`Game.data()` 和 `Game.commands()`，可以在后续回调复用。每个脚本会话持有一套 API 对象。按相同地址反复查找维度、方块、实体、库存、槽位和效果类型时会复用近期的句柄，Javet 也会复用对应的 JS 对象。句柄随包重载或宿主退出失效。

`Game` 在包的入口文件全部执行成功后启用。入口内注册的事件、命令和提交的游戏操作都会等到这一刻，入口执行失败会释放该会话的注册和回调。客户端的 Javet 游戏脚本使用本地安装的包解析模块依赖。

读写游戏状态的方法通过回调 `done(value, error)` 返回。成功时 `error` 为 `null`，失败时 `value` 为 `null`，`error` 为错误文本。参数格式错误也可能在调用点抛出。游戏操作在对应的游戏线程执行，结果和事件回调在脚本线程执行。跨线程传递的参数和结果是普通 JS 数据。服务端 API 由世界部署者安装的脚本调用。远端收到的消息和表单值由玩法脚本按业务规则解释。

## JSDoc 与编辑器补全

把类型文件放在脚本包的 `types/game.d.ts`。聚合 JAR 也在 `assets/kasuga_lib/scripting/game.d.ts` 提供同一份类型。JavaScript 编辑器可以通过下面的引用识别全局 `Game` 和 `GameRegistry`，并补全注册选项、行为快照、操作结果和表单答案。[game.d.ts](../../modules/scripting/src/main/resources/assets/kasuga_lib/scripting/game.d.ts)

```js
// @ts-check
/// <reference path="../types/game.d.ts" />

/** @typedef {{ preferred: boolean }} Preferences */

Game.events().on("player.join", event => {
  Game.forms().open(event.player, {
    title: "偏好",
    fields: [{ id: "preferred", type: "toggle" }]
  }, (answer, error) => {
    if (error !== null || answer.status !== "submitted") return
    /** @type {Preferences} */
    const preferences = { preferred: answer.values.preferred }
    Game.data().set("prefs/" + event.player, preferences, () => {})
  })
})
```

同样可以通过 `import("../types/game").EntitySnapshot` 等 JSDoc 类型引用给自己的辅助函数标注参数。TypeScript 的 `--checkJs` 会检查事件名称、可拦截范围、数据类型和表单字段。

## 注册自定义内容

把内容包解压到实例的 `config/kasuga_lib/script-content/<包目录>/`。包根目录包含 `scripts/package.toml` 和入口文件。安装同一份内容包到专用服务器和每个客户端，单人模式在本地安装一次。包的 `name` 也是它的注册命名空间，例如 `workshop`。

```toml
name = "workshop"
engine = "kasuga_lib_javet:javet"

[entry]
register = ["register"]
server = ["server"]
```

`scripts/register.js` 在进程启动时执行。每个方法接受包内路径或同命名空间的完整 ID，并返回完整 ID。定义选项是普通数据，可以传 `{}` 使用默认值。方块、实体、物品和状态效果各有自己的注册表。默认生成的方块物品会占用相同 ID 的物品条目。注册入口执行失败会中止进程启动，避免用缺失的类型打开存档。

```js
// @ts-check
/// <reference path="../types/game.d.ts" />

/** @type {import("../types/game").BlockDefinition} */
const beacon = { hardness: 3, light: 10, tickInterval: 20 }

GameRegistry.block("beacon", beacon)
GameRegistry.item("battery", { maxStackSize: 16 })
GameRegistry.entity("courier", { health: 30, speed: 0.3, displayItem: "workshop:battery" })
```

| 注册方法 | 选项 |
| --- | --- |
| `GameRegistry.block(id, options)` | `hardness` 默认 1.5，传 -1 表示不可挖掘。`resistance` 默认 6。`light` 默认 0，可绑定状态属性。`noCollision`、`noOcclusion`、`requiresCorrectTool`、`randomTicks` 默认 false。`tickInterval` 默认为 0，正整数启用周期 tick。`item` 默认为 true，生成同 ID 的方块物品。每种方块都带可存档的方块实体。还可声明下文的 `stateProperties`、`placement` 和 `redstone`。 |
| `GameRegistry.entity(id, options)` | `width`、`height` 是碰撞箱尺寸，默认 0.6 和 1 格。`health` 和 `speed` 是最大生命和移动速度属性，默认 20 和 0.25。`trackingRange` 是追踪区块数，默认 8。`fireImmune` 默认 false。`displayItem` 指定显示用的物品模型，默认 `minecraft:armor_stand`。`displayScale` 默认 1。实体有原版活体属性、运动、伤害和寻路，玩法通过脚本绑定。 |
| `GameRegistry.item(id, options)` | `maxStackSize` 范围 1–99，默认 64。`durability` 默认 0，正数启用耐久并要求堆叠上限为 1。`fireResistant` 默认 false。`food` 启用原版食用行为，可设置 `nutrition`（0–20）、`saturationModifier`（0–1）、`alwaysEdible` 和 `fast`。 |
| `GameRegistry.effect(id, options)` | 声明原版状态效果。支持分类、颜色、属性修饰和可选的周期回调。 |

包根目录可放置 `pack.mcmeta`，同包的 `assets/<命名空间>/` 和 `data/<命名空间>/` 就会作为 Minecraft 资源加载。方块状态、模型、贴图、翻译、合成配方和掉落表沿用原版目录与格式。静态定义、ID 和新包的安装在重启实例后生效。`/reload` 会重新执行服务端行为入口。

### 原生方块状态、放置与红石

`stateProperties` 使用库已有的状态属性定义，支持布尔值、整数、字符串枚举和原版属性常量。快照的 `properties` 使用原版字符串表示。状态值随区块保存和同步，方块模型可以按这些属性选择变体。[数据驱动方块状态属性](data-driven/block-state-properties.md)

| 选项 | 原生行为 |
| --- | --- |
| `placement: "horizontal_facing"` | 需要 `facing` 引用 `HORIZONTAL_FACING`，放置时朝向玩家，支持旋转和镜像。 |
| `placement: "clicked_face"` / `"clicked_axis"` | 分别需要 `facing` 引用 `FACING` 或 `axis` 引用 `AXIS`，放置时取点击面的朝向或轴。 |
| `light` / `redstone.signal` / `redstone.directSignal` / `redstone.comparator` | 分别控制发光、弱输出、强输出和比较器读数。每项可填 0–15 的整数，或填已声明的属性名。布尔属性按 false 为 0、true 为 15 输出，整数属性的全部取值须在 0–15 内。只配置强输出时，弱输出默认取相同强度。 |
| `redstone.faces` | 限制弱输出和强输出的世界方向，省略时使用六个面。 |

```js
// @ts-check
/// <reference path="../types/game.d.ts" />

GameRegistry.block("relay", {
  stateProperties: {
    powered: { type: "boolean", default: false },
    facing: { type: "vanilla", property: "HORIZONTAL_FACING", default: "north" }
  },
  placement: "horizontal_facing",
  light: "powered",
  redstone: { signal: "powered", faces: ["east", "west"] }
})
```

在服务端入口可以按状态接管点击，并把当前状态写回原生方块。一次 `setProperties()` 写入会保留未指定的属性，通过 `state_change` 可观察到本次变化。

```js
// @ts-check
/// <reference path="../types/game.d.ts" />

const blocks = Game.blocks()
blocks.intercept("workshop:relay", "use", event => {
  const relay = blocks.at(event.dimension, event.x, event.y, event.z)
  relay.setProperties({ powered: event.properties.powered !== "true" }, (_, error) => {
    if (error) console.error(error)
  })
})
blocks.behavior("relay", "state_change", ({ snapshot }) => {
  console.log("Changed block properties " + snapshot.changed.join(", "))
})
```

### 形状与含水

`shapes` 可以分别指定轮廓、碰撞、视觉、交互、支撑和遮挡。每个槽接受 `"native"`、`"empty"` 或由六坐标盒子组成的数组。坐标以方块自身为原点，16 像素对应一格。`shapeOverrides` 按声明顺序匹配状态，后匹配的项覆盖同一个槽。方块状态变化时，原版形状查询使用相应的已编译几何。

`waterloggable` 需要声明原版 `WATERLOGGED` 属性。玩家在水源处放置时会保留水，水桶和脚本均可按原版规则填入或取出水。

```js
GameRegistry.block("grate", {
  waterloggable: true,
  stateProperties: { waterlogged: { type: "vanilla", property: "WATERLOGGED", default: false } },
  shapes: {
    outline: [[0, 0, 0, 16, 8, 16]],
    collision: [[0, 0, 0, 16, 4, 16]]
  },
  shapeOverrides: [{ when: { waterlogged: true }, shapes: { collision: "empty" } }]
})
```

### 流体与创造栏

`GameRegistry.fluid("mist", options)` 注册同名源流体和液体方块，以及 `mist_flowing` 流动流体。默认会生成 `mist_bucket`；可用 `bucket: false` 关闭。流速和距离、密度、黏度、温度、发光及水源再生由 `FluidDefinition` 配置。纹理使用资源 ID，未指定命名空间的纹理从当前包加载。省略纹理时复用原版水的两张纹理。

液体方块和桶提供可由包覆盖的默认模型。桶使用流体的纹理和颜色，也接受 `Game.items().behavior()` 绑定的物品回调。

`Game.fluids().type(id)` 返回可复用的流体类型句柄。可以读物理属性和对应的桶，也可以通过 `fluid.place(dimension, x, y, z, done)` 放置液体方块或填入接受该液体的方块。读出当前位置的流体及取桶使用方块句柄。

```js
GameRegistry.fluid("mist", { density: 1300, viscosity: 2200, tint: 0xff6699cc })
GameRegistry.creativeTab("workshop", {
  title: "Workshop",
  icon: "workshop:mist_bucket",
  items: ["workshop:mist_bucket", "minecraft:bucket"],
  search: true
})
```

`GameRegistry.creativeTab` 接受标题或本地化键、物品图标、按顺序展示的物品 ID 和可选搜索框。物品可以来自原版、脚本包或已安装模组。

### 方块、实体与物品模型

在注册声明中传入 `model.id`，客户端会从已启用的资源包加载 KasugaLib 模型。`member` 可选，用于选择多模型资源中的成员。`model.scale` 设置方块和实体的世界缩放，范围为 0.01–32，默认 1。模型实例随方块所在区块和实体的追踪范围挂载或释放。实体模型解析或挂载失败时显示 `displayItem`。物品共用 KasugaLib 的物品模型渲染器，支持背包、手持和掉落显示，`model.guiScale` 只影响 GUI。

```js
GameRegistry.entity("helper", {
  displayItem: "minecraft:armor_stand",
  model: { id: "workshop:models/gltf/helper.glb", stateMachine: "workshop:helper", scale: 0.8 }
})
GameRegistry.item("compass_tool", {
  model: { id: "workshop:models/gltf/compass.glb", guiScale: 1.25 }
})
```

物品声明会提供可覆盖的低优先级物品模型 JSON。覆盖此 JSON 时使用 `minecraft:builtin/entity` 父模型以进入共享渲染器。

方块和实体都可用 `model.stateMachine` 绑定资源包中的 FSM。服务端通过 `block.animation(done)` 或 `entity.animation(done)` 读取当前机器 ID、版本和各层的活动状态。`setAnimationParameter(id, value, done)` 通过声明的参数 codec 解码 JSON，并交给原生 FSM 处理。参数 ID 使用定义展开后的完整地址，例如 `workshop:helper/start`。FSM 在服务端推进，通过 KasugaLib 的原生同步驱动客户端姿态。[状态机资源与脚本](scripting.md)

### 原版实体 AI

在 `GameRegistry.entity()` 的声明中用 `goals` 组合行动，用 `targetGoals` 组合攻击目标选择。两个数组都使用原版 GoalSelector，较小的 `priority` 优先。省略时该选择器没有已注册目标。实体仍可通过 `entity.navigate()` 和 `entity.setTarget()` 由脚本直接控制。

| 目标 | 配置 |
| --- | --- |
| `float` / `random_look_around` | 在液体中浮起，或随机转头。 |
| `random_stroll` | 随机巡游。可选速度倍率 `speed`，默认 1。可选尝试间隔 `interval`，默认 120。 |
| `panic` | 受伤等原版条件下逃跑。可选速度倍率 `speed`，默认 1。 |
| `look_at_player` | 观察附近玩家。可选距离 `distance` 和概率 `probability`，分别默认 8 格和 0.02。 |
| `melee_attack` | 靠近当前攻击目标并使用原版近战。可选速度倍率 `speed` 和 `followUnseen`，分别默认 1 和 `false`。 |
| `hurt_by_target` | 在攻击目标选择器中选取最近伤害该实体的攻击者。 |
| `nearest_attackable_target` | 选择最近的可攻击活体。可选 `entityType`、`interval`、`mustSee` 和 `mustReach`，分别默认玩家、10、`true` 和 `false`。 |
| `script` | 用 `id` 命名目标，可配置 `flags` 占用移动、观察、跳跃或目标选择，`enabledByDefault` 默认关闭，`tickInterval` 默认每 tick。可用于行动和目标选择器。 |

`followRange` 决定攻击目标的搜索范围，默认 16 格。近战使用实体的 `attackDamage` 属性，默认 2。

```js
// @ts-check
/// <reference path="../types/game.d.ts" />

GameRegistry.entity("guard", {
  followRange: 12,
  attackDamage: 4,
  goals: [
    { type: "float", priority: 0 },
    { type: "melee_attack", priority: 1 },
    { type: "random_stroll", priority: 4, speed: 0.8 }
  ],
  targetGoals: [
    { type: "hurt_by_target", priority: 0 },
    { type: "nearest_attackable_target", entityType: "minecraft:zombie", priority: 1 }
  ]
})
```

脚本可用 `entity.setGoalEnabled(id, enabled, done)` 更新自定义目标的条件。原版 GoalSelector 按优先级和控制标记决定何时开始、继续或停止，脚本通过 `goal_start`、`goal_tick`、`goal_stop` 执行动作。回调使用该实体的复用句柄，附带目标 ID 和已运行的 tick 数。脚本包重载后，目标恢复声明的默认条件。

### 自定义状态效果

`GameRegistry.effect()` 注册一个可被原版 `/effect` 命令、脚本 `entity.addEffect()`、原版资源和数据引用的状态类型。可选 `category` 为 `beneficial`、`harmful` 或 `neutral`，默认中性。可选 `color` 为 RGB 整数，默认白色。建议在内容包里用 `assets/<命名空间>/textures/mob_effect/<路径>.png` 提供图标，并用 `effect.<命名空间>.<路径>` 提供翻译键。

属性修饰按属性注册 ID 配置。每项包含 `amount` 和可选的 `operation`，默认为直接相加的 `add_value`，也支持乘以基础值的 `add_multiplied_base` 和乘以总值的 `add_multiplied_total`。修饰量随效果等级按 `amplifier + 1` 缩放，由 Minecraft 应用、同步并在效果结束时移除。

在 `scripts/register.js` 中声明类型。

```js
// @ts-check
/// <reference path="../types/game.d.ts" />

GameRegistry.effect("focus", {
  category: "beneficial",
  color: 0xa1b2c3,
  tickInterval: 20,
  attributeModifiers: {
    "minecraft:generic.movement_speed": { amount: 0.05 }
  }
})
```

`Game.effects().list(done)` 枚举当前逻辑端的已注册类型。`Game.effects().type(id).get(done)` 读取指定类型的 ID、分类、颜色和是否瞬时生效。`type(id)` 按 ID 复用句柄，行为事件中的 `effect` 使用同一个句柄。

在 `scripts/server.js` 中绑定行为。设置正整数 `tickInterval` 启用 `tick` 钩子，有限时长的效果按剩余游戏 tick 计算间隔，无限时长的效果按实体 tick 计算间隔。

```js
// @ts-check
/// <reference path="../types/game.d.ts" />

Game.effects().behavior("focus", "tick", ({ entity, effect, snapshot }) => {
  console.log(entity.uuid() + " " + effect.id() + " level " + (snapshot.effect.amplifier + 1))
})
```

### 生命周期与行为回调

在 `scripts/server.js` 中调用 `Game.blocks().behavior(id, hook, listener)`、`Game.entities().behavior(id, hook, listener)`、`Game.items().behavior(id, hook, listener)` 或 `Game.effects().behavior(id, hook, listener)`。只有声明这个 ID 的安装包可以绑定它的行为。每次调用返回订阅编号，可以用 `Game.events().off(id)` 撤销。

回调收到 `hook`、事件发生时的 `snapshot`，以及对应的 `block`、`entity` 或 `item` 句柄。物品回调还包含 `slot`，有可定位的玩家库存地址时返回槽位句柄，否则为 `null`。这些句柄通过现有的 `blocks.at()`、`entities.get()`、`items.type()`、`items.slot()` 缓存取得。后续读写针对当时的世界状态，卸载和移除回调通常用快照记录数据。

| 类型 | 钩子 | 触发条件与快照 |
| --- | --- | --- |
| 方块 | `place` / `remove` | 方块类型正式写入世界或被其他类型替换。分别附带 `previous`、`replacement` 方块快照，以及 `moving` 活塞标记。被取消的放置和回滚期间的替换跳过这两个钩子。 |
| 方块 | `load` / `unload` | 方块实体可以访问，或随区块卸载。挖掉方块触发 `remove`。 |
| 方块 | `state_change` | 同一方块类型的原生状态正式变更，快照含 `previous` 和变化的属性名列表 `changed`。 |
| 方块 | `tick` / `scheduled_tick` / `random_tick` | `tickInterval` 启用周期 tick，快照含 `gameTime`。`block.scheduleTick()` 提交一次原版计划 tick。`randomTicks` 开启原版随机 tick。 |
| 方块 | `neighbor` | 收到相邻方块更新，快照含 `sourceId`、`sourceX`、`sourceY`、`sourceZ` 和 `moving`。 |
| 方块 | `use` / `attack` / `break` | 玩家尝试使用、攻击或挖掘，字段与对应的 `block.*` 事件一致。 |
| 方块 | `drops` | 掉落生成时报告掉落物列表和经验值，字段与 `block.drops` 一致。 |
| 方块 | `inventory_change` | 储物方块的槽位发生变化。`changedSlots` 包含本次实际变化的槽位和最终快照，清空的槽位 `count` 为零。 |
| 方块 | `inventory_open` / `inventory_close` | 原版容器菜单打开或关闭，快照附带 `player`、`menuId`、`slots` 和可用的 `type`。 |
| 方块 | `inventory_click` / `inventory_clicked` | 储物方块的原版菜单处理一次点击前后，附带槽位、按钮、点击类型、槽内与光标堆叠。 |
| 实体 | `load` / `spawn` | 实体被世界接收时触发 `load`，快照含 `loadedFromData`。全新实例首次进入世界时接着触发 `spawn`。 |
| 实体 | `unload` / `remove` | 实体离开世界或被销毁，快照含 `reason`，例如 `unloaded_to_chunk`、`changed_dimension`、`discarded` 或 `killed`。 |
| 实体 | `tick` / `interact` / `attack` / `damage` / `death` | 实体完成 tick、受到玩家交互或攻击、实际扣血或触发死亡事件。交互、伤害等字段与对应的 `entity.*` 事件一致。 |
| 实体 | `goal_start` / `goal_tick` / `goal_stop` | 自定义目标进入、执行或离开原版 GoalSelector 时通知，快照含 `goal` 和 `elapsed`。 |
| 实体 | `equipment_change` | 原版装备同步检测到变化，快照含槽位 `slot`、之前的物品 `previous` 和当前物品 `item`。 |
| 实体 | `mount_attempt` / `dismount_attempt` | 原版进入上坐骑或离开坐骑的校验流程，快照含坐骑 `vehicle`。 |
| 实体 | `effect_apply` / `effect_remove` / `effect_expire` | 观察状态效果处理流程，快照附带 `effect`。应用流程中还可带已有的 `previous` 和施加者 UUID `source`。 |
| 实体 | `spawn_attempt` / `travel` / `drops` | 进入原版生成、跨维度或死亡掉落流程，字段与对应的 `entity.*` 事件一致。 |
| 物品 | `inventory_tick` / `craft` | 玩家库存中的堆叠被 tick，快照含全局槽位号 `slotIndex` 和选中状态 `selected`。玩家取出合成结果时触发 `craft`。 |
| 物品 | `use` / `use_on` / `interact_entity` / `attack_entity` / `finish` / `pickup` / `toss` | 尝试使用、对方块或实体操作、完成使用、拾取或丢弃。物品自身字段与对应的 `item.*` 事件一致。 |
| 物品 | `use_start` / `use_tick` / `use_stop` | 开始持续使用、每个使用 tick 和主动松开。快照含使用手和 `remainingTicks`。 |
| 状态效果 | `apply` / `tick` / `remove` / `expire` | 效果进入原版应用、周期处理、主动移除或自然到期流程时通知，附带 `effect` 类型句柄、受影响的 `entity` 句柄和效果快照 `snapshot.effect`。 |

行为回调在脚本线程异步运行。需要接管一次原版玩家操作时，用对应的 `intercept()` 订阅。世界启动和行为重载期间的生命周期快照会进入有界队列，随后交给就绪的会话。区块中已有的对象在脚本重载后继续使用新回调，重载脚本本身不会触发重新生成。高频通知可能因队列满而跳过。

```js
// @ts-check
/// <reference path="../types/game.d.ts" />

Game.blocks().behavior("beacon", "place", ({ block }) => {
  block.setData({ charge: 0 }, () => {})
})

Game.entities().behavior("courier", "interact", ({ entity, snapshot }) => {
  entity.setName("Courier for " + snapshot.player, () => {})
})

Game.items().behavior("battery", "inventory_tick", ({ item, slot, snapshot }) => {
  if (snapshot.selected && snapshot.count === 16) {
    console.log(item.id() + " at slot " + slot.index())
  }
})
```

## 方块

| API | 行为 |
| --- | --- |
| `blocks.at(dimension, x, y, z)` | 返回已定位的方块句柄，坐标是世界整数坐标。 |
| `block.dimension()` / `x()` / `y()` / `z()` | 读取句柄的地址。 |
| `block.get(done)` | 返回 id、dimension、坐标和 properties。属性值使用原版的字符串表示。 |
| `block.getRedstone(done)` | 返回该位置收到的最强邻接红石信号，范围 0 到 15。 |
| `block.shape(slot, done)` | 查询当前原版形状。返回以格为单位的局部盒子坐标，整格每轴覆盖 0 到 1。 |
| `block.fluid(done)` | 查询当前位置的流体 ID、流体量和水源状态，空流体返回 null。 |
| `block.placeFluid(id, done)` / `block.pickUpFluid(done)` | 使用方块的原版流体容器或取水接口。取出时返回装有流体的桶的物品快照，调用方可以自行发放。 |
| `block.set(id, done)` / `block.set(id, properties, done)` | 使用默认方块状态或传入的属性放置方块，并通知客户端和相邻方块。返回方块状态是否改变。 |
| `block.setProperty(name, value, done)` | 修改当前方块的一个属性。value 是属性的字符串表示。 |
| `block.setProperties(properties, done)` | 校验并一次写入多个属性，保留未指定的现有属性。接受字符串、数字和布尔值。任何属性非法时整次调用失败。 |
| `block.destroy(drop, done)` | 移除方块。drop 控制掉落。 |
| `block.scheduleTick(delay, done)` | 为位置当前的方块类型提交一次原版计划 tick，delay 是正整数游戏 tick。自定义方块通过 `scheduled_tick` 收到通知。 |
| `block.getData(done)` / `block.setData(value, done)` | 读取或写入当前包附在方块实体上的数据。 |
| `blocks.on(id, event, listener)` / `blocks.intercept(id, event, listener)` | 订阅这个方块类型的事件或接管支持拦截的原版行为。event 使用 use、break 等短名。 |

访问区块数据要求区块已加载。方块数据跟着方块实体保存，世界级持久数据使用 Game.data()。

```js
const blocks = Game.blocks()
const events = Game.events()

blocks.intercept("minecraft:lever", "use", event => {
  const lever = blocks.at(event.dimension, event.x, event.y, event.z)
  const next = event.properties.powered === "true" ? "false" : "true"
  lever.setProperty("powered", next, (_, error) => {
    if (error) console.error(error)
  })
})

events.on("block.break", "minecraft:lever", event => {
  console.log("Lever broken by " + event.player)
})
```

## 实体与玩家

| API | 行为 |
| --- | --- |
| `entities.get(dimension, uuid)` | 按维度和 UUID 获取实体句柄。 |
| `entities.spawn(dimension, type, x, y, z, done)` | 在已加载位置生成实体，返回实体快照。Mob 使用原版生成初始化。 |
| `entities.players(done)` | 返回当前在线玩家的实体快照列表。 |
| `entities.near(dimension, x, y, z, radius, limit, done)` / `entities.near(dimension, typeId, x, y, z, radius, limit, done)` | 查找球形范围内已加载的实体。第二种调用可指定实体类型。半径最大 128 格，最多返回 512 个，结果顺序由世界查询决定。 |
| `entity.uuid()` / `dimension()` | 读取句柄的地址。 |
| `entity.get(done)` | 返回当前实体快照，实体已离开此维度或已卸载时返回 null。 |
| `entity.teleport(x, y, z, done)` | 在同一维度传送到已加载位置。 |
| `entity.teleportTo(dimension, x, y, z, done)` | 走原版传送流程，把实体移往已加载的目标。成功返回目标维度的复用句柄，原版或模组拒绝时返回 null。 |
| `entity.setVelocity(x, y, z, done)` | 修改速度并标记实体运动需要同步。 |
| `entity.setName(name, done)` | 修改自定义名称，空字符串清除名称。 |
| `entity.setHealth(health, done)` | 修改活体实体的正数生命值，返回实际值。 |
| `entity.hurt(amount, done)` / `entity.hurt(amount, attackerUuid, done)` | 提交原版伤害，返回实体是否接受。可指定同维度内的活体攻击者，原版伤害事件和伤害规则照常执行。 |
| `entity.navigate(x, y, z, speed, done)` | 让 Mob 的原版寻路尝试前往目标，返回是否接受路径。 |
| `entity.navigateTo(x, y, z, speed, timeout, done)` | 等到寻路结束后返回状态。包括到达、受阻、取消、被替换、超时和实体卸载。timeout 为 1–1200 服务端 tick。 |
| `entity.navigation(done)` / `entity.stopNavigation(done)` | 查询寻路的 `active`、`stuck`，以及现有路径的 `target` 和 `canReach`。停止时返回是否有正在行进的路径。 |
| `entity.isAiEnabled(done)` / `entity.setAiEnabled(enabled, done)` | 查询或切换 Mob 的原版 AI 开关。设置时返回开关是否变化。 |
| `entity.goal(name, done)` / `entity.setGoalEnabled(name, enabled, done)` | 查询脚本目标是否启用和正在运行，或设置选择器下一次检查使用的条件。 |
| `entity.target(done)` / `entity.setTarget(uuid, done)` / `entity.clearTarget(done)` | 查询、设置或清除 Mob 的 Goal 目标。目标须是同维度内另一存活实体。设置和清除受原版及模组目标修改事件影响。 |
| `entity.equipment(slot, done)` / `entity.setEquipment(slot, id, count, done)` / `entity.clearEquipment(slot, done)` | 读取、替换或清除活体装备槽位。槽位使用 `mainhand`、`offhand`、`feet`、`legs`、`chest`、`head` 或 `body`。可用槽位由实体类型决定。 |
| `entity.effects(done)` / `entity.addEffect(id, options, done)` | 查询活体的生效状态，或按原版合并规则应用已注册状态。持续时间 `duration` 使用游戏 tick，`-1` 表示无限持续。可选 `amplifier`、`ambient`、`particles` 和 `icon`。 |
| `entity.removeEffect(id, done)` / `entity.clearEffects(done)` | 移除一个或全部状态效果，返回是否实际移除了效果。 |
| `entity.riding(done)` / `entity.mount(vehicle, done)` / `entity.dismount(done)` | 查询坐骑 `vehicle` 和直接乘客 `passengers`，或按原版规则上、下坐骑。坐骑是同一脚本会话和维度中的实体句柄。已是乘客时可先主动离开当前坐骑。 |
| `entity.discard(done)` | 移除非玩家实体。 |
| `entity.getData(done)` / `entity.setData(value, done)` | 读取或写入当前包附在实体上的数据。 |
| `entities.on(id, event, listener)` / `entities.intercept(id, event, listener)` | 订阅或拦截指定实体类型的事件。event 使用 join、interact 等短名。 |

```js
// @ts-check
/// <reference path="../types/game.d.ts" />

Game.entities().behavior("courier", "spawn", ({ entity }) => {
  entity.setEquipment("mainhand", "minecraft:torch", 1, (_, error) => {
    if (error) console.error(error)
  })
  entity.addEffect("minecraft:speed", { duration: 400, amplifier: 1, particles: false }, (_, error) => {
    if (error) console.error(error)
  })
})
```

实体快照含 id、entity（UUID）、name、dimension、x、y、z、yaw、pitch、velocity。活体另有 health、maxHealth。玩家移动到新维度后可以用同一个 UUID 获取新维度的句柄。

## 物品与库存

| API | 行为 |
| --- | --- |
| `items.type(id)` | 获取注册物品的类型句柄。item.id() 返回注册 ID。 |
| `item.give(playerUuid, count, done)` / `item.take(playerUuid, count, done)` | 发放或扣除指定物品，返回实际插入或移除的数量。 |
| `item.cooldown(player, done)` / `item.setCooldown(player, ticks, done)` | 读写玩家的原版物品冷却，读取值为剩余比例，写入 0 清除冷却。 |
| `item.drop(dimension, x, y, z, count, done)` | 在已加载区块生成原版掉落实体，返回其可复用的实体句柄。 |
| `entity.droppedItem(done)` / `setDroppedItem(id, count, done)` | 读取或替换掉落实体的堆叠，快照还包含存活 tick、是否延迟拾取和保留玩家。 |
| `entity.setPickupDelay(ticks, done)` / `setPickupTarget(player, done)` | 控制掉落物等待拾取的 tick 或保留玩家，空字符串恢复普通拾取。 |
| `items.slot(playerUuid, index)` | 获取玩家原版库存的零基槽位，包括主库存、装备和副手。 |
| `items.inventory(playerUuid, done)` | 按槽位顺序返回整个库存快照，含空槽和每项的 slot 编号。 |
| `items.playerInventory(playerUuid)` | 获取玩家库存句柄。`inventory.slot(index)` 复用 `items.slot()` 的同一对象。 |
| `block.inventory([side])` / `items.blockInventory(dimension, x, y, z[, side])` | 获取方块库存句柄。指定面时使用该面的 NeoForge 自动化输入、输出规则。 |
| `entity.inventory([side])` / `items.entityInventory(dimension, uuid[, side])` | 获取实体库存句柄。实体需要原生库存或 NeoForge 物品能力。 |
| `inventory.kind()` / `player()` | 读取地址类型 `player`、`block` 或 `entity`。玩家地址的 `player()` 返回 UUID，其他地址返回 `null`。 |
| `inventory.exists(done)` / `size(done)` / `get(done)` | 检查已加载对象是否有库存，读取槽位数或所有零基槽位快照。 |
| `inventory.slot(index)` / `slot.inventory()` / `slot.index()` | 从库存定位槽位，从槽位返回所属库存或索引。`slot.player()` 与所属库存行为相同。 |
| `slot.get(done)` | 返回当前 id、count、damage、maxDamage 和 maxCount。 |
| `slot.set(id, count, done)` / `slot.clear(done)` | 替换或清空槽位。set 要求数量在该物品的堆叠上限内。 |
| `slot.setCount(count, done)` | 修改原物品堆的数量并保留组件，数量为零时清空槽位。 |
| `slot.setDamage(damage, done)` | 修改耐久损耗，范围 0 到该物品的最大耐久值。 |
| `slot.getData(done)` / `slot.setData(value, done)` | 读取或写入当前包附在该物品堆上的自定义数据。 |
| `slot.componentIds(done)` / `slot.component(id, done)` | 列出可读取的持久化组件 ID，按原版 codec 解码当前值。组件缺失时返回 null。 |
| `slot.setComponent(id, value, done)` / `slot.removeComponent(id, done)` | 使用原版 codec 校验并修改单个堆叠的组件。数量和组件需满足原版堆叠规则。 |
| `slot.insert(id, count, simulate, done)` / `slot.extract(count, simulate, done)` | 按库存规则插入默认物品堆或移除物品。分别返回实际接受数量和移出物品的快照。`simulate` 为 `true` 时只测算结果。 |
| `slot.transferTo(target, count, done)` | 在同一次游戏线程操作中移动物品，保留原堆叠的所有数据和组件，返回实际移动数。两个槽位都需要未指定面的原生库存。 |
| `items.on(id, event, listener)` / `items.intercept(id, event, listener)` | 用 use、use_on、interact_entity、attack_entity、finish、pickup 或 toss 等短名订阅指定物品。事件表标出了可拦截的操作。 |

库存和槽位句柄按地址复用。每次读写都会解析当前的原版库存，方块换掉或槽位换了物品时，句柄继续指向该地址。玩家需要在线，实体需要已加载，方块读写不会加载区块。双箱子的未指定面地址访问该坐标对应的半箱，用菜单打开时沿用原版合并规则。指定面的库存使用 `insert` 和 `extract` 写入，直接替换和跨槽移动用于支持相应操作的未指定面库存。

### 数据组件与持续使用

`GameRegistry.component(id)` 注册原生数据组件，供物品堆保存和同步任意 JSON 值。`GameRegistry.item` 的 `components` 可以配置这类组件及原版持久化组件的默认值。原版组件遵循各自的 codec，例如 `minecraft:tool` 接受工具规则对象，`minecraft:custom_name` 在 Minecraft 1.21.1 接受序列化后的文本 JSON 字符串。包私有的 `minecraft:custom_data` 使用 `slot.getData` 和 `slot.setData`。

`use.duration` 以 tick 配置持续使用时间，`use.animation` 选择原版客户端手持动作。`finish` 观察计时完成，`use_stop` 观察提前松手。钩子可取用玩家库存中的原始槽位句柄。

```js
// register.js
GameRegistry.component("charge")
GameRegistry.item("wand", {
  use: { duration: 24, animation: "bow" },
  components: {
    "workshop:charge": { energy: 3 },
    "minecraft:tool": {
      rules: [{ blocks: ["minecraft:stone"], speed: 4, correct_for_drops: true }]
    }
  }
})

// server.js
Game.items().behavior("wand", "finish", ({ slot }) => {
  if (slot) slot.setComponent("workshop:charge", { energy: 0 }, () => {})
})
```

### 文档物品

`GameRegistry.documentComponent(id, options)` 声明文本组件，`x` 和 `y` 是文档上的像素坐标（0–127），`color` 为 RGB 整数。`GameRegistry.item(id, { document: true })` 启用 DocumentItem 手持渲染，库存中默认显示纸张图标，可以用包中的物品模型覆盖。`document`、`model`、`food` 和 `use` 的组合受注册选项约束，文档物品使用 `document: true` 单独声明渲染和使用行为。通过槽位的组件 API 读写 `kasuga_lib:document_components`，值为组件 ID 到文本的对象。单段文本最多 256 字符，随物品堆保存和同步。

```js
// register.js
GameRegistry.documentComponent("title", { x: 8, y: 10, color: 0x243844 })
GameRegistry.item("permit", { document: true, maxStackSize: 1 })

// server.js
Game.items().behavior("permit", "use", ({ slot }) => {
  if (slot) slot.setComponent("kasuga_lib:document_components", { "workshop:title": "通行证" }, () => {})
})
```

### 储物方块与原版菜单

在注册入口用 `GameRegistry.block("locker", { inventory: { rows: 1, title: "Locker", openOnUse: true } })` 声明储物方块。`rows` 允许 1 到 6，每行九个槽位，默认三行。`title` 省略时使用方块的本地化名称。`openOnUse` 默认开启原版右击菜单，也可以关闭并交由脚本决定开启时机。库存随方块实体保存，支持漏斗等自动化，正式移除方块时掉落其内容。省略 `redstone.comparator` 时，比较器读取库存装满程度。

`inventory.open(playerUuid, done)` 可以打开未指定面的方块库存所提供的原版菜单。玩家须在线、与方块同维度且满足普通交互距离和权限。`items.menu(playerUuid, done)` 查询已打开的菜单，未打开返回 `null`。`items.closeMenu(playerUuid, done)` 关闭现有菜单并报告是否执行了关闭。全局 `menu.open` 和 `menu.close` 也会报告原版或其他模组的菜单。菜单快照的 `slots` 是界面中全部槽位的数量，包括其中展示的玩家槽位。

储物方块的三个库存行为还提供可复用的 `inventory` 句柄。服务端按 tick 汇总库存变动，回调适合观察最终内容。`rows` 在注册时确定，调整存档中已有容器的行数前，应先搬出超出新容量的物品。

```js
// @ts-check
/// <reference path="../types/game.d.ts" />

Game.blocks().behavior("locker", "inventory_open", ({ inventory, snapshot }) => {
  const input = Game.items().playerInventory(snapshot.player).slot(0)
  input.transferTo(inventory.slot(0), 1, (moved, error) => {
    if (!error && moved === 1) console.log("Deposited one item")
  })
})
```

### 脚本菜单

在安装内容包的 `entry.register` 中用 `GameRegistry.menu(id, definition)` 声明菜单。`Game.menus().type(id)` 返回包内复用的句柄。

| 后端 | 使用方式 |
| --- | --- |
| 原版 | 设 `backend: "vanilla"`，在双端安装注册此菜单的内容包。支持原版鼠标操作和库存快捷转移。 |
| LDLib2 | 省略 `backend` 或设 `backend: "ldlib"`，双端安装 KasugaLib 的 LDLib2 适配器。 |
| Compose | 在 LDLib2 组件树中加入 `{ type: "compose", children }`，双端再安装 Compose 适配器。库存槽放在 Compose 子树外。 |

`menus.available()` 检查服务端 LDLib2 适配器。可传 `"vanilla"`、`"ldlib"` 或 `"compose"` 查询指定后端。打开菜单时还会检查玩家客户端的适配能力。

| 节点 `type` | 字段与行为 |
| --- | --- |
| `row`、`column` | `children` 是子组件数组。原版菜单和面板会将超宽的行换行。 |
| `text`、`button` | 文本传 `text`。按钮传唯一的 `id` 和可选 `label`，按下后触发动作回调。 |
| `text_field` | 传 `id`、可选 `label`、`value`、`width` 和 `maxLength`。初始文本为空，长度上限默认 256，可设 1–1024。只接受单行文本。 |
| `toggle` | `value` 为布尔值，默认 `false`。同样支持 `id`、`label` 和 `width`。 |
| `slider` | `min` 和 `max` 默认 0 和 1，`step` 默认范围的百分之一。`value` 默认为下界，交互值按步长取整，两个端点均可选中。 |
| `choice` | `options` 提供 1–64 个互异字符串。`value` 必须是选项之一，默认第一项。 |
| `progress` | `value` 在 0–1 之间，支持 `width`、`height`。传唯一 `id` 后可通过句柄更新。 |
| `image`、`item`、`spacer` | 图片传 `texture`（资源 ID，如 `minecraft:textures/item/diamond.png`），图标传已注册物品的 `id`。三者均支持 `width` 和 `height`。 |
| `player_slot`、`storage_slot` | `index` 分别是玩家主库存的 0–35 和绑定容器的 0–53。原版菜单可同时传 `x`、`y`，指定槽位左上角相对于菜单左上角的坐标，单位是 GUI 像素。 |

`menu.open(player, done)` 可打开展示菜单或使用玩家库存的菜单。包含 `storage_slot` 时调用 `menu.open(player, inventory, done)`，绑定同维度、交互距离内且玩家有权限使用的无方向方块库存。打开成功返回窗口号。包卸载、玩家离开、容器被替换或 `Game.items().closeMenu()` 会关闭窗口。

`menu.onAction(listener)` 订阅 `menu.action`，提供 `id`、`player`、`menu` 和 `action`。`menu.onInput(listener)` 订阅 `menu.input`，提供 `id`、`player`、`menu`、`control` 和校验后的 `value`。文本和选项返回字符串，开关返回布尔值，滑块返回数字。输入随玩家编辑发出，初始值不触发回调。`menu.setProgress(player, window, id, value, done)` 更新指定玩家窗口内的进度条，窗口已经关闭时返回 `false`。

```js
// register.js
// @ts-check
/** @type {import("game").ScriptMenuDefinition} */
const definition = {
  backend: "vanilla",
  title: "工坊",
  children: [
    { type: "row", children: [{ type: "storage_slot", index: 0 }, { type: "player_slot", index: 0 }] },
    { type: "slider", id: "speed", label: "速度", min: 0, max: 100, step: 5 },
    { type: "progress", id: "speed_preview" },
    { type: "button", id: "confirm", label: "确认" }
  ]
}
GameRegistry.menu("workbench", definition)

// server.js
// @ts-check
if (Game.menus().available("vanilla")) {
  const menu = Game.menus().type("workbench")
  menu.onAction(({ player, action }) => console.log(player, action))
  menu.onInput(({ player, menu: window, control, value }) => {
    if (control === "speed" && typeof value === "number") {
      menu.setProgress(player, window, "speed_preview", value / 100, () => {})
    }
  })
  Game.blocks().behavior("locker", "inventory_open", ({ snapshot, inventory }) => {
    menu.open(snapshot.player, inventory, () => {})
  })
}
```


## 世界、维度和区块

`Game.worlds()` 提供服务端世界访问。世界按维度 ID 取得并复用。时间和天气修改使用 `minecraft:overworld` 句柄，读取可以指定任意已加载维度。

| API | 行为 |
| --- | --- |
| `worlds.list(done)` / `worlds.get(dimension)` | 列出当前维度快照，或取得指定维度的句柄。 |
| `world.get(done)` | 返回维度 ID、游戏时间、昼夜时间、建筑高度范围、难度、天空光和当前天气。上界 `maxY` 不含该高度。 |
| `world.block(x, y, z)` | 复用相同地址的 `Game.blocks().at()` 句柄。 |
| `world.chunk(chunkX, chunkZ, done)` | 查询已在内存中的完整区块，返回区块坐标及当前 tick 状态，查不到返回 `null`。坐标单位是区块。 |
| `world.chunkHandle(chunkX, chunkZ)` | 返回该区块的复用句柄。`pin(mode, done)` 申请原版区块票据，`get(done)` 查询完成后的状态。`release(done)` 或脚本包卸载会归还票据。 |
| `world.biomeAt(x, y, z, done)` / `world.heightAt(x, z, heightmap, done)` | 查询已加载位置的生物群系 ID 或高度图。高度图返回匹配顶方块的上一格 Y，支持 `world_surface`、`ocean_floor`、`motion_blocking` 和 `motion_blocking_no_leaves`。 |
| `world.blocks(x, y, z, endX, endY, endZ, done)` / `world.fill(..., id, properties, done)` | 读取或替换两个含端点角之间的区域。最多 4096 格，操作前校验整个区域已加载。读取时 X 先递增，填充返回实际改变数。 |
| `world.raycast(ray, done)` | 对已加载区域执行 128 格以内的原版方块和流体射线。命中包含方块句柄、面、坐标和是否从内部开始，未命中返回 null。 |
| `world.spawn(done)` / `world.setSpawn(x, y, z, angle, done)` | 查询维度共享出生点和角度，或更新主世界共享出生点。 |
| `world.gameRules(done)` / `world.setGameRule(name, value, done)` | 查询布尔和整数游戏规则，或按原版范围及类型更新主世界规则。 |
| `world.border(done)` / `world.setBorder(centerX, centerZ, size, seconds, done)` | 查询边界与过渡状态，或设定主世界边界的中心、直径和过渡时间。 |
| `world.setDayTime(ticks, done)` / `world.setWeather(type, duration, done)` | 设定昼夜时间或一段时间的天气。tick 为游戏刻，天气为 `clear`、`rain` 或 `thunder`。 |

脚本入口可以订阅 `world.ready` 获取会话启用时已经存在的维度。后续的 `world.load`、`world.unload` 和区块钩子通知原生生命周期。区块加载通知可能早于其进入可访问状态，后续操作可用 `world.chunk()` 检查当前状态。

```js
// @ts-check
/// <reference path="../types/game.d.ts" />

Game.events().on("world.ready", ({ worlds }) => {
  const overworld = worlds.find(world => world.dimension === "minecraft:overworld")
  if (!overworld) return
  Game.worlds().get(overworld.dimension).setWeather("clear", 1200, (_, error) => {
    if (error) console.error(error)
  })
})
```

## 事件

events.on(event, listener) 订阅一个事件。带类型的 events.on(event, typeId, listener) 按事件快照的 id 字段筛选。注册返回订阅编号，events.off(id) 撤销它。blocks、entities、items 和 network 的订阅可以用同一个 events.off 移除。

events.intercept(event, typeId, listener) 对标有“可拦截”的内容事件注册接管规则。聊天使用 events.intercept("player.chat", listener)。游戏线程接受回调入队时就接管原行为，回调本身之后执行。观察事件使用 on。高频事件队列满时会丢弃新通知，拦截规则也随该次通知一起跳过。

events.emit(name, data) 向同一逻辑端当前游戏运行时的脚本发布 custom:name。事件快照含 data 和发布包名 package。

`events.listen(event, filter, listener)` 与 `events.interceptMatching(event, filter, listener)` 支持按注册 ID、维度、玩家、操作实体或快照中的标量字段筛选。一个包内，较高的 `priority` 先执行，同优先级按注册顺序执行。

| 事件 | 端 | 快照与行为 |
| --- | --- | --- |
| `server.tick` / `client.tick` | 对应端 | 服务端含 tick，客户端按客户端 tick 通知。 |
| `server.started` / `server.stopping` / `server.stopped` | 服务端 | 服务端进入运行态、开始停服、完成停服时发送当前 tick。会话在服务端启动后启用时会补送 `server.started`。 |
| `world.ready` / `world.load` / `world.save` / `world.unload` | 服务端 | 会话启用时的维度列表，以及运行期间的维度加载、保存和卸载快照。 |
| `world.tick` | 服务端 | 每个维度 tick 后发送维度 ID、游戏时间与昼夜时间。 |
| `chunk.load` / `chunk.unload` | 服务端 | 维度和区块坐标，加载时另含 `newlyGenerated`。 |
| `client.key` / `client.mouse` | 客户端 | 游戏画面中的 GLFW key 或 button、action、modifiers。 |
| `client.join` / `client.leave` | 客户端 | 连接建立或断开，join 含本地玩家 UUID。 |
| `player.join` / `player.leave` / `player.respawn` / `player.dimension` | 服务端 | 玩家快照和 player UUID。dimension 事件另有 from、to。 |
| `player.chat` | 服务端 | 玩家快照和 message。可拦截。 |
| `block.use` / `block.attack` / `block.place` / `block.break` | 服务端 | 方块快照及可用的操作实体和玩家 UUID。use 含实际用手 hand 与点击面 face。attack 在服务端收到开始左击时触发。可拦截。 |
| `block.neighbor` | 服务端 | 通知相邻方块时的方块快照。 |
| `block.drops` / `entity.drops` | 服务端 | 生成后的掉落物快照和方块经验或死亡伤害来源。可拦截添加掉落。 |
| `entity.join` / `entity.leave` / `entity.tick` | 服务端 | 实体快照。join 含 loadedFromDisk，tick 在实体 tick 后触发。 |
| `entity.spawn_attempt` / `entity.travel` | 服务端 | 原版生成或跨维度迁移的前置快照，分别包含生成原因或目标维度。可拦截。 |
| `entity.interact` / `entity.attack` | 服务端 | 目标实体快照以及交互玩家 UUID、用手 hand 和物品快照 item。可拦截。 |
| `entity.damage` / `entity.death` | 服务端 | 实体快照、damageType。damage 另含结算后的 amount。 |
| `entity.equipment_change` | 服务端 | 原版装备同步检测到变化，附带槽位、之前的和当前的物品快照。 |
| `entity.mount_attempt` / `entity.dismount_attempt` | 服务端 | 原版执行坐骑校验时发送的乘客与坐骑快照。最终是否完成可由操作回调或 `entity.riding()` 取得。 |
| `entity.effect_apply` / `entity.effect_remove` / `entity.effect_expire` | 服务端 | 原版合并、移除或到期处理前的效果快照。效果合并后的最终状态可用 `entity.effects()` 查询。 |
| `item.use` / `item.use_on` | 服务端 | 物品快照、操作玩家、实际用手和维度。use_on 另含目标方块坐标及点击面。可拦截。 |
| `item.interact_entity` / `item.attack_entity` | 服务端 | 物品快照及玩家、用手、目标 UUID target 和目标类型 targetType。可拦截。 |
| `item.finish` | 服务端 | 物品快照、使用者、用手及 result 物品快照。 |
| `item.use_start` / `item.use_tick` / `item.use_stop` | 服务端 | 开始、持续、提前松手时的物品和使用者快照、用手和剩余 tick。可按原版规则拦截。 |
| `item.pickup` | 服务端 | 拾取前的物品快照、玩家、掉落物 UUID itemEntity，以及实际拾取 pickedUp 和剩余 remaining 的数量。 |
| `item.toss` | 服务端 | 玩家丢弃物品的快照，以及将生成的掉落物 UUID itemEntity。 |
| `item.craft` | 服务端 | 玩家取出合成产物时报告产物和当时的合成格内容。 |
| `menu.open` / `menu.close` | 服务端 | 原版容器菜单的打开和关闭。快照含 player、menuId、slots 和可用的 type。 |
| `menu.click` / `menu.clicked` | 服务端 | 脚本储物菜单的点击前后快照，含菜单槽位、点击类型、槽内与光标堆叠。`menu.click` 可拦截。 |
| `menu.stack` | 服务端 | 原版物品叠放操作的前置通知，包含点击动作、所在菜单和两侧堆叠。可拦截。 |
| `menu.action` / `menu.input` | 服务端 | 活动脚本菜单的按钮事件与控件输入，发给菜单所属包。 |
| `ui.action` / `ui.input` | 客户端 | 脚本屏幕或世界面板的按钮事件与控件输入。 |
| `package.config_changed` | 配置变更的一端 | 包 JSON 配置的原值与新值。 |
| `form.input` | 服务端 | 仅向活动表单所属包报告字段变化或按钮点击。含玩家、表单 UUID、版本和完整字段快照。 |
| `command.before` | 服务端 | 命令文本、根节点和完整来源快照。可按根节点 ID 接管执行。 |
| `command.result` | 服务端 | 通过脚本执行的命令结果、消息、执行来源和发起包名。 |
| `create.device` | 服务端 | 脚本列车设备的初始化与间隔 tick，含设备类型、列车 UUID 和当前维度。 |

`server.stopping` 在宿主开始停服时发出，`server.stopped` 在世界保存和宿主关闭后发出。回调在所属脚本线程依次处理，事件携带最终 tick。两者用于记录和清理脚本内部状态。世界写入应在停服前通过世界数据 API 完成。

## 客户端和服务端通信

network.on(channel, listener) 在当前端订阅包内的频道。network.sendToServer(channel, data, done) 从客户端发送，network.sendToPlayer(playerUuid, channel, data, done) 从服务端向单个玩家发送。回调中的布尔值表示是否有可发送的连接。接收快照含 channel 和 data，服务端还会收到连接对应的 player UUID。

频道由包名和频道名共同定位。服务端脚本应按 player 验证玩法权限，再根据 data 执行操作。单条消息的序列化内容上限为 8192 字符。

```js
// client.js
const network = Game.network()
Game.events().on("client.join", () => {
  network.sendToServer("workshop:request", { kind: "preferences" }, () => {})
})

// server.js
const network = Game.network()
const forms = Game.forms()
network.on("workshop:request", message => {
  if (message.data?.kind !== "preferences") return
  forms.open(message.player, {
    title: "工坊偏好",
    message: "选择本次会话的配置",
    fields: [
      { id: "label", type: "text", label: "名称", max_length: 32 },
      { id: "alerts", type: "toggle", label: "提醒", initial: true },
      { id: "side", type: "choice", label: "方向", options: ["north", "south"] }
    ]
  }, (answer, error) => {
    if (error) return console.error(error)
    if (answer.status === "submitted") {
      Game.data().set("player/" + message.player, answer.values, (_, saveError) => {
        if (saveError) console.error(saveError)
      })
    }
  })
})
```

服务端也可以直接使用 forms.open 为玩家展示表单。

### 请求、响应和群发

`network.broadcast(channel, data, done)` 返回收到消息入队的在线连接数。`network.capabilities(done)` 查询客户端与服务器协商出的 `messages`、`requests`、`forms` 和 `liveForms` 能力，服务端使用 `capabilities(player, done)` 查询指定玩家。

`requestToServer` 和 `requestToPlayer` 等待对端包通过 `handle` 接收请求。服务端收到的请求附带连接认证的玩家 UUID。`respond(token, result, done)` 或 `reject(token, error, done)` 消费一次性令牌。请求超时为 200 宿主 tick，频道或包不可用、超时和断连都通过回调报告。回复始终绑定原来发起请求的连接。

```js
// server.js
Game.network().handle("preferences", request => {
  Game.data().get("player/" + request.player, (saved, error) => {
    if (error !== null) Game.network().reject(request.token, error, () => {})
    else Game.network().respond(request.token, saved, () => {})
  })
})

// client.js
Game.network().requestToServer("preferences", null, (saved, error) => {
  if (error === null) console.log(saved)
})
```

### 表单

forms.open(playerUuid, definition, done) 展示表单。fields 最多六项，允许只有标题和确认按钮。每项的 id 是答案的键。text 接受字符串，toggle 接受布尔值，choice 接受 options 中的一个字符串。字段可使用 initial 设置初始值。text 的 max_length 为 1 至 512，默认 128。choice 最多有 16 个选项。

服务器按发起玩家和本次表单校验回复，同时校验字段、类型和选项。成功结果为 { status: "submitted", values }，其他状态是 cancelled、superseded、timed_out 或 disconnected。每名玩家同时有一个活动表单，超时为 1200 服务端 tick。forms.close(playerUuid, done) 关闭本包为该玩家打开的表单。包重载撤销未完成的表单和回调。

`forms.openLive(player, definition, done)` 返回表单 UUID，客户端从版本 1 开始展示。`definition.actions` 最多有三个按钮，每个按钮接受 `id`、可选的 `label` 和默认开启的 `enabled`。字段编辑按客户端 tick 合并，`form.input` 以 `kind: "change"` 报告最新字段值。按钮点击以 `kind: "action"` 报告按钮 ID 和当前所有字段值。最终确认通过 `done` 返回最新版本的字段值。

`forms.update(player, form, revision, definition, done)` 在原窗口替换标题、消息、字段初值和动作。只有表单及当前版本匹配才应用更新，成功后版本加一并返回 `true`。脚本可以使用 `form.input` 的 `values` 作为新版本的初值来保留玩家输入。服务端按当前版本处理交互，客户端收到提交确认后关闭窗口。

```js
const forms = Game.forms()

function preferences(name, reviewed) {
  return {
    title: "工坊偏好",
    message: reviewed ? "已检查当前输入" : "输入名称后可点检查",
    fields: [{ id: "name", type: "text", initial: name, max_length: 32 }],
    actions: [{ id: "review", label: "检查" }]
  }
}

Game.events().on("form.input", input => {
  if (input.kind !== "action" || input.action !== "review") return
  forms.update(input.player, input.form, input.revision,
    preferences(String(input.values.name), true), (_, error) => {
      if (error !== null) console.error(error)
    })
})

function showPreferences(player) {
  return forms.openLive(player, preferences("", false), (answer, error) => {
    if (error !== null) return console.error(error)
    if (answer.status === "submitted") console.log(answer.values.name)
  })
}
```

## 世界数据

Game.data() 持久化到当前世界的 data/kasuga_script.dat，容器由原版 SavedData 管理。键空间按脚本包名隔离，所有维度共用。包重载保留数据，改变包名会使用新的键空间。value 支持字符串、有限数值、布尔值、null、数组和普通对象。`Game.data().player(uuid)` 返回按 UUID 复用的脚本数据句柄，使用世界中的 `data/kasuga_script_player_<uuid>.dat`，玩家离线时也能调用。

| API | 行为 |
| --- | --- |
| `data.get(key, done)` | 读取一个键，缺失时返回 null。 |
| `data.set(key, value, done)` | 写入一个键并标记为待保存。 |
| `data.remove(key, done)` | 删除一个键，返回是否存在。 |
| `data.keys(done)` | 按名称排序返回本包所有键。 |
| `data.readMany(keys, done)` | 一次读取最多 1024 个键，保持请求顺序。每项都有 `key`、`exists` 和 `value`，通过 `exists` 区分缺失和已存储的 `null`。 |
| `data.transaction(request, done)` | 在一次游戏线程操作中检查 `expect`，再一起应用 `set` 与 `remove`。条件都满足时返回 `true`。有条件未满足时返回 `false`，数据保留原值。 |

每个值的序列化长度上限为 16384 字符，每个包最多 1024 个键。正在加载的服务端需要等世界可用后再调用。block、entity、slot 上的 getData 和 setData 会分别跟随各自对象存储。

`expect` 接受 `{key, value}` 或 `{key, missing: true}`，检查针对整次操作开始时的值。一次请求中的写入和删除键须互不重叠，合并后的键数仍受包容量约束。事务请求的序列化长度上限为 1048576 个 UTF-16 代码单元，提交后的数据由原版世界保存流程写入磁盘。

```js
// @ts-check
/// <reference path="../types/game.d.ts" />

Game.data().transaction({
  expect: [{ key: "schema", value: 1 }],
  set: { schema: 2, "rules/enabled": true },
  remove: ["legacy/enabled"]
}, (applied, error) => {
  if (error) console.error(error)
  else if (applied) console.log("Migrated world data to schema 2")
})
```

`version(done)` 读取当前数据范围内的包版本，新数据和既有无版本数据从 0 开始。`migrate(target, steps, done)` 从当前版本沿步骤应用条件、重命名、写入和删除，并将版本与数据一次提交。任一步失败会保留原有数据与版本。进入服务器包时可以先执行迁移，再读取业务数据。

```js
const profile = Game.data().player(playerUuid)
profile.migrate(2, [
  { from: 0, to: 1, rename: { score: "stats/score" } },
  { from: 1, to: 2, set: { "preferences/alerts": true } }
], (_, error) => {
  if (error !== null) return console.error(error)
  profile.flush((_, saveError) => {
    if (saveError !== null) console.error(saveError)
  })
})
```

`flush(done)` 在指定数据文件写盘后报告结果。原版存档流程会产生 `world.save` 事件，表示该维度已进入保存阶段。

## 命令

| API | 行为 |
| --- | --- |
| `commands.register(name, permission, handler)` | 注册 /kasuga_script name [arguments]。permission 是 0 至 4。可用参数名按玩家权限出现在补全列表。 |
| `commands.unregister(name)` | 移除本包定义的命令。 |
| `commands.reply(invocation, message, success, done)` | 向本次调用的命令来源反馈，可用于玩家、控制台和命令方块。invocation 可回复一次，有效期 600 服务端 tick。 |
| `commands.execute(command, done)` | 用服务端命令来源执行游戏内命令，可带前导斜杠。 |
| `commands.executeAs(playerUuid, command, done)` | 用玩家的权限和所在位置执行命令。 |
| `commands.tree(root, limit, done)` / `treeAs(player, root, limit, done)` | 查询当前来源可见的 Brigadier 节点和重定向。root 为空字符串时从全部根开始。 |
| `commands.send(command, done)` | 客户端沿原版路径发送命令。返回是否已交给当前连接，服务端按实际玩家权限处理。 |

命令回调收到 name、arguments、invocation、values 和来源快照。来源含显示名、维度、位置、朝向、权限等级及可用的玩家和实体 UUID。回调排入脚本线程后，Brigadier 返回已受理。`execute` 和 `executeAs` 的结果含 success、result 和捕获的 messages。

```js
const commands = Game.commands()

commands.register("workshop_time", 2, call => {
  commands.execute("time query daytime", (result, error) => {
    if (error) {
      commands.reply(call.invocation, error, false, () => {})
      return
    }
    const message = result.messages.join("\n") || String(result.result)
    commands.reply(call.invocation, message, result.success, () => {})
  })
})
```

### 原生命令根、参数与分支

在 `entry.register` 用 `GameRegistry.command` 定义原生命令根、别名、权限和参数。在 `entry.server` 用 `Game.commands().bind` 绑定运行时处理函数。重载后重新绑定同一个命令即可。固定语法在安装内容时读取，修改后需要重启宿主。

参数按声明顺序解析，支持整数、浮点数、布尔、单词、带引号的字符串、剩余文本、资源 ID、方块坐标、维度、实体和玩家选择器。可选参数应放在必填参数之后。`values` 使用参数名索引，坐标为三元素数组，单个实体或玩家为 UUID，选择多个目标时返回 UUID 数组。补全函数可以在一秒内调用 `commands.suggest` 回复候选值。

```js
// register.js
GameRegistry.command("relay", {
  root: "relay",
  aliases: ["workshop_relay"],
  permission: 2,
  playerOnly: true,
  parameters: [
    { name: "direction", type: "word" },
    { name: "power", type: "integer", min: 0, max: 15, optional: true }
  ]
})

// server.js
const commands = Game.commands()
commands.bind("relay", call => {
  commands.reply(call.invocation, String(call.values.direction), true, () => {})
}, request => {
  if (request.parameter === "direction") commands.suggest(request.invocation, ["east", "west"], () => {})
})
```

`Game.events().intercept("command.before", "minecraft:seed", listener)` 接管对应的原版命令根。未命名空间化的原版命令使用 `minecraft:` 前缀。拦截在脚本回调入队时生效。

玩家、控制台和命令方块的执行会经过 `command.before`。`commands.execute` 和 `executeAs` 的完成回调及 `command.result` 使用脚本执行入口收集的结果。`commands.send` 的回调确认客户端把命令交给当前连接。

更多脚本包、引擎和端侧配置见 [脚本系统](scripting.md)。资源包调用的 ScriptBlocks 和 ScriptTicket 见 [统一资源平台](resource-platform.md#脚本块与-ticket)。

`branches` 可为同一个根声明最多 32 条子命令。每条 `path` 由 1–8 个字面量组成，同一路径可同时执行命令并作为更深路径的父级。回调的 `branch` 给出字面量路径，`values` 和 `arguments` 分别给出解析后的参数和原始参数文字。设置分支时，只有显式提供 `parameters` 才允许直接执行根命令。

`permissionNode: true` 注册一个 NeoForge 布尔权限节点。包内 `workshop:station` 命令对应 `workshop.station`。在线玩家由服务器当前权限处理器判定，默认处理器用声明的 `permission` 检查玩家权限等级。非玩家仍使用命令源等级和 `playerOnly` 条件。包可以通过 `Game.commands().hasPermission(id, player, done)` 查询自己声明的命令。

```js
// entry.register
GameRegistry.command("station", {
  permission: 2,
  permissionNode: true,
  branches: [
    { path: ["list"] },
    { path: ["set"], parameters: [{ name: "name", type: "string" }] }
  ]
})
// entry.server
Game.commands().bind("station", invocation => {
  if (invocation.branch[0] === "set") console.log(invocation.values.name)
})
```

## 音频

安装包在 `entry.register` 用 `GameRegistry.sound("bell", { range: 24 })` 声明声音事件。省略 `range` 时按原版规则由音量决定服务端广播半径。资源包通过同命名空间的 `sounds.json` 将事件映射到 Ogg。曲目元数据沿用 [SceneTrack JSON](builtin-effects-and-audio.md#3-场景曲目与空间音频scenetrack--spatialaudio)。

`Game.audio().sound(id)` 和 `track(resource)` 返回可复用的句柄。`sound.get(done)` 查询注册事件和两档音量的范围。`sound.broadcast(dimension, x, y, z, options, done)` 走原版维度、距离和声音事件。`sound.playFor(player, x, y, z, options, done)` 向指定在线玩家发送原版声音包。`sound.stopFor(player, category, done)` 停止该玩家客户端上匹配声音和分类的全部实例。回调确认服务端处理请求。

客户端用 `sound.playLocal` 或 `track.play` 创建独立的空间声源。默认音量和音高都为 1，允许音量 0–16、音高 0.5–2，可设置 `loop`。曲目固定在原版唱片分类。句柄支持 `get`、`move`、`mix`、`stop`。结束后的句柄仍能查询状态，调整或停止时返回 `false`。状态包含启动中、播放中、自然结束、启动失败和停止。世界切换和脚本包重载会释放活动声源。

客户端用 `Game.audio().bus(id)` 取得包内混音总线。`voice.route(bus, done)` 把声源接到总线，`bus.volume(gain, done)` 统一调整已接入声源的音量，`voice.clearRoute(done)` 恢复独立音量。`voice.follow(node, x, y, z, done)` 使用场景节点的局部坐标跟随节点，节点释放时声源停止。调用 `move` 可恢复独立空间位置。

```js
const sound = Game.audio().sound("workshop:bell")
sound.playLocal(12, 65, 4, { category: "block", loop: true }, (voice, error) => {
  if (error) return
  voice.move(13, 65, 4, () => {})
  voice.mix(0.6, 1.1, () => {})
})
```

## 玩法数据、结构与生成

内容包的 `entry.register` 可以用 `GameRegistry.recipe`、`lootTable`、`tag` 和 `worldgen` 写入原版 JSON 数据文件。生成文件作为内容包的服务端数据包参与 Minecraft 数据加载。

```js
GameRegistry.tag("minecraft:item", "gifts", {
  replace: false,
  values: ["minecraft:apple", "minecraft:bread"]
})
GameRegistry.lootTable("starter", {
  type: "minecraft:chest",
  pools: [{ rolls: 1, entries: [{ type: "minecraft:item", name: "minecraft:apple" }] }]
})
```

运行时 `Game.gameplay()` 可以列出和读取配方、查询任意注册表 tag、列出注册表条目和战利品表，并按已加载世界中的坐标抽取战利品。`rollLoot` 接受工具 ID 或上下文对象。坐标提供原版 origin、方块状态和方块实体。上下文可指定工具、参与实体 UUID、伤害类型、爆炸半径、附魔等级、附魔是否启用和幸运值。原版会校验战利品表的必需参数。

`matchCrafting(dimension, width, height, slots, done)` 使用原版配方管理器匹配 1–3 格宽、1–3 格高的合成输入。按行传入物品堆，空槽用 `null`。成功返回配方 ID、产物快照及与输入槽位对齐的剩余物品，查无匹配时返回 `null`。方法只试算配方，不消耗库存。

`Game.gameplay().dropRule(options)` 在原版生成方块或实体的掉落后、加入世界前应用规则，可移除、替换或追加堆叠，也可设置方块掉落的经验。替换项使用指定类型的默认堆叠。低优先级先应用，高优先级能继续修改结果。`removeDropRule(id)` 撤销规则，脚本包重载也会撤销旧规则。

`GameRegistry.dimensionType` 和 `dimension` 分别向生成的数据包写入原版维度类型和维度定义。与其他 worldgen JSON 一样，注册入口执行后由 Minecraft 在读档时加载。

`GameRegistry.blockFeature` 可以声明最多 96 项相对方块放置。每项带有 `offset`、原版 `state` 及可选的原版方块谓词 `when`，按声明顺序应用。可用 `worldgen("placed_feature", …)` 绑定原版放置修饰器，用 `GameRegistry.biomeModifier` 把放置特性加入群系。`Game.gameplay().placeBlockFeature(dimension, id, x, y, z, done)` 可在运行时手动放置，要求原点和所有目标区块已加载。世界生成线程直接使用声明中的数据和原版谓词。

```js
GameRegistry.blockFeature("workshop_marker", {
  placements: [
    { offset: [0, 0, 0], state: { Name: "minecraft:gold_block" } }
  ]
})
GameRegistry.worldgen("placed_feature", "workshop_marker", {
  feature: "workshop:workshop_marker",
  placement: []
})
```

`Game.structures()` 可以列出当前模板、读取结构尺寸、查看已加载区块中的结构起点、放置模板，以及把最多 32768 格的已加载区域保存为当前存档中的结构。放置前会检查结构包围盒及所需区块均已加载。

## 设备与属性

在注册入口使用 `GameRegistry.device` 声明以 JSON 保存数据的全局设备，用 `deviceAttribute` 声明 JSON 属性。属性可启用唯一约束、索引查询或关闭持久化。设备和属性类型跟随包命名空间注册。

```js
GameRegistry.device("counter", { value: 0 })
GameRegistry.deviceAttribute("owner", { unique: true })
GameRegistry.deviceAttribute("group", { indexable: true })
```

`Game.devices()` 返回可复用句柄，可以创建和列举当前世界中的设备，读写或删除脚本定义设备，添加、移除和查询注册属性。设备和持久属性在原版存档或正常停服时写入世界的 `devices/`。属性查询按 JSON 值匹配，对象字段顺序不影响结果。重复增删同一属性返回 `false`，已被其他设备占用的唯一属性会返回错误。

```js
Game.devices().create("workshop:counter", (device, error) => {
  if (error !== null) return
  device.setData({ value: 3 }, () => {})
  device.addAttribute("workshop:owner", { player: "server-assigned-uuid" }, () => {})
})
Game.devices().findByAttribute("workshop:owner", { player: "server-assigned-uuid" }, (devices, error) => {
  if (error === null) console.log(devices.map(device => device.id()))
})
```

`Game.devices().graph(id)` 取得当前包会话的有向图。`replace({ nodes, edges }, done)` 一次应用至多 128 个设备和 256 条链接，边由 `from`、`to` 与可选的非负 `cost` 描述。`path(from, to, done)` 返回最小成本路径和复用的设备句柄。`topology(done)` 按边的方向把起点排在终点前，并返回因依赖环阻塞的设备。设备删除后，后续查询会移除对应的节点和边。跨会话保留图定义可使用世界数据 API，并在入口中重新应用。

## 可选 Create API

安装 Create 后，`Game.create()` 提供服务端列车、轨道网络和车站快照。`navigate(train, station, maxCost, done)` 启动原生站点导航，返回路径距离或 `null`。`cancelNavigation` 取消导航，`targetSpeed` 受列车当前最高速度限制。没有 Create 时，`available()` 返回 `false`。

```js
const create = Game.create()
if (create.available()) {
  create.trains(128, (result, error) => {
    if (error === null) console.log(result.trains)
  })
}
```

`trackAt(dimension, x, y, z)` 复用一个轨道地址句柄。`get(done)` 读取材质、轨道轴向及法向量。`align(dx, dy, dz, done)` 加上由 Create 选择的轴向和正负方向。`block()` 返回相同坐标的普通方块句柄。客户端可用 `Game.scenes().followContraption(entity, x, y, z, done)` 把场景挂在已追踪的车体或其他 Create 机械结构上。

在注册入口用 `GameRegistry.trainDevice("counter", { trips: 0 }, 20)` 给每列车附加一个设备系统。第三个参数是 tick 间隔，`0` 仅启用初始化通知。服务端通过 `create.device` 事件取得列车 UUID、设备类型和 `initialize` 或 `tick` 阶段，并用 `Game.create().device(train, type)` 读写该列车存档中的 JSON。可用性由双端各自安装的 Create 集成决定，车站装配和原生线路编辑通过 Create 自身的宿主流程操作。

## 客户端场景、物理、摄像机、渲染与 UI

`Game.scenes()`、`cameras()`、`rendering()` 和 `ui()` 提供客户端场景、相机、界面和渲染。场景树中的组、模型、结构快照及点光源、面光源和体积光均返回可复用句柄。释放父节点或更换世界也会释放子节点。光源可设置 RGB 或色温、范围与强度，并继承父节点变换。`followEntity`、`followBody` 和 `followContraption` 分别把场景挂在客户端实体、当前包的物理刚体或 Create 机械结构上。`worldPosition` 返回应用挂载和父子变换后的坐标。

`Game.physics()` 在客户端和服务端复用 Box3D，提供三种刚体形状、地面、可选 Minecraft 地形碰撞、步进、射线、接触、力、冲量和距离关节。`available` 查询原生库可用性。服务端通过 `body.driveEntity(uuid, done)` 把仿真的刚体位置用于驱动同维度已加载的非玩家实体。实体须未乘坐其他实体。一个实体同时只能有一个驱动刚体，`releaseEntity` 或释放刚体可解除绑定。

摄像机包括玩家相机、自由相机和跟随客户端可见实体的相机。帧捕获返回宽高及 Base64 RGBA 像素。渲染 API 还提供原版粒子发射和客户端黑洞后处理效果。UI API 提供本地表单、世界提示、曲目面板与渐黑转场。

`camera.watchFrames(interval, listener, done)` 按渲染帧数采样，回调仍在脚本线程运行。上一帧尚在等待或处理时会跳过新样本。`camera.viewport(layout, done)` 把离屏相机的 GPU 输出显示在 HUD。`x`、`y`、`width`、`height` 使用从窗口左上角起算的比例坐标，多个视口按 `order` 叠放。离屏相机的基础资源包含本机安装的脚本内容包和生成的物品模型。订阅和视口均可通过句柄释放，释放相机也会关闭所属资源。

`Game.rendering().postProcess(name, { view, priority, passes }, done)` 把全屏处理链加入指定视图。每个 pass 使用 `assets/<命名空间>/shaders/core/` 下的资源声明，配置颜色、深度采样器名和输出比例。GLSL 保存在资源文件中。`get` 可查询 shader 状态和已渲染帧数，`enabled` 切换管线，`remove` 释放效果。

```js
Game.scenes().open(0, 65, 0, (root, error) => {
  if (error !== null) return
  root.group((group, problem) => {
    if (problem !== null) return
    group.light({ type: "point", temperature: 4200, intensity: 3 }, () => {})
    group.model("workshop:assembly", "", () => {})
  })
})
Game.cameras().free({ x: 0, y: 80, z: 0, width: 160, height: 90 }, (camera, error) => {
  if (error === null) camera.capture((frame, failure) => {
    if (failure === null) console.log(frame.width, frame.height, frame.rgbaBase64.length)
  })
})
```

场景、摄像机、物理、渲染效果和 UI 资源按包和所属世界的生命周期释放。自定义底层渲染后端、原生实体渲染器类和角色控制器构造使用对应的 Java 接口。

### 客户端屏幕、HUD 与世界面板

`Game.ui().panel(name, definition, done)` 在客户端世界内创建面板，回调返回其复用句柄。`screen`（默认）打开独立屏幕，`hud` 使用窗口左上角起算的 `left`、`top` 定位，`world` 在世界坐标 `x`、`y`、`z` 处创建面板。世界面板支持按度数设置 `yaw`、`pitch`、`roll`，用 `scale` 设置每 GUI 像素对应的方块长度，默认 `0.01`。

面板复用原版菜单的组件树。库存槽使用服务端菜单。HUD 接受文本、图片、物品图标、间距和进度条。屏幕和世界面板还接受按钮与输入控件。`ui.action` 回调提供 `id` 与 `action`，`ui.input` 提供 `id`、`control` 和与菜单一致的 `value`。事件的 `id` 由包命名空间和面板名组成，可通过 `panel.id()` 获取。

`panel.setProgress(id, value, done)` 更新具名进度条。`panel.placement(definition, done)` 重新设置世界面板的坐标和朝向。`panel.openPointer(done)` 在游戏中打开世界 UI 指针层，可点击和输入，按 Escape 退出指针层。关闭独立屏幕、切换客户端世界、移除句柄或卸载包时，宿主回收相应面板及输入注册。

```js
// client.js
// @ts-check
/** @type {import("game").ScriptPanelDefinition<"hud">} */
const definition = {
  mode: "hud", left: 12, top: 12, width: 160, title: "工坊",
  children: [{ type: "progress", id: "load", value: 0.25 }]
}
Game.ui().panel("workshop_status", definition, (panel, error) => {
  if (error === null) panel.setProgress("load", 0.8, () => {})
})
```

`Game.ui().form(definition, done)` 打开客户端本地表单。`Game.ui().configuration(definition, done)` 用当前包的 JSON 配置预填表单，提交时合并表单字段并保存。取消保留之前的配置。配置变更会发出 `package.config_changed` 事件，携带原值 `previous` 和新值 `config`。`Game.host().config()` 读取配置，`Game.host().updateConfig(patch)` 可直接合并顶层键。


## 包资源、宿主信息与任务

`Game.resources()` 以当前包目录为根查询是否存在文件、列出目录项，或将包内文件读为 UTF-8 与 Base64。单个文件的读取上限是 1 MiB。资源句柄的路径总是相对于该包目录。

`Game.resources().workspace()` 返回当前脚本会话独享的可写内存工作区，重复调用复用同一个句柄。用 `stat` 和 `list` 检查节点和目录，用 `readText` 或 `readBase64` 按字节上限读取。工作区容量为 8 MiB，单次读取上限为 1 MiB，会话内累计读取上限为 64 MiB。包重载时释放工作区。

`workspace.transaction(edits)` 按顺序原子提交最多 256 项操作。操作类型为 `write_text`、`write_base64`、`mkdirs`、`delete` 和 `move`。写入自动创建父目录，移动可覆盖目标。任一操作失败时整批回滚。返回值含提交代次、时间和变化列表。

`workspace.watch(path, listener)` 按路径前缀订阅，空字符串表示工作区根。每次提交发送一个变化批次。回调在本包脚本线程运行，`unwatch(token)` 释放订阅，也可在回调内调用。托管脚本用 `Resources.workspace(id)` 访问宿主授权的工作区。需要随世界存档的数据可用 `Game.data()`。

```js
const workspace = Game.resources().workspace()
const token = workspace.watch("drafts", ({ changes }) => {
  console.log(changes.map(change => change.path).join(", "))
})
workspace.transaction([
  { type: "write_text", path: "drafts/new.json", text: JSON.stringify({ enabled: true }) },
  { type: "move", path: "drafts/new.json", target: "drafts/current.json" }
])
```

`Game.host().info()` 返回 Minecraft 版本、运行端、包名、脚本引擎及版本信息。`modVersion(id)` 查询已安装模组。`config()` 优先读取 `config/kasuga_lib/scripts/<包名>.json`，再读取包目录中的 `config.json`，JSON 大小上限为 64 KiB。不存在时返回 null。

`Game.tasks().after(ticks, callback)` 在宿主 tick 后执行一次。`every(ticks, listener)` 创建间隔任务，`cancel(id)` 取消并释放回调。间隔限制为 1–72000 tick，包重载会释放所有任务。

`Game.tasks().workflow(id)` 返回绑定到世界 `.dat` 的任务句柄。`transition(0, stage, delay, state, done)` 创建当前没有记录的 ID，已有记录则使用 `get` 或 `onDue` 返回的版本推进。每次成功推进或完成都会分配包内单调递增的安全整数版本，版本计数随世界保存。提交过期版本返回 `false`。

每个包可以同时有 256 个活跃任务。`finish(revision, done)` 立即释放名额，并保留 `due` 为 `null` 的快照。每包最多保留 256 条完成记录，新完成时按完成版本淘汰最旧的记录。可以使用快照版本重新开启仍在历史中的 ID，也可以用 `0` 重建已淘汰的 ID。重建后的版本会大于旧任务版本。

`onDue` 会投递到期的活跃阶段。脚本重载或重启后会再次投递到期且未完成的阶段，跨会话副作用应按版本去重。旧存档的活跃阶段与完成快照会在首次加载时迁移，并保留原有版本。

```js
const delivery = Game.tasks().workflow("delivery")
delivery.onDue(({ revision, stage }) => {
  if (stage === "ready") delivery.finish(revision, () => {})
})
delivery.transition(0, "ready", 40, { destination: "workshop" }, () => {})
```

```js
const resources = Game.resources()
if (resources.exists("config.json")) {
  const config = JSON.parse(resources.readText("config.json"))
  console.log(config)
}
Game.tasks().every(20, ({ tick }) => console.log("tick", tick))
```

## Minecraft 宿主覆盖清单

下表按 Minecraft 宿主的 24 个能力组列出玩法入口。Java 扩展列列出仍由宿主扩展实现的相关能力。事件与注册接口以本页和 `game.d.ts` 的声明为准。

| 能力 | 脚本入口 | Java 宿主扩展 |
| --- | --- | --- |
| 方块 | 注册、方块状态、红石、含水、形状、放置与生命周期、方块实体数据、容器及模型。 | — |
| 实体与玩家 | 活体注册、属性、生命周期、生成、伤害、装备、效果、坐骑、传送、寻路、AI 和模型。 | 自定义原生实体类和渲染器。 |
| 物品与库存 | 注册、堆叠、耐久、食物、持有行为、掉落、组件、容器间移动和物品模型。 | — |
| 事件 | 两端 tick、玩家、方块、实体、物品、菜单、命令和自定义事件。支持条件、优先级和规定事件的接管。 | 第三方总线事件桥接、任意菜单的全量点击前后拦截。 |
| 双端通信与表单 | JSON 消息、单发、群发、双向请求响应、字段和按钮事件、版本化更新与关闭。 | — |
| 世界数据 | 世界 `.dat`、离线玩家数据、多键读写、原子比较与更新、版本迁移、显式写盘及停服通知。 | — |
| 自定义命令 | 固定根与 Brigadier 根、参数、分支、别名、NeoForge 权限、补全和回复。 | 自定义 Brigadier 参数解析器。 |
| 游戏内指令 | 服务端执行、玩家身份执行、客户端发送、读取命令树、执行前接管及脚本发起的命令结果。 | 全局命令结果钩子。 |
| 世界、维度和区块 | 数据包维度、原版区块票据、区域与射线、群系、高度图、游戏规则、边界与时间天气。 | 维度运行期装卸。 |
| 其他原生注册表 | 状态效果、流体、声音、创造栏、物品与文档组件、全局设备和设备属性。 | 新原生注册表类型。 |
| 配方、标签与战利品 | 包数据生成、配方查询和原版合成试算、tag 成员、战利品抽取及掉落规则。 | 自定义配方序列化器和实时合成拦截。 |
| 结构与世界生成 | 原版 worldgen 数据、条件方块放置特性、群系修饰器、结构读取、放置和保存。 | 自定义并行生成阶段与生成器。 |
| 屏幕、容器布局与 HUD | 双端表单、配置表单、原版与 LDLib2 菜单、Compose 子树、绑定库存槽、独立屏幕、HUD 和交互式世界面板。 | 自定义原生控件、任意 Compose 组件。 |
| 资源与 VFS | 包文件读取、托管资源授权、可写工作区、原子事务及路径变更订阅。 | 自定义资源编译器和 VFS 后端。 |
| 定时与任务 | 宿主 tick 任务、间隔任务和 `.dat` 持久化的版本化工作流。 | — |
| 动画与 FSM | Animator 变量、FSM 条件和动作，以及绑定模型的方块和实体状态与参数。 | 新的原生参数 codec 和姿态后端。 |
| 场景与模型 | 组、模型、结构快照、变换、骨骼显隐、层布局、光源，支持实体、刚体和 Create 车体挂载。 | 自定义模型格式和场景节点类型。 |
| 物理与碰撞 | 刚体、地面、地形、力和冲量、关节、接触、射线及实体位置驱动。 | Box3D 原生角色控制器。 |
| 摄像机、视图和帧输出 | 玩家与离屏相机、姿态和投影、RGBA 捕获、帧订阅与 HUD 视口。 | 自定义图形后端。 |
| 渲染、粒子、光源与后处理 | 场景光源、原版粒子、黑洞效果、资源驱动的全屏处理链与 shader 状态。 | 自定义渲染视图和底层渲染管线。 |
| 音频 | 声音注册、服务端广播、客户端空间声源、场景跟随、混音总线与曲目元数据。 | — |
| 设备、连通图与文档组件 | 持久化设备与属性、有向图寻径与拓扑排序、文本组件与 DocumentItem 渲染。 | 自定义设备实现和文档组件渲染器。 |
| Create 集成 | 列车、轨网、轨道轴向、原生站点导航、车体挂载和持久化列车设备。 | 站点装配、线路编辑和原生设备实现。 |
| 模组宿主生命周期与配置 | 端、包名、版本和模组信息、JSON 配置、启动与停服事件和重载。 | Java 模组扩展入口和配置界面。 |
