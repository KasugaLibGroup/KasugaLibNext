# 指南

本节是带着明确任务来的配方与示例：验证构建、按示例换装、布置世界显示与光源、跑离屏多机位输出、接入内容与 Proxy Kernel，以及数据驱动和 Create 多转向架车厢从入门到扩展的整条路径。

Java API 的方法签名和成员说明见 [Javadoc](https://lib.kycraft.cn/docs/reference/README)。本节保留接入流程、可复用示例和需要说明的数据格式。

| 页面 | 内容 |
| --- | --- |
| [构建与验证入口](verification.md) | Gradle 任务、独立 GL、客户端验收与证据边界 |
| [真实素材换装与 MC 装备示例](wardrobe-example.md) | RibbonDress 换纹理/换模型、MC 手持物品、客户端截图和性能对照 |
| [内容接入：方块与物品的模型资源](model-content.md) | blockstate 变体规则、占位模型的作用、item model 两种写法、BEWLR 三步接入与显示变换表 |
| [把内容接入 Proxy Kernel](proxy-integration.md) | 定义 Port、组装 Composition、注册 Session、自动挂载、生命周期和故障排查 |
| [蓝图与可嵌套世界显示](world-display.md) | `WorldDisplayTarget`、`ModelDisplayTarget`、蓝图导入、层级面板与嵌套显示场景 |
| [世界空间光源](world-lights.md) | 动态点光源、矩形面光源、聚光灯、自定义体积光与实机演示 |
| [模型碰撞、区块生命周期与远景](world-model-collision-and-lod.md) | 带动画的实体碰撞、区块卸载重连、Create Contraption LOD 与验收入口 |
| [离屏输出与多机位渲染](offline-rendering.md) | 接口、启动与操作参考，独立窗口与 FBO 消费 |
| [Nebula 曲速飞行 demo](nebula-demo.md) | 受管 MRT、OBJ/PBR、体积烟尘、共享镜头时钟与 4K60 录制 |
| [官网影片录制](film-capture.md) | 光阑、尘光、重力反转、潮汐与归途的舞台、逐帧时钟、光影包与 FFmpeg 输出 |
| [数据驱动上手：从空目录到方块动起来](data-driven/intro.md) | 从空目录到方块动起来：两个时机、最小路径与常见错误 |
| [路径 1：用数据驱动文件来添加内容（组织方式与最佳实践）](data-driven/guide-content.md) | 不写 Java，只用 JSON 加方块、物品、分组、状态机与动画剪辑 |
| [扩展指南：写 Java 才能做到的事（How-to）](data-driven/guide-extension.md) | 自定义 TypeHandler 与给数据驱动加能力 |
| [多转向架列车车厢](create/multi-bogey-carriage.md) | 开关与配置、搭建多转向架结构、弯道贴轨与出轨判定、其他模组修改默认值 |
| [车厢垂直姿态](create/carriage-posture.md) | 姿态事件、配置上限、服务端权威值与客户端平滑 |
| [Testkit 游戏内测试](testkit.md) | 单实例与多人的测试骨架、fixture 存档、断言与证据、报告读取和常见失败 |
| [Modelling 与资源格式](modelling.md) | 模型格式选择、加载与运行时使用 |
| [Minecraft 模型附加组件](mc-model-components.md) | Blockbench 导出数据格式及游戏端加载约定 |
| [Shader DSL](shader-dsl.md) | Java 与 JavaScript（V8） 着色器定义及构建流程 |
| [数据驱动格式与扩展](data-driven/schema.md) | JSON schema、方块状态属性、形状和状态机格式 |
| [MMD 与 glTF 布娃娃](mmd-ragdoll.md) | 资源配置与游戏内接入流程 |
| [内置效果](builtin-effects.md) | 后处理、水体效果、空间音频及诊断入口 |
| [PBR 材质](pbr.md) | PMX 材质转换与运行时使用 |
| [游戏脚本](game-scripting.md) | 脚本包、游戏内容注册和行为回调 |
