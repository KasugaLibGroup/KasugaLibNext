# 扩展点与接入边界

Lattice 的扩展能力围绕模组生命周期、资源重载和客户端渲染组织。接入时先选择对应子系统，再按其生命周期注册实现；Java 接口、方法参数和异常条件见 [Javadoc](https://lib.kycraft.cn/docs/reference/README)。

## 按需求选择扩展面

| 需求 | 扩展面 | 说明 |
| --- | --- | --- |
| 添加注册项或注册阶段 | Core 注册系统 | 按模组组织注册项，并在指定阶段提交；从 [Reg](https://lib.kycraft.cn/docs/reference/README?type=cn.kycraft.lattice.registration.Reg) 与 [RegisterContextRegistry](https://lib.kycraft.cn/docs/reference/README?type=cn.kycraft.lattice.registration.core.RegisterContextRegistry) 开始 |
| 注入服务或配置 | Inject | 用 Micronaut Bean 与物理侧条件接入模组服务；查看 [Configurable](https://lib.kycraft.cn/docs/reference/README?type=cn.kycraft.lattice.inject.auto_configure.Configurable) |
| 加入 JSON 内容类型 | Data-driven | 通过内容处理器声明类型、校验和注册行为；查看 [TypeHandler](https://lib.kycraft.cn/docs/reference/README?type=cn.kycraft.lattice.registration.data_driven.TypeHandler) |
| 读取或生成资源 | ResourceSystem 与 VFS | 为资源来源、快照和作用域选择合适的后端；查看 [ResourceSystem](https://lib.kycraft.cn/docs/reference/README?type=cn.kycraft.lattice.core.resource.ResourceSystem) |
| 加载模型或增加渲染功能 | Modelling 与 Render Core | 将模型格式、宿主场景和图形后端保持分层；查看 [ModelInstance](https://lib.kycraft.cn/docs/reference/README?type=cn.kycraft.lattice.rendering.models.uml.dynamic.ModelInstance) 与 [RenderPipelineRegistrar](https://lib.kycraft.cn/docs/reference/README?type=cn.kycraft.lattice.rendering.effect.RenderPipelineRegistrar) |
| 增加脚本能力 | Scripting | 让宿主通过受控 API 暴露能力，并保持脚本执行线程隔离；查看 [ScriptRuntime](https://lib.kycraft.cn/docs/reference/README?type=cn.kycraft.lattice.scripting.ScriptRuntime) |
| 接入 Create 内容 | Create | 将注册、移动结构宿主和客户端渲染适配放在 Create 模块；从 [TrackReg](https://lib.kycraft.cn/docs/reference/README?type=cn.kycraft.lattice.create.registration.track.TrackReg) 开始 |

## 生命周期与所有权

- 依赖注入 Bean 受应用上下文和物理侧控制；避免在公共初始化路径直接加载客户端类。
- 注册扩展要明确目标阶段。资源重载时生成的新状态应作为一代整体发布，并在替换后释放旧资源。
- 返回订阅或资源句柄的扩展应在宿主关闭时释放它们。静态注册表应说明其作用域，并提供对应的清理策略。
- 渲染适配应隔离 Minecraft、图形 API 和跨平台模型逻辑。可复用的场景、管线和资源管理放在通用层，宿主差异留在适配模块。

## 继续阅读

- [入门与构建](../getting-started/README.md)：加入依赖、配置和打包。
- [数据驱动指南](../guides/data-driven/intro.md)：创建内容文件并扩展处理类型。
- [Proxy 接入指南](../guides/proxy-integration.md)：将 Minecraft 对象连接到模型和动画。
- [Shader DSL](../guides/shader-dsl.md)：定义和构建着色器。
