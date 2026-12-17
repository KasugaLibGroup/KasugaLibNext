# Modelling Module

Modelling provides Minecraft client-side model loading, animation instances, previews, and rendering integration. Resource packs own model assets; application code creates and closes runtime instances as needed. Full Java API contracts live in [Javadoc](https://lib.kycraft.cn/en/docs/reference/README).

## Publish model assets

Place a model in the mod's resources and add a scan configuration in the same namespace:

    src/main/resources/assets/examplemod/models/vehicles/engine.bbmodel
    src/main/resources/assets/examplemod/models/model_proxy.json

    {
      "examplemod": [
        "models/vehicles/**/*.bbmodel"
      ]
    }

Path patterns support recursive wildcards and exclusions. Press F3 + T to reload changed models and configuration.

| Format | File extensions | Common use |
| --- | --- | --- |
| Blockbench | .bbmodel | Blocks, items, and skeletal models |
| Bedrock | .geo.json | Bedrock geometry |
| Java Edition | .json | Vanilla Java models |
| Wavefront OBJ | .obj | Static meshes |
| glTF | .gltf, .glb | Interchange and scene models |
| MMD | .mmd.zip | PMX models and motion assets |
| FMT | .mtb, .fmtb, .bob, .beo, .fmf | FMT model assets |

## Create a client instance

Resolve the model and create its instance after resource reload. This shows the basic call order; see [PipelineRegistry](https://lib.kycraft.cn/en/docs/reference/README?type=cn.kycraft.lattice.rendering.models.mc.registry.PipelineRegistry) and [ModelPipeLine](https://lib.kycraft.cn/en/docs/reference/README?type=cn.kycraft.lattice.rendering.models.uml.dynamic.ModelPipeLine) for options and lifecycle constraints.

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

Remove an unused instance through its pipeline so rendering and animation resources are released together. Model instances are client-only.

## Main features

- Loads Blockbench, glTF, OBJ, MMD, Bedrock, and Java Edition model assets.
- Supports animation, skeletal posing, IK, physics, model assembly, material modes, and batched rendering.
- Model assets can declare world-space lights that follow model bones; see the [light guide](world-lights.md) and [model component format](mc-model-components.md).
- Proxy connects game objects such as block entities and moving structures to models; see the [Proxy integration guide](proxy-integration.md).

The loader handles Blockbench UV, rotation, and texture compatibility. When editing assets, prefer the format's native export options.

## Development and troubleshooting

From the repository root, compile and run Modelling validation:

    ./gradlew :modules:modelling:compileJava
    ./gradlew :modules:modelling:modelUnitTest

The client smoke preview starts from the Modelling module's run directory. If a model is missing, check that model_proxy.json matches its resource path, reload resources, and inspect the client log. Javadoc documents LiveModelSync for development-time preview synchronization.
