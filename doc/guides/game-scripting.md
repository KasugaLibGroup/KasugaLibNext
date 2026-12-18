# 游戏脚本 API

Lattice 脚本运行时允许内容包用 JavaScript 注册内容、响应游戏事件并调用世界服务。这个页面保留安装、入口组织和运行边界；脚本对象及选项的完整类型说明见项目附带的 [game.d.ts](../../modules/scripting/src/main/resources/assets/lattice/scripting/game.d.ts)，Java 宿主类型见 [Javadoc](https://lib.kycraft.cn/docs/reference/README)。

## 安装与入口

将脚本包放入实例的 config/lattice/script-content/<包目录>/，并在包根目录提供 scripts/package.toml：

    name = "workshop"
    engine = "lattice_javet:javet"

    [entry]
    register = ["register"]
    server = ["server"]
    client = ["client"]

register 在进程启动时声明新内容；server 和 client 入口分别在对应逻辑侧执行。需要跨端通信的包应在两侧使用相同的 name。使用 Javet 引擎时，还需安装提供该引擎的 lattice_javet 伴生模组。

## 最小用法

入口脚本通过 Game 取得本包运行时的功能门面。下面示例在玩家加入后打开表单，并将结果写入世界数据：

    // @ts-check
    /// <reference path="../types/game.d.ts" />

    Game.events().on("player.join", event => {
      Game.forms().open(event.player, {
        title: "偏好",
        fields: [{ id: "preferred", type: "toggle" }]
      }, (answer, error) => {
        if (error !== null || answer.status !== "submitted") return
        Game.data().set("prefs/" + event.player, {
          preferred: answer.values.preferred
        }, () => {})
      })
    })

自定义内容在 register 入口声明；相对 ID 会放入包 name 指定的命名空间：

    GameRegistry.block("beacon", { hardness: 3, light: 10 })
    GameRegistry.item("battery", { maxStackSize: 16 })

静态注册在启动时完成，修改包或新加注册 ID 后需要重启实例。行为入口可通过 /reload 更新。

## 可用能力

| 领域 | 能力概览 |
| --- | --- |
| 内容注册 | 方块、物品、流体、实体、状态效果、声音、菜单、设备、命令、配方和数据资源 |
| 游戏对象 | 查询区块、方块、实体、玩家、库存、世界数据和维度 |
| 事件与任务 | 订阅生命周期和游戏事件，安排延迟任务，并在关闭时释放回调 |
| 客户端 | HUD、表单、界面、相机、场景、模型、光源、后处理和空间音频 |
| 联机 | 客户端与服务端包之间的消息、请求响应和表单提交 |
| 扩展集成 | 数据驱动方块、FSM、Create 设备以及 Lattice 场景能力 |

各领域的对象名、配置字段和回调数据结构以 game.d.ts 为准。Java 侧的生命周期入口和宿主实现可从 [ScriptRuntime](https://lib.kycraft.cn/docs/reference/README?type=cn.kycraft.lattice.scripting.ScriptRuntime)、[ScriptGame](https://lib.kycraft.cn/docs/reference/README?type=cn.kycraft.lattice.scripting.game.ScriptGame) 与 [ScriptGameRegistry](https://lib.kycraft.cn/docs/reference/README?type=cn.kycraft.lattice.scripting.game.ScriptGameRegistry) 的 Javadoc 继续查看。

## 运行边界

- 每个脚本包有独立 API 对象和执行线程。关闭或重载包后，之前保存的句柄和回调不再有效。
- 游戏状态在 Minecraft 所属线程读取或修改；脚本回调在脚本线程执行。异步结果通过回调返回，错误通过错误参数或调用异常报告。
- 只有已安装脚本包才能调用该包暴露的行为。服务端脚本负责校验来自客户端的消息、表单和用户输入。
- 配置、数据、世界事件和客户端功能受逻辑侧及可选引擎能力限制；应在所需的一侧安装对应入口和引擎。

## 相关指南

- [数据驱动格式](data-driven/schema.md)：用 JSON 声明方块、物品及动画内容。
- [世界显示与蓝图](world-display.md)：把模型、蓝图和面板放进场景。
- [世界空间光源](world-lights.md)：在场景和模型资源中使用点光源、面光源与体积光。
- [构建与验证](verification.md)：检查模块和真实客户端运行。
