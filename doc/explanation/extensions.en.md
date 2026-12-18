# Extension Points and Integration Boundaries

Lattice extensions follow the mod lifecycle, resource reloads, and client rendering. Choose the subsystem that owns the behavior, then register the implementation at its lifecycle boundary. Java interfaces, method parameters, and exception conditions are documented in [Javadoc](https://lib.kycraft.cn/en/docs/reference/README).

## Choose an extension surface

| Need | Extension surface | Overview |
| --- | --- | --- |
| Add registry entries or stages | Core registration | Group entries by mod and submit them at a defined stage. Start with [Reg](https://lib.kycraft.cn/en/docs/reference/README?type=cn.kycraft.lattice.registration.Reg) and [RegisterContextRegistry](https://lib.kycraft.cn/en/docs/reference/README?type=cn.kycraft.lattice.registration.core.RegisterContextRegistry). |
| Inject services or configuration | Inject | Integrate mod services with Micronaut beans and physical-side conditions. See [Configurable](https://lib.kycraft.cn/en/docs/reference/README?type=cn.kycraft.lattice.inject.auto_configure.Configurable). |
| Add a JSON content type | Data-driven | Define a content handler, validation, and registration behavior. See [TypeHandler](https://lib.kycraft.cn/en/docs/reference/README?type=cn.kycraft.lattice.registration.data_driven.TypeHandler). |
| Read or produce resources | ResourceSystem and VFS | Choose a backend for resource sources, snapshots, and scopes. See [ResourceSystem](https://lib.kycraft.cn/en/docs/reference/README?type=cn.kycraft.lattice.core.resource.ResourceSystem). |
| Load models or add rendering behavior | Modelling and Render Core | Keep model formats, host scenes, and graphics backends in separate layers. See [ModelInstance](https://lib.kycraft.cn/en/docs/reference/README?type=cn.kycraft.lattice.rendering.models.uml.dynamic.ModelInstance) and [RenderPipelineRegistrar](https://lib.kycraft.cn/en/docs/reference/README?type=cn.kycraft.lattice.rendering.effect.RenderPipelineRegistrar). |
| Add scripting capabilities | Scripting | Expose host capabilities through controlled APIs and keep script execution thread-confined. See [ScriptRuntime](https://lib.kycraft.cn/en/docs/reference/README?type=cn.kycraft.lattice.scripting.ScriptRuntime). |
| Integrate Create content | Create | Keep registration, moving-structure hosts, and client rendering adapters in the Create module. Start with [TrackReg](https://lib.kycraft.cn/en/docs/reference/README?type=cn.kycraft.lattice.create.registration.track.TrackReg). |

## Lifecycle and ownership

- Dependency-injection beans follow the application context and physical side. Avoid loading client classes from common initialization paths.
- Register extensions at an explicit stage. Publish resource-reload results as one generation and release the previous generation after replacement.
- Extensions that return subscriptions or resource handles should release them when their host closes. Static registries should define their scope and cleanup strategy.
- Keep Minecraft and graphics APIs out of cross-platform model logic. Put reusable scenes, pipelines, and resource management in common layers, and host-specific behavior in adapters.

## Continue reading

- [Getting started and builds](../getting-started/README.md): dependencies, configuration, and packaging.
- [Data-driven guides](../guides/data-driven/intro.md): create content files and add handlers.
- [Proxy integration](../guides/proxy-integration.md): connect Minecraft objects to models and animation.
- [Shader DSL](../guides/shader-dsl.md): define and build shaders.
