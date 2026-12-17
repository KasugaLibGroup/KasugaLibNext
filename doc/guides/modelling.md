# Modelling 模块

Modelling 为 Minecraft 客户端提供多格式模型加载、动画实例、模型预览和渲染接入。模型资源由资源包管理，运行时模型实例由应用代码按需创建和关闭。Java API 的完整方法契约见 [Javadoc](https://lib.kycraft.cn/docs/reference/README)。

## 发布模型资源

将模型放入模组资源目录，并在同一命名空间添加扫描配置：

    src/main/resources/assets/examplemod/models/vehicles/engine.bbmodel
    src/main/resources/assets/examplemod/models/model_proxy.json

    {
      "examplemod": [
        "models/vehicles/**/*.bbmodel"
      ]
    }

路径模式支持递归通配符和排除规则。修改配置或模型后，可使用 F3 + T 重载资源。

| 格式 | 文件后缀 | 常见用途 |
| --- | --- | --- |
| Blockbench | .bbmodel | 方块、道具和骨骼模型 |
| Bedrock | .geo.json | Bedrock 几何模型 |
| Java Edition | .json | 原版 Java 模型 |
| Wavefront OBJ | .obj | 静态网格 |
| glTF | .gltf、.glb | 交换格式与场景模型 |
| MMD | .mmd.zip | PMX 模型和动作资源 |
| FMT | .mtb、.fmtb、.bob、.beo、.fmf | FMT 模型资源 |

## 创建客户端实例

在资源重载完成后，解析模型并创建实例。以下片段展示基本调用顺序；更多选项和生命周期约束见 [PipelineRegistry](https://lib.kycraft.cn/docs/reference/README?type=cn.kycraft.lattice.rendering.models.mc.registry.PipelineRegistry) 与 [ModelPipeLine](https://lib.kycraft.cn/docs/reference/README?type=cn.kycraft.lattice.rendering.models.uml.dynamic.ModelPipeLine)。

    ResourceLocation model = ResourceLocation.fromNamespaceAndPath(
            "examplemod", "models/vehicles/engine.bbmodel");
    ResourceLocation instance = ResourceLocation.fromNamespaceAndPath(
            "examplemod", "engine_at_spawn");

    ModelPipeLine<ResourceLocation, ResourceLocation> pipeline =
            PipelineRegistry.resolve(model);
    if (pipeline == null || !pipeline.hasModel(model)) {
        return;
    }

    Transform transform = new Transform().translate(x, y, z);
    pipeline.createInstance(model, instance, transform, null, null);
    pipeline.addToRenderer(model, instance, "mc_bridge", "mc_backend");

实例不再使用时，从管线移除，让渲染和动画资源一起释放。模型实例仅能在客户端使用。

## 主要能力

- 支持 Blockbench、glTF、OBJ、MMD、Bedrock 和 Java Edition 等模型资源。
- 支持动画、骨骼姿态、IK、物理、模型组装、材质模式和批量渲染。
- 可以将世界空间光源写入模型资源，并让光源随模型骨骼更新；参见[光源指南](world-lights.md)和[模型组件格式](mc-model-components.md)。
- 可通过 Proxy 将方块实体、移动结构等游戏对象连接到模型；参见 [Proxy 接入指南](proxy-integration.md)。

Blockbench UV、旋转和贴图兼容细节由模型加载器负责。编辑模型时优先使用对应格式的原生导出选项。

## 开发与排障

在仓库根目录编译和运行 Modelling 验证：

    ./gradlew :modules:modelling:compileJava
    ./gradlew :modules:modelling:modelUnitTest

客户端烟雾预览可从 Modelling 模块运行目录启动。模型没有显示时，先确认 model_proxy.json 匹配资源路径，再执行资源重载并检查客户端日志。开发期同步预览见 Javadoc 中的 LiveModelSync 说明。
